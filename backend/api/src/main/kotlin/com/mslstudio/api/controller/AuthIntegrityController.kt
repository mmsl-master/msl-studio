package com.mslstudio.api.controller

import com.mslstudio.api.domain.ChallengeRequest
import com.mslstudio.api.domain.ChallengeResponse
import com.mslstudio.api.domain.VerifyIntegrityRequest
import com.mslstudio.api.domain.VerifyIntegrityResponse
import com.mslstudio.api.service.PlayIntegrityService
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/v1/auth")
class AuthIntegrityController(
    private val playIntegrityService: PlayIntegrityService
) {
    @PostMapping("/challenge")
    fun createChallenge(@Valid @RequestBody req: ChallengeRequest): ChallengeResponse {
        return playIntegrityService.createChallenge(req)
    }

    @PostMapping("/verify-integrity")
    fun verifyIntegrity(@Valid @RequestBody req: VerifyIntegrityRequest): VerifyIntegrityResponse {
        return playIntegrityService.verifyIntegrity(req)
    }
}
