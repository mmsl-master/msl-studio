package com.mslstudio.api.config

import com.fasterxml.jackson.databind.ObjectMapper
import com.mslstudio.api.domain.ErrorResponse
import com.mslstudio.api.service.JwtPrincipal
import com.mslstudio.api.service.JwtService
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.core.annotation.Order
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.OffsetDateTime

const val JWT_PRINCIPAL_ATTR = "msl.jwt.principal"

@Component
@Order(1)
class JwtAuthFilter(
    private val jwtService: JwtService,
    private val objectMapper: ObjectMapper
) : OncePerRequestFilter() {

    override fun shouldNotFilter(request: HttpServletRequest): Boolean {
        if (request.method.equals(HttpMethod.OPTIONS.name(), ignoreCase = true)) return true
        val path = request.requestURI
        return !(path.startsWith("/v1/ai/") || path.startsWith("/v1/billing/"))
    }

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain
    ) {
        val header = request.getHeader("Authorization")
        if (header.isNullOrBlank() || !header.startsWith("Bearer ")) {
            writeUnauthorized(response, "Missing Bearer access token")
            return
        }

        val token = header.removePrefix("Bearer ").trim()
        val principal: JwtPrincipal? = jwtService.verifyToken(token)
        if (principal == null) {
            writeUnauthorized(response, "Invalid or expired access token")
            return
        }

        request.setAttribute(JWT_PRINCIPAL_ATTR, principal)
        filterChain.doFilter(request, response)
    }

    private fun writeUnauthorized(response: HttpServletResponse, message: String) {
        response.status = HttpServletResponse.SC_UNAUTHORIZED
        response.contentType = MediaType.APPLICATION_JSON_VALUE
        response.characterEncoding = StandardCharsets.UTF_8.name()
        val payload = ErrorResponse(
            error = "UNAUTHORIZED",
            message = message,
            timestamp = OffsetDateTime.now().toString()
        )
        response.writer.write(objectMapper.writeValueAsString(payload))
    }
}

@Component
@Order(2)
class AdminAuthFilter(
    private val props: MslProperties,
    private val objectMapper: ObjectMapper
) : OncePerRequestFilter() {

    override fun shouldNotFilter(request: HttpServletRequest): Boolean {
        if (request.method.equals(HttpMethod.OPTIONS.name(), ignoreCase = true)) return true
        return !request.requestURI.startsWith("/v1/admin/")
    }

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain
    ) {
        val expected = props.admin.apiKey
        val provided = request.getHeader("X-Admin-Key") ?: ""

        if (expected.isBlank() || !MessageDigest.isEqual(
                expected.toByteArray(StandardCharsets.UTF_8),
                provided.toByteArray(StandardCharsets.UTF_8)
            )
        ) {
            response.status = HttpServletResponse.SC_UNAUTHORIZED
            response.contentType = MediaType.APPLICATION_JSON_VALUE
            response.characterEncoding = StandardCharsets.UTF_8.name()
            val payload = ErrorResponse(
                error = "ADMIN_UNAUTHORIZED",
                message = "Invalid or missing X-Admin-Key header",
                timestamp = OffsetDateTime.now().toString()
            )
            response.writer.write(objectMapper.writeValueAsString(payload))
            return
        }

        filterChain.doFilter(request, response)
    }
}
