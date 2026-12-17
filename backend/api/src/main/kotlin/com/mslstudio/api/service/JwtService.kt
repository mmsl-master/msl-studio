package com.mslstudio.api.service

import com.mslstudio.api.config.MslProperties
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import org.springframework.stereotype.Service
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.Instant
import java.util.Date
import javax.crypto.SecretKey

data class JwtPrincipal(
    val appId: String,
    val deviceHash: String,
    val userId: String?,
    val verdict: String
)

@Service
class JwtService(
    private val props: MslProperties
) {
    private val secretKey: SecretKey by lazy {
        val raw = props.jwt.secret.toByteArray(StandardCharsets.UTF_8)
        val keyBytes = if (raw.size >= 32) {
            raw
        } else {
            MessageDigest.getInstance("SHA-256").digest(raw)
        }
        Keys.hmacShaKeyFor(keyBytes)
    }

    fun issueToken(principal: JwtPrincipal): Pair<String, Long> {
        val ttl = props.jwt.expirationSeconds
        val now = Instant.now()
        val exp = now.plusSeconds(ttl)

        val builder = Jwts.builder()
            .issuer(props.jwt.issuer)
            .subject("${principal.appId}:${principal.deviceHash}")
            .claim("appId", principal.appId)
            .claim("deviceHash", principal.deviceHash)
            .claim("verdict", principal.verdict)
            .issuedAt(Date.from(now))
            .expiration(Date.from(exp))

        if (!principal.userId.isNullOrBlank()) {
            builder.claim("userId", principal.userId)
        }

        return builder.signWith(secretKey).compact() to ttl
    }

    fun verifyToken(token: String): JwtPrincipal? = runCatching {
        val claims = Jwts.parser()
            .verifyWith(secretKey)
            .requireIssuer(props.jwt.issuer)
            .build()
            .parseSignedClaims(token)
            .payload

        val appId = claims["appId"] as? String ?: return null
        val deviceHash = claims["deviceHash"] as? String ?: return null
        val userId = claims["userId"] as? String
        val verdict = claims["verdict"] as? String ?: "UNKNOWN"

        JwtPrincipal(
            appId = appId,
            deviceHash = deviceHash,
            userId = userId,
            verdict = verdict
        )
    }.getOrNull()
}
