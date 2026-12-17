package com.mslstudio.api.service

import com.fasterxml.jackson.databind.ObjectMapper
import com.mslstudio.api.config.MslProperties
import com.mslstudio.api.domain.BillingVerifyRequest
import com.mslstudio.api.domain.EntitlementResponse
import com.mslstudio.api.domain.PubSubPushEnvelope
import org.slf4j.LoggerFactory
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.client.RestClient
import org.springframework.web.server.ResponseStatusException
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.sql.Timestamp
import java.time.Instant
import java.util.Base64
import java.util.UUID

data class VerifiedPurchase(
    val status: String,
    val expiresAt: Instant?
)

@Service
class BillingService(
    private val jdbc: JdbcTemplate,
    private val props: MslProperties,
    private val googleCredentials: GoogleCredentialsProvider,
    private val restClient: RestClient,
    private val objectMapper: ObjectMapper,
    private val telegramNotifier: TelegramNotifier
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Transactional
    fun verifyPurchase(principal: JwtPrincipal, req: BillingVerifyRequest): EntitlementResponse {
        val packageName = jdbc.query(
            "SELECT package_name FROM apps WHERE app_id = ?",
            { rs, _ -> rs.getString("package_name") },
            principal.appId
        ).firstOrNull()
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown appId: ${principal.appId}")

        val verified = verifyWithGooglePlay(packageName, req)
        val tokenHash = HashUtil.sha256Hex(req.purchaseToken)
        val now = Timestamp.from(Instant.now())
        val expiresTs = verified.expiresAt?.let { Timestamp.from(it) }
        val userUuid = (req.userId ?: principal.userId)?.let { runCatching { UUID.fromString(it) }.getOrNull() }

        val existingId = jdbc.query(
            "SELECT entitlement_id FROM entitlements WHERE purchase_token_hash = ?",
            { rs, _ -> rs.getObject("entitlement_id").toString() },
            tokenHash
        ).firstOrNull()

        val entitlementId = if (existingId == null) {
            val newId = UUID.randomUUID()
            jdbc.update(
                """
                INSERT INTO entitlements
                    (entitlement_id, app_id, user_id, device_hash, product_id, purchase_token_hash, status, expires_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
                newId, principal.appId, userUuid, principal.deviceHash, req.productId, tokenHash,
                verified.status, expiresTs, now
            )
            newId.toString()
        } else {
            jdbc.update(
                """
                UPDATE entitlements
                SET status = ?, expires_at = ?, updated_at = ?
                WHERE purchase_token_hash = ?
                """.trimIndent(),
                verified.status, expiresTs, now, tokenHash
            )
            existingId
        }

        return EntitlementResponse(
            entitlementId = entitlementId,
            appId = principal.appId,
            productId = req.productId,
            status = verified.status,
            expiresAt = verified.expiresAt?.toString(),
            updatedAt = now.toInstant().toString()
        )
    }

    fun getEntitlements(principal: JwtPrincipal): List<EntitlementResponse> {
        val userUuid = principal.userId?.let { runCatching { UUID.fromString(it) }.getOrNull() }
        return if (userUuid != null) {
            jdbc.query(
                """
                SELECT entitlement_id, app_id, product_id, status, expires_at, updated_at
                FROM entitlements
                WHERE app_id = ? AND (user_id = ? OR device_hash = ?)
                ORDER BY updated_at DESC
                """.trimIndent(),
                { rs, _ ->
                    EntitlementResponse(
                        entitlementId = rs.getObject("entitlement_id").toString(),
                        appId = rs.getString("app_id"),
                        productId = rs.getString("product_id"),
                        status = rs.getString("status"),
                        expiresAt = rs.getTimestamp("expires_at")?.toInstant()?.toString(),
                        updatedAt = rs.getTimestamp("updated_at").toInstant().toString()
                    )
                },
                principal.appId, userUuid, principal.deviceHash
            )
        } else {
            jdbc.query(
                """
                SELECT entitlement_id, app_id, product_id, status, expires_at, updated_at
                FROM entitlements
                WHERE app_id = ? AND device_hash = ?
                ORDER BY updated_at DESC
                """.trimIndent(),
                { rs, _ ->
                    EntitlementResponse(
                        entitlementId = rs.getObject("entitlement_id").toString(),
                        appId = rs.getString("app_id"),
                        productId = rs.getString("product_id"),
                        status = rs.getString("status"),
                        expiresAt = rs.getTimestamp("expires_at")?.toInstant()?.toString(),
                        updatedAt = rs.getTimestamp("updated_at").toInstant().toString()
                    )
                },
                principal.appId, principal.deviceHash
            )
        }
    }

    @Transactional
    fun handleRtdnWebhook(
        envelope: PubSubPushEnvelope,
        authHeader: String?,
        queryToken: String?
    ): Map<String, Any> {
        verifyPubSubAuth(authHeader, queryToken)

        val messageId = envelope.message.messageId
        val alreadyProcessed = jdbc.queryForObject(
            "SELECT COUNT(*) FROM billing_webhook_events WHERE message_id = ?",
            Int::class.java,
            messageId
        ) ?: 0
        if (alreadyProcessed > 0) {
            return mapOf("status" to "DUPLICATE_IGNORED", "messageId" to messageId)
        }

        val decodedJson = runCatching {
            String(Base64.getDecoder().decode(envelope.message.data), StandardCharsets.UTF_8)
        }.getOrElse {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid Base64 Pub/Sub message data")
        }

        val root = runCatching { objectMapper.readTree(decodedJson) }.getOrElse {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid JSON inside Pub/Sub message data")
        }

        val packageName = root.path("packageName").asText(null)
        var notificationType = "UNKNOWN"
        var purchaseTokenHash: String? = null
        var newStatus: String? = null

        when {
            root.has("subscriptionNotification") -> {
                val sub = root.path("subscriptionNotification")
                val code = sub.path("notificationType").asInt(-1)
                val token = sub.path("purchaseToken").asText("")
                purchaseTokenHash = token.takeIf { it.isNotBlank() }?.let { HashUtil.sha256Hex(it) }
                notificationType = "SUBSCRIPTION_$code"
                newStatus = when (code) {
                    1, 2, 4, 7 -> "ACTIVE"      // RECOVERED, RENEWED, PURCHASED, RESTARTED
                    3 -> "CANCELED"              // CANCELED
                    5, 6 -> "ON_HOLD"            // ON_HOLD, IN_GRACE_PERIOD
                    12 -> "REVOKED"              // REVOKED
                    13 -> "EXPIRED"              // EXPIRED
                    else -> null
                }
            }
            root.has("oneTimeProductNotification") -> {
                val otp = root.path("oneTimeProductNotification")
                val code = otp.path("notificationType").asInt(-1)
                val token = otp.path("purchaseToken").asText("")
                purchaseTokenHash = token.takeIf { it.isNotBlank() }?.let { HashUtil.sha256Hex(it) }
                notificationType = "ONE_TIME_$code"
                newStatus = when (code) {
                    1 -> "ACTIVE"
                    2 -> "CANCELED"
                    else -> null
                }
            }
            root.has("voidedPurchaseNotification") -> {
                val voided = root.path("voidedPurchaseNotification")
                val token = voided.path("purchaseToken").asText("")
                purchaseTokenHash = token.takeIf { it.isNotBlank() }?.let { HashUtil.sha256Hex(it) }
                notificationType = "VOIDED_PURCHASE"
                newStatus = "REVOKED"
            }
            root.has("testNotification") -> {
                notificationType = "TEST_NOTIFICATION"
            }
        }

        val now = Timestamp.from(Instant.now())
        jdbc.update(
            """
            INSERT INTO billing_webhook_events
                (event_id, message_id, package_name, notification_type, purchase_token_hash, raw_payload, processed_at)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            UUID.randomUUID(), messageId, packageName, notificationType, purchaseTokenHash, decodedJson, now
        )

        var updatedRows = 0
        if (purchaseTokenHash != null && newStatus != null) {
            updatedRows = jdbc.update(
                "UPDATE entitlements SET status = ?, updated_at = ? WHERE purchase_token_hash = ?",
                newStatus, now, purchaseTokenHash
            )
            if (newStatus in setOf("REVOKED", "CANCELED")) {
                telegramNotifier.send(
                    "💳 [MSL RTDN Alert]\nPackage: $packageName\nEvent: $notificationType -> $newStatus\nUpdated entitlements: $updatedRows"
                )
            }
        }

        return mapOf(
            "status" to "PROCESSED",
            "messageId" to messageId,
            "notificationType" to notificationType,
            "updatedEntitlements" to updatedRows
        )
    }

    private fun verifyWithGooglePlay(packageName: String, req: BillingVerifyRequest): VerifiedPurchase {
        if (props.dev.allowMockBilling && req.purchaseToken.startsWith("DEV_MOCK_PURCHASE_")) {
            val expires = if (req.purchaseType.equals("SUBS", ignoreCase = true)) {
                Instant.now().plusSeconds(30L * 24 * 3600)
            } else {
                null
            }
            return VerifiedPurchase(status = "ACTIVE", expiresAt = expires)
        }

        val accessToken = runCatching {
            googleCredentials.getAccessToken("https://www.googleapis.com/auth/androidpublisher")
        }.getOrElse { ex ->
            log.error("Google Play Billing credentials error: {}", ex.message)
            throw ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "Google Play Billing credentials are not configured"
            )
        }

        return if (req.purchaseType.equals("SUBS", ignoreCase = true)) {
            val raw = runCatching {
                restClient.get()
                    .uri(
                        "https://androidpublisher.googleapis.com/androidpublisher/v3/applications/{pkg}/purchases/subscriptionsv2/tokens/{token}",
                        packageName,
                        req.purchaseToken
                    )
                    .header(HttpHeaders.AUTHORIZATION, "Bearer $accessToken")
                    .retrieve()
                    .body(String::class.java)
            }.getOrElse {
                throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Failed to verify subscription with Google Play")
            } ?: throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Empty subscription verification response")

            val node = objectMapper.readTree(raw)
            val state = node.path("subscriptionState").asText("SUBSCRIPTION_STATE_UNSPECIFIED")
            val status = when (state) {
                "SUBSCRIPTION_STATE_ACTIVE", "SUBSCRIPTION_STATE_IN_GRACE_PERIOD" -> "ACTIVE"
                "SUBSCRIPTION_STATE_CANCELED" -> "CANCELED"
                "SUBSCRIPTION_STATE_ON_HOLD", "SUBSCRIPTION_STATE_PAUSED" -> "ON_HOLD"
                "SUBSCRIPTION_STATE_EXPIRED" -> "EXPIRED"
                else -> "PENDING"
            }
            val expiryText = node.path("lineItems").path(0).path("expiryTime").asText(null)
            val expiry = expiryText?.let { runCatching { Instant.parse(it) }.getOrNull() }
            VerifiedPurchase(status = status, expiresAt = expiry)
        } else {
            val raw = runCatching {
                restClient.get()
                    .uri(
                        "https://androidpublisher.googleapis.com/androidpublisher/v3/applications/{pkg}/purchases/products/{productId}/tokens/{token}",
                        packageName,
                        req.productId,
                        req.purchaseToken
                    )
                    .header(HttpHeaders.AUTHORIZATION, "Bearer $accessToken")
                    .retrieve()
                    .body(String::class.java)
            }.getOrElse {
                throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Failed to verify product purchase with Google Play")
            } ?: throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Empty product verification response")

            val node = objectMapper.readTree(raw)
            val state = node.path("purchaseState").asInt(-1)
            val status = when (state) {
                0 -> "ACTIVE"
                1 -> "CANCELED"
                2 -> "PENDING"
                else -> "UNKNOWN"
            }
            VerifiedPurchase(status = status, expiresAt = null)
        }
    }

    private fun verifyPubSubAuth(authHeader: String?, queryToken: String?) {
        val configuredSecret = props.google.pubsubVerifyToken.trim()
        if (configuredSecret.isNotBlank() && !configuredSecret.startsWith("CHANGE_ME")) {
            val provided = queryToken ?: ""
            val matches = MessageDigest.isEqual(
                configuredSecret.toByteArray(StandardCharsets.UTF_8),
                provided.toByteArray(StandardCharsets.UTF_8)
            )
            if (!matches) {
                throw ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid Pub/Sub webhook token")
            }
            return
        }

        val audience = props.google.pubsubAudience.trim()
        if (audience.isNotBlank() && !props.dev.allowMockBilling) {
            if (authHeader.isNullOrBlank() || !authHeader.startsWith("Bearer ")) {
                throw ResponseStatusException(HttpStatus.UNAUTHORIZED, "Missing Pub/Sub OIDC Bearer token")
            }
            val idToken = authHeader.removePrefix("Bearer ").trim()
            val tokenInfo = runCatching {
                restClient.get()
                    .uri("https://oauth2.googleapis.com/tokeninfo?id_token={token}", idToken)
                    .retrieve()
                    .body(Map::class.java)
            }.getOrElse {
                throw ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid Pub/Sub OIDC token")
            }
            val aud = tokenInfo?.get("aud") as? String
            if (aud != audience) {
                throw ResponseStatusException(HttpStatus.UNAUTHORIZED, "Pub/Sub OIDC audience mismatch")
            }
        }
    }
}
