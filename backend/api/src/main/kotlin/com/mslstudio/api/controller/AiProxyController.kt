package com.mslstudio.api.controller

import com.mslstudio.api.config.JWT_PRINCIPAL_ATTR
import com.mslstudio.api.domain.AiProxyRequest
import com.mslstudio.api.domain.AiProxyResponse
import com.mslstudio.api.domain.QuotaStatusResponse
import com.mslstudio.api.service.AiProxyService
import com.mslstudio.api.service.JwtPrincipal
import jakarta.servlet.http.HttpServletRequest
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException

@RestController
@RequestMapping("/v1/ai")
class AiProxyController(
    private val aiProxyService: AiProxyService
) {
    @PostMapping("/proxy")
    fun proxy(
        request: HttpServletRequest,
        @Valid @RequestBody body: AiProxyRequest
    ): AiProxyResponse {
        val principal = extractPrincipal(request)
        return aiProxyService.proxyPrompt(principal, body)
    }

    @GetMapping("/quota")
    fun quota(request: HttpServletRequest): QuotaStatusResponse {
        val principal = extractPrincipal(request)
        return aiProxyService.getQuotaStatus(principal)
    }

    private fun extractPrincipal(request: HttpServletRequest): JwtPrincipal {
        return request.getAttribute(JWT_PRINCIPAL_ATTR) as? JwtPrincipal
            ?: throw ResponseStatusException(HttpStatus.UNAUTHORIZED, "Missing authenticated principal")
    }
}
