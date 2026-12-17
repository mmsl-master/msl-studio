package com.mslstudio.api.service

import com.mslstudio.api.config.MslProperties
import org.slf4j.LoggerFactory
import org.springframework.http.MediaType
import org.springframework.stereotype.Service
import org.springframework.web.client.RestClient

@Service
class TelegramNotifier(
    private val props: MslProperties,
    private val restClient: RestClient
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun send(message: String) {
        val token = props.telegram.botToken.trim()
        val chatId = props.telegram.chatId.trim()
        if (token.isBlank() || chatId.isBlank() || token.startsWith("CHANGE_ME")) {
            log.debug("Telegram notification skipped (not configured): {}", message)
            return
        }

        runCatching {
            restClient.post()
                .uri("https://api.telegram.org/bot{token}/sendMessage", token)
                .contentType(MediaType.APPLICATION_JSON)
                .body(
                    mapOf(
                        "chat_id" to chatId,
                        "text" to message,
                        "disable_web_page_preview" to true
                    )
                )
                .retrieve()
                .toBodilessEntity()
        }.onFailure { ex ->
            log.warn("Failed to deliver Telegram notification: {}", ex.message)
        }
    }
}
