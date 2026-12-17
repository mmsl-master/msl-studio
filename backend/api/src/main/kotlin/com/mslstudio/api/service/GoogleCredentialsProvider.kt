package com.mslstudio.api.service

import com.google.auth.oauth2.GoogleCredentials
import com.mslstudio.api.config.MslProperties
import org.springframework.stereotype.Service
import java.io.FileInputStream
import java.nio.file.Files
import java.nio.file.Path

@Service
class GoogleCredentialsProvider(
    private val props: MslProperties
) {
    fun getAccessToken(scope: String): String {
        val path = props.google.credentialsPath.trim()
        val baseCredentials = if (path.isNotBlank() && Files.exists(Path.of(path))) {
            FileInputStream(path).use { GoogleCredentials.fromStream(it) }
        } else {
            GoogleCredentials.getApplicationDefault()
        }
        val scoped = baseCredentials.createScoped(listOf(scope))
        scoped.refreshIfExpired()
        return scoped.accessToken.tokenValue
    }
}
