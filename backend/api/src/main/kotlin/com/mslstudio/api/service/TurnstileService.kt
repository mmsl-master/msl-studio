package com.mslstudio.api.service

import com.mslstudio.api.config.MslProperties
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.stereotype.Service
import org.springframework.util.LinkedMultiValueMap
import org.springframework.web.client.RestClient
import org.springframework.web.server.ResponseStatusException

@Service
class TurnstileService(
    private val props: MslProperties,
    private val restClient: RestClient
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun verifyOrThrow(token: String?, remoteIp: String?) {
        val secret = props.turnstile.secretKey.trim()
        if (secret.isBlank()) {
            // Turnstile secret not configured (local dev / preview)
            return
        }
        if (token.isNullOrBlank()) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Cloudflare Turnstile verification token is required")
        }

        val form = LinkedMultiValueMap<String, String>().apply {
            add("secret", secret)
            add("response", token)
            if (!remoteIp.isNullOrBlank()) add("remoteip", remoteIp)
        }

        val result = runCatching {
            restClient.post()
                .uri("https://challenges.cloudflare.com/turnstile/v0/siteverify")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(Map::class.java)
        }.getOrElse { ex ->
            log.error("Turnstile verification request failed: {}", ex.message)
            throw ResponseStatusException(HttpStatus.BAD_GATEWAY, "Turnstile verification unavailable")
        }

        val success = result?.get("success") as? Boolean ?: false
        if (!success) {
            throw ResponseStatusException(HttpStatus.FORBIDDEN, "Turnstile bot verification failed")
        }
    }
}
