package com.mslstudio.api.controller

import com.mslstudio.api.config.JWT_PRINCIPAL_ATTR
import com.mslstudio.api.domain.BillingVerifyRequest
import com.mslstudio.api.domain.EntitlementResponse
import com.mslstudio.api.service.BillingService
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
@RequestMapping("/v1/billing")
class BillingController(
    private val billingService: BillingService
) {
    @PostMapping("/verify")
    fun verifyPurchase(
        request: HttpServletRequest,
        @Valid @RequestBody body: BillingVerifyRequest
    ): EntitlementResponse {
        val principal = extractPrincipal(request)
        return billingService.verifyPurchase(principal, body)
    }

    @GetMapping("/entitlements")
    fun listEntitlements(request: HttpServletRequest): List<EntitlementResponse> {
        val principal = extractPrincipal(request)
        return billingService.getEntitlements(principal)
    }

    private fun extractPrincipal(request: HttpServletRequest): JwtPrincipal {
        return request.getAttribute(JWT_PRINCIPAL_ATTR) as? JwtPrincipal
            ?: throw ResponseStatusException(HttpStatus.UNAUTHORIZED, "Missing authenticated principal")
    }
}
