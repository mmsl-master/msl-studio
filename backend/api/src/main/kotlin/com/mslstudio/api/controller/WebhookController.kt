package com.mslstudio.api.controller

import com.mslstudio.api.domain.PubSubPushEnvelope
import com.mslstudio.api.service.BillingService
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/v1/webhooks")
class WebhookController(
    private val billingService: BillingService
) {
    @PostMapping("/google-play")
    fun handleGooglePlayRtdn(
        @RequestBody envelope: PubSubPushEnvelope,
        @RequestHeader(name = "Authorization", required = false) authHeader: String?,
        @RequestParam(name = "token", required = false) queryToken: String?
    ): Map<String, Any> {
        return billingService.handleRtdnWebhook(envelope, authHeader, queryToken)
    }
}
