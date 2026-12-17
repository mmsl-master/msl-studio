package com.mslstudio.api.service

import com.fasterxml.jackson.databind.ObjectMapper
import com.mslstudio.api.config.MslProperties
import com.mslstudio.api.domain.AiProxyRequest
import com.mslstudio.api.domain.AiProxyResponse
import com.mslstudio.api.domain.QuotaStatusResponse
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.client.RestClient
import org.springframework.web.server.ResponseStatusException
import java.sql.Date
import java.sql.Timestamp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@Service
class AiProxyService(
    private val jdbc: JdbcTemplate,
    private val dialect: DbDialect,
    private val props: MslProperties,
    private val restClient: RestClient,
    private val objectMapper: ObjectMapper,
    private val telegramNotifier: TelegramNotifier
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val kstZone = ZoneId.of("Asia/Seoul")

    fun getQuotaStatus(principal: JwtPrincipal): QuotaStatusResponse {
        val today = LocalDate.now(kstZone)
        val subjectId = principal.userId ?: principal.deviceHash
        val dailyLimit = resolveDailyLimit(principal.appId)

        val row = jdbc.query(
            """
            SELECT request_count, tokens_used
            FROM usage_quotas
            WHERE app_id = ? AND subject_id = ? AND period_date = ?
            """.trimIndent(),
            { rs, _ -> rs.getInt("request_count") to rs.getLong("tokens_used") },
            principal.appId, subjectId, Date.valueOf(today)
        ).firstOrNull() ?: (0 to 0L)

        val usedCount = row.first
        return QuotaStatusResponse(
            appId = principal.appId,
            subjectId = subjectId,
            periodDate = today.toString(),
            usedCount = usedCount,
            dailyLimit = dailyLimit,
            remaining = (dailyLimit - usedCount).coerceAtLeast(0),
            tokensUsed = row.second
        )
    }

    @Transactional
    fun proxyPrompt(principal: JwtPrincipal, req: AiProxyRequest): AiProxyResponse {
        val today = LocalDate.now(kstZone)
        val subjectId = principal.userId ?: principal.deviceHash
        val dailyLimit = resolveDailyLimit(principal.appId)

        // 1) Atomically reserve 1 quota unit (throws 429 if exceeded)
        val newCount = incrementAndCheckQuota(principal.appId, subjectId, today, dailyLimit)

        // 2) Call Gemini API (or dev mock)
        val model = req.model?.takeIf { it.isNotBlank() } ?: props.ai.defaultModel
        val (outputText, tokensUsed) = callGemini(model, req)

        // 3) Record actual token usage
        jdbc.update(
            """
            UPDATE usage_quotas
            SET tokens_used = tokens_used + ?, updated_at = ?
            WHERE app_id = ? AND subject_id = ? AND period_date = ?
            """.trimIndent(),
            tokensUsed, Timestamp.from(Instant.now()), principal.appId, subjectId, Date.valueOf(today)
        )

        // 4) Check global daily call threshold for cost-guard alert
        val totalToday = jdbc.queryForObject(
            "SELECT COALESCE(SUM(request_count), 0) FROM usage_quotas WHERE period_date = ?",
            Long::class.java,
            Date.valueOf(today)
        ) ?: 0L
        if (totalToday == props.ai.globalDailyAlertThreshold) {
            telegramNotifier.send(
                "⚠️ [MSL AI Quota Alert]\n금일 전체 AI 프록시 호출이 임계치(${props.ai.globalDailyAlertThreshold}회)에 도달했습니다.\nApp: ${principal.appId}"
            )
        }

        val totalTokens = jdbc.queryForObject(
            "SELECT tokens_used FROM usage_quotas WHERE app_id = ? AND subject_id = ? AND period_date = ?",
            Long::class.java,
            principal.appId, subjectId, Date.valueOf(today)
        ) ?: tokensUsed

        return AiProxyResponse(
            appId = principal.appId,
            model = model,
            output = outputText,
            tokensUsed = tokensUsed,
            quota = QuotaStatusResponse(
                appId = principal.appId,
                subjectId = subjectId,
                periodDate = today.toString(),
                usedCount = newCount,
                dailyLimit = dailyLimit,
                remaining = (dailyLimit - newCount).coerceAtLeast(0),
                tokensUsed = totalTokens
            )
        )
    }

    private fun resolveDailyLimit(appId: String): Int {
        val configText = jdbc.query(
            "SELECT config_json FROM apps WHERE app_id = ?",
            { rs, _ -> rs.getString("config_json") },
            appId
        ).firstOrNull() ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown appId: $appId")

        val node = runCatching { objectMapper.readTree(configText) }.getOrNull()
        return node?.path("dailyAiQuota")?.asInt(props.ai.defaultDailyQuota) ?: props.ai.defaultDailyQuota
    }

    private fun incrementAndCheckQuota(
        appId: String,
        subjectId: String,
        periodDate: LocalDate,
        dailyLimit: Int
    ): Int {
        val sqlDate = Date.valueOf(periodDate)
        val now = Timestamp.from(Instant.now())

        if (dialect.isPostgres) {
            val rows = jdbc.query(
                """
                INSERT INTO usage_quotas (app_id, subject_id, period_date, request_count, tokens_used, updated_at)
                VALUES (?, ?, ?, 1, 0, ?)
                ON CONFLICT (app_id, subject_id, period_date)
                DO UPDATE SET
                    request_count = usage_quotas.request_count + 1,
                    updated_at = EXCLUDED.updated_at
                WHERE usage_quotas.request_count < ?
                RETURNING request_count
                """.trimIndent(),
                { rs, _ -> rs.getInt("request_count") },
                appId, subjectId, sqlDate, now, dailyLimit
            )
            return rows.firstOrNull()
                ?: throw ResponseStatusException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "Daily AI quota ($dailyLimit) exceeded for $appId"
                )
        } else {
            val current = jdbc.query(
                "SELECT request_count FROM usage_quotas WHERE app_id = ? AND subject_id = ? AND period_date = ?",
                { rs, _ -> rs.getInt("request_count") },
                appId, subjectId, sqlDate
            ).firstOrNull()

            if (current == null) {
                if (dailyLimit <= 0) {
                    throw ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Daily AI quota exceeded")
                }
                jdbc.update(
                    """
                    INSERT INTO usage_quotas (app_id, subject_id, period_date, request_count, tokens_used, updated_at)
                    VALUES (?, ?, ?, 1, 0, ?)
                    """.trimIndent(),
                    appId, subjectId, sqlDate, now
                )
                return 1
            }

            if (current >= dailyLimit) {
                throw ResponseStatusException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "Daily AI quota ($dailyLimit) exceeded for $appId"
                )
            }
            val next = current + 1
            jdbc.update(
                """
                UPDATE usage_quotas
                SET request_count = ?, updated_at = ?
                WHERE app_id = ? AND subject_id = ? AND period_date = ?
                """.trimIndent(),
                next, now, appId, subjectId, sqlDate
            )
            return next
        }
    }

    private fun callGemini(model: String, req: AiProxyRequest): Pair<String, Long> {
        val apiKey = props.ai.geminiApiKey.trim()
        if (apiKey.isBlank() || apiKey.startsWith("CHANGE_ME")) {
            if (props.dev.allowMockAi) {
                val mockOutput = "[DEV_MOCK:$model] Received prompt (${req.prompt.length} chars): ${req.prompt.take(120)}"
                val estimatedTokens = ((req.prompt.length + mockOutput.length) / 4).coerceAtLeast(16).toLong()
                return mockOutput to estimatedTokens
            }
            throw ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Gemini API key is not configured on server")
        }

        val payload = mutableMapOf<String, Any>(
            "contents" to listOf(
                mapOf("role" to "user", "parts" to listOf(mapOf("text" to req.prompt)))
            ),
            "generationConfig" to mapOf(
                "maxOutputTokens" to (req.maxOutputTokens ?: 512).coerceIn(16, 2048),
                "temperature" to (req.temperature ?: 0.7).coerceIn(0.0, 2.0)
            )
        )
        if (!req.systemPrompt.isNullOrBlank()) {
            payload["systemInstruction"] = mapOf(
                "parts" to listOf(mapOf("text" to req.systemPrompt))
            )
        }

        val raw = runCatching {
            restClient.post()
                .uri(
                    "https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent?key={key}",
                    model,
                    apiKey
                )
                .contentType(MediaType.APPLICATION_JSON)
                .body(payload)
                .retrieve()
                .body(String::class.java)
        }.getOrElse { ex ->
            log.error("Gemini API proxy call failed: {}", ex.message)
            throw ResponseStatusException(HttpStatus.BAD_GATEWAY, "External AI provider request failed")
        } ?: throw ResponseStatusException(HttpStatus.BAD_GATEWAY, "Empty response from AI provider")

        val tree = objectMapper.readTree(raw)
        val text = tree.path("candidates").path(0).path("content").path("parts").path(0).path("text").asText("")
        val totalTokens = tree.path("usageMetadata").path("totalTokenCount").asLong(0L)
        return text to totalTokens
    }
}
