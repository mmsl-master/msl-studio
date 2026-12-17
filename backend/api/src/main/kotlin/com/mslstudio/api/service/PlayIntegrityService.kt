package com.mslstudio.api.service

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.mslstudio.api.config.MslProperties
import com.mslstudio.api.domain.ChallengeRequest
import com.mslstudio.api.domain.ChallengeResponse
import com.mslstudio.api.domain.VerifyIntegrityRequest
import com.mslstudio.api.domain.VerifyIntegrityResponse
import org.slf4j.LoggerFactory
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.client.RestClient
import org.springframework.web.server.ResponseStatusException
import java.security.SecureRandom
import java.sql.Timestamp
import java.time.Instant
import java.util.Base64
import java.util.UUID

data class DecodedIntegrityPayload(
    val nonce: String?,
    val packageName: String?,
    val appRecognitionVerdict: String?,
    val certDigests: List<String>,
    val deviceRecognitionVerdicts: List<String>
)

@Service
class PlayIntegrityService(
    private val jdbc: JdbcTemplate,
    private val dialect: DbDialect,
    private val props: MslProperties,
    private val jwtService: JwtService,
    private val googleCredentials: GoogleCredentialsProvider,
    private val restClient: RestClient,
    private val objectMapper: ObjectMapper
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val secureRandom = SecureRandom()

    fun createChallenge(req: ChallengeRequest): ChallengeResponse {
        val exists = jdbc.queryForObject(
            "SELECT COUNT(*) FROM apps WHERE app_id = ?",
            Int::class.java,
            req.appId
        ) ?: 0
        if (exists == 0) {
            throw ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown appId: ${req.appId}")
        }

        val bytes = ByteArray(32)
        secureRandom.nextBytes(bytes)
        val nonce = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        val ttlSeconds = 180L
        val expiresAt = Timestamp.from(Instant.now().plusSeconds(ttlSeconds))

        jdbc.update(
            """
            INSERT INTO integrity_nonces (nonce, app_id, device_hash, expires_at)
            VALUES (?, ?, ?, ?)
            """.trimIndent(),
            nonce, req.appId, req.deviceHash, expiresAt
        )

        return ChallengeResponse(nonce = nonce, expiresInSeconds = ttlSeconds)
    }

    @Transactional
    fun verifyIntegrity(req: VerifyIntegrityRequest): VerifyIntegrityResponse {
        val appRow = jdbc.query(
            "SELECT package_name, signing_cert_sha256 FROM apps WHERE app_id = ?",
            { rs, _ -> rs.getString("package_name") to rs.getString("signing_cert_sha256") },
            req.appId
        ).firstOrNull()
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown appId: ${req.appId}")

        val (expectedPackage, expectedCert) = appRow

        // 1) Atomic single-use nonce consumption
        val now = Timestamp.from(Instant.now())
        val consumed = jdbc.update(
            """
            UPDATE integrity_nonces
            SET used_at = ?
            WHERE nonce = ?
              AND app_id = ?
              AND device_hash = ?
              AND used_at IS NULL
              AND expires_at > ?
            """.trimIndent(),
            now, req.nonce, req.appId, req.deviceHash, now
        )
        if (consumed != 1) {
            throw ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid, expired, or already used nonce")
        }

        // 2) Decode Play Integrity Token (Real Google API or explicit dev mock)
        val decoded = decodeIntegrityToken(expectedPackage, req)

        // 3) 4-way cross-verification
        if (decoded.nonce != req.nonce) {
            throw ResponseStatusException(HttpStatus.UNAUTHORIZED, "Integrity nonce mismatch")
        }
        if (decoded.appRecognitionVerdict != "PLAY_RECOGNIZED") {
            throw ResponseStatusException(
                HttpStatus.FORBIDDEN,
                "App not recognized by Play (${decoded.appRecognitionVerdict ?: "NONE"})"
            )
        }
        if (decoded.packageName != expectedPackage) {
            throw ResponseStatusException(HttpStatus.FORBIDDEN, "Package name mismatch")
        }
        if (!expectedCert.startsWith("REPLACE_WITH_") && expectedCert.isNotBlank()) {
            val normalizedExpected = expectedCert.replace(":", "").lowercase()
            val matched = decoded.certDigests.any {
                it.replace(":", "").lowercase() == normalizedExpected || it == expectedCert
            }
            if (!matched) {
                throw ResponseStatusException(HttpStatus.FORBIDDEN, "Signing certificate mismatch")
            }
        }
        val acceptedVerdicts = setOf("MEETS_STRONG_INTEGRITY", "MEETS_DEVICE_INTEGRITY")
        val primaryVerdict = decoded.deviceRecognitionVerdicts.firstOrNull { it in acceptedVerdicts }
            ?: throw ResponseStatusException(
                HttpStatus.FORBIDDEN,
                "Device integrity check failed (${decoded.deviceRecognitionVerdicts})"
            )

        // 4) Upsert device record and check block status
        upsertAndCheckDevice(req.appId, req.deviceHash, primaryVerdict, now)

        // 5) Issue short-lived Access JWT
        val principal = JwtPrincipal(
            appId = req.appId,
            deviceHash = req.deviceHash,
            userId = req.userId,
            verdict = primaryVerdict
        )
        val (token, ttl) = jwtService.issueToken(principal)
        return VerifyIntegrityResponse(
            accessToken = token,
            expiresInSeconds = ttl,
            verdict = primaryVerdict
        )
    }

    private fun decodeIntegrityToken(
        expectedPackage: String,
        req: VerifyIntegrityRequest
    ): DecodedIntegrityPayload {
        if (props.dev.allowMockIntegrity && req.integrityToken.startsWith("DEV_MOCK_OK:")) {
            log.info("Using DEV_MOCK Play Integrity verification for appId={}", req.appId)
            return DecodedIntegrityPayload(
                nonce = req.nonce,
                packageName = expectedPackage,
                appRecognitionVerdict = "PLAY_RECOGNIZED",
                certDigests = listOf("MOCK_CERT"),
                deviceRecognitionVerdicts = listOf("MEETS_DEVICE_INTEGRITY")
            )
        }

        val accessToken = runCatching {
            googleCredentials.getAccessToken("https://www.googleapis.com/auth/playintegrity")
        }.getOrElse { ex ->
            log.error("Failed to acquire Google OAuth2 token for Play Integrity: {}", ex.message)
            throw ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "Play Integrity service credentials are not configured"
            )
        }

        val rawResponse = runCatching {
            restClient.post()
                .uri("https://playintegrity.googleapis.com/v1/{pkg}:decodeIntegrityToken", expectedPackage)
                .header(HttpHeaders.AUTHORIZATION, "Bearer $accessToken")
                .contentType(MediaType.APPLICATION_JSON)
                .body(mapOf("integrity_token" to req.integrityToken))
                .retrieve()
                .body(String::class.java)
        }.getOrElse { ex ->
            log.warn("Play Integrity decode API failed for {}: {}", expectedPackage, ex.message)
            throw ResponseStatusException(HttpStatus.UNAUTHORIZED, "Unable to decode Play Integrity token")
        } ?: throw ResponseStatusException(HttpStatus.UNAUTHORIZED, "Empty Play Integrity response")

        val root: JsonNode = objectMapper.readTree(rawResponse)
        val payload = root.path("tokenPayloadExternal")
        val requestDetails = payload.path("requestDetails")
        val appIntegrity = payload.path("appIntegrity")
        val deviceIntegrity = payload.path("deviceIntegrity")

        val certs = appIntegrity.path("certificateSha256Digest").map { it.asText() }
        val verdicts = deviceIntegrity.path("deviceRecognitionVerdict").map { it.asText() }

        return DecodedIntegrityPayload(
            nonce = requestDetails.path("nonce").asText(null),
            packageName = appIntegrity.path("packageName").asText(null),
            appRecognitionVerdict = appIntegrity.path("appRecognitionVerdict").asText(null),
            certDigests = certs,
            deviceRecognitionVerdicts = verdicts
        )
    }

    private fun upsertAndCheckDevice(
        appId: String,
        deviceHash: String,
        verdict: String,
        now: Timestamp
    ) {
        val blocked = jdbc.query(
            "SELECT is_blocked FROM devices WHERE app_id = ? AND device_hash = ?",
            { rs, _ -> rs.getBoolean("is_blocked") },
            appId, deviceHash
        ).firstOrNull()

        if (blocked == true) {
            throw ResponseStatusException(HttpStatus.FORBIDDEN, "This device has been blocked")
        }

        if (blocked == null) {
            jdbc.update(
                """
                INSERT INTO devices (device_id, app_id, device_hash, last_integrity_verdict, verified_at)
                VALUES (?, ?, ?, ?, ?)
                """.trimIndent(),
                UUID.randomUUID(), appId, deviceHash, verdict, now
            )
        } else {
            jdbc.update(
                """
                UPDATE devices
                SET last_integrity_verdict = ?, verified_at = ?
                WHERE app_id = ? AND device_hash = ?
                """.trimIndent(),
                verdict, now, appId, deviceHash
            )
        }
    }
}
