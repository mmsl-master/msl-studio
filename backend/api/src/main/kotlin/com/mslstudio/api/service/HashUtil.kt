package com.mslstudio.api.service

import java.nio.charset.StandardCharsets
import java.security.MessageDigest

object HashUtil {
    fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
