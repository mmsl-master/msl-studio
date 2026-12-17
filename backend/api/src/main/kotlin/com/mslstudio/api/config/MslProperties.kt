package com.mslstudio.api.config

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "msl")
data class MslProperties(
    val cors: CorsProps = CorsProps(),
    val jwt: JwtProps = JwtProps(),
    val admin: AdminProps = AdminProps(),
    val dev: DevProps = DevProps(),
    val google: GoogleProps = GoogleProps(),
    val turnstile: TurnstileProps = TurnstileProps(),
    val ai: AiProps = AiProps(),
    val telegram: TelegramProps = TelegramProps()
) {
    data class CorsProps(
        val allowedOrigins: String = "http://localhost:8080"
    )

    data class JwtProps(
        val secret: String = "",
        val expirationSeconds: Long = 1800,
        val issuer: String = "msl-studio-api"
    )

    data class AdminProps(
        val apiKey: String = ""
    )

    data class DevProps(
        val allowMockIntegrity: Boolean = false,
        val allowMockBilling: Boolean = false,
        val allowMockAi: Boolean = false
    )

    data class GoogleProps(
        val credentialsPath: String = "",
        val pubsubAudience: String = "",
        val pubsubVerifyToken: String = ""
    )

    data class TurnstileProps(
        val secretKey: String = ""
    )

    data class AiProps(
        val geminiApiKey: String = "",
        val defaultModel: String = "gemini-2.5-flash",
        val defaultDailyQuota: Int = 20,
        val globalDailyAlertThreshold: Long = 5000
    )

    data class TelegramProps(
        val botToken: String = "",
        val chatId: String = ""
    )
}
