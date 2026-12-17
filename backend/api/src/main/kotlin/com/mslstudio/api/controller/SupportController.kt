package com.mslstudio.api.controller

import com.mslstudio.api.domain.DeletionCreatedResponse
import com.mslstudio.api.domain.DeletionRequestDto
import com.mslstudio.api.domain.InquiryCreatedResponse
import com.mslstudio.api.domain.InquiryRequest
import com.mslstudio.api.service.TelegramNotifier
import com.mslstudio.api.service.TurnstileService
import jakarta.servlet.http.HttpServletRequest
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID

@RestController
@RequestMapping("/v1")
class SupportController(
    private val jdbc: JdbcTemplate,
    private val turnstileService: TurnstileService,
    private val telegramNotifier: TelegramNotifier
) {
    @PostMapping("/inquiries")
    @ResponseStatus(HttpStatus.CREATED)
    fun createInquiry(
        request: HttpServletRequest,
        @RequestHeader(name = "X-Turnstile-Token", required = false) headerToken: String?,
        @Valid @RequestBody req: InquiryRequest
    ): InquiryCreatedResponse {
        val token = req.turnstileToken ?: headerToken
        turnstileService.verifyOrThrow(token, resolveClientIp(request))

        val id = UUID.randomUUID()
        val now = Timestamp.from(Instant.now())
        val appId = req.appId?.takeIf { it.isNotBlank() } ?: "general"

        jdbc.update(
            """
            INSERT INTO inquiries (inquiry_id, app_id, email, inquiry_type, message, status, created_at, updated_at)
            VALUES (?, ?, ?, ?, ?, 'OPEN', ?, ?)
            """.trimIndent(),
            id, appId, req.email.trim(), req.type.trim(), req.message.trim(), now, now
        )

        telegramNotifier.send(
            "📩 [MSL 새 문의 접수]\nApp: $appId\nType: ${req.type}\nFrom: ${req.email}\nMessage: ${req.message.take(200)}"
        )

        return InquiryCreatedResponse(inquiryId = id.toString(), status = "RECEIVED")
    }

    @PostMapping("/deletion-requests")
    @ResponseStatus(HttpStatus.CREATED)
    fun createDeletionRequest(
        request: HttpServletRequest,
        @RequestHeader(name = "X-Turnstile-Token", required = false) headerToken: String?,
        @Valid @RequestBody req: DeletionRequestDto
    ): DeletionCreatedResponse {
        val token = req.turnstileToken ?: headerToken
        turnstileService.verifyOrThrow(token, resolveClientIp(request))

        val id = UUID.randomUUID()
        val now = Timestamp.from(Instant.now())

        jdbc.update(
            """
            INSERT INTO deletion_requests (request_id, app_id, email, user_identifier, reason, status, created_at)
            VALUES (?, ?, ?, ?, ?, 'PENDING', ?)
            """.trimIndent(),
            id, req.appId.trim(), req.email.trim(), req.userIdentifier?.trim(), req.reason?.trim(), now
        )

        telegramNotifier.send(
            "🗑️ [MSL 계정/데이터 삭제 요청]\nApp: ${req.appId}\nEmail: ${req.email}\nUserID: ${req.userIdentifier ?: "-"}\nID: $id"
        )

        return DeletionCreatedResponse(requestId = id.toString(), status = "PENDING")
    }

    private fun resolveClientIp(request: HttpServletRequest): String? {
        return request.getHeader("CF-Connecting-IP")
            ?: request.getHeader("X-Forwarded-For")?.split(",")?.firstOrNull()?.trim()
            ?: request.remoteAddr
    }
}
