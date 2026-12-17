package com.mslstudio.api.domain

import jakarta.validation.constraints.Email
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size

data class ErrorResponse(
    val error: String,
    val message: String,
    val timestamp: String,
    val details: Map<String, String>? = null
)

// === App Bootstrap & Catalog ===
data class BootstrapResponse(
    val appId: String,
    val forceUpdate: Boolean,
    val recommendedUpdate: Boolean,
    val latestVersionCode: Int,
    val minSupportedVersionCode: Int,
    val maintenanceMode: Boolean,
    val maintenanceMessage: String?,
    val storeUrl: String?,
    val config: Map<String, Any?>
)

data class PublicAppSummary(
    val appId: String,
    val packageName: String,
    val category: String,
    val isKidsApp: Boolean,
    val minVersionCode: Int,
    val latestVersionCode: Int,
    val maintenanceMode: Boolean,
    val storeUrl: String?,
    val config: Map<String, Any?>
)

// === Play Integrity & Short-lived JWT ===
data class ChallengeRequest(
    @field:NotBlank val appId: String,
    @field:NotBlank @field:Size(min = 8, max = 128) val deviceHash: String
)

data class ChallengeResponse(
    val nonce: String,
    val expiresInSeconds: Long
)

data class VerifyIntegrityRequest(
    @field:NotBlank val appId: String,
    @field:NotBlank val deviceHash: String,
    @field:NotBlank val nonce: String,
    @field:NotBlank val integrityToken: String,
    val userId: String? = null
)

data class VerifyIntegrityResponse(
    val accessToken: String,
    val tokenType: String = "Bearer",
    val expiresInSeconds: Long,
    val verdict: String
)

// === AI Proxy & Quota ===
data class AiProxyRequest(
    @field:NotBlank @field:Size(max = 4000) val prompt: String,
    val systemPrompt: String? = null,
    val model: String? = null,
    val maxOutputTokens: Int? = 512,
    val temperature: Double? = 0.7
)

data class AiProxyResponse(
    val appId: String,
    val model: String,
    val output: String,
    val tokensUsed: Long,
    val quota: QuotaStatusResponse
)

data class QuotaStatusResponse(
    val appId: String,
    val subjectId: String,
    val periodDate: String,
    val usedCount: Int,
    val dailyLimit: Int,
    val remaining: Int,
    val tokensUsed: Long
)

// === Play Billing & RTDN ===
data class BillingVerifyRequest(
    @field:NotBlank val productId: String,
    @field:NotBlank val purchaseToken: String,
    val purchaseType: String = "INAPP", // INAPP | SUBS
    val userId: String? = null
)

data class EntitlementResponse(
    val entitlementId: String,
    val appId: String,
    val productId: String,
    val status: String,
    val expiresAt: String?,
    val updatedAt: String
)

data class PubSubPushEnvelope(
    val message: PubSubMessage,
    val subscription: String? = null
)

data class PubSubMessage(
    val data: String,
    val messageId: String,
    val publishTime: String? = null
)

// === Support & Account Deletion ===
data class InquiryRequest(
    val appId: String? = "general",
    @field:Email @field:NotBlank val email: String,
    val type: String = "GENERAL_INQUIRY",
    @field:NotBlank @field:Size(max = 4000) val message: String,
    val turnstileToken: String? = null
)

data class InquiryCreatedResponse(
    val inquiryId: String,
    val status: String
)

data class DeletionRequestDto(
    @field:NotBlank val appId: String,
    @field:Email @field:NotBlank val email: String,
    val userIdentifier: String? = null,
    val reason: String? = null,
    val turnstileToken: String? = null
)

data class DeletionCreatedResponse(
    val requestId: String,
    val status: String
)

// === Admin Console DTOs ===
data class AdminAppRecord(
    val appId: String,
    val packageName: String,
    val signingCertSha256: String,
    val category: String,
    val isKidsApp: Boolean,
    val minVersionCode: Int,
    val latestVersionCode: Int,
    val maintenanceMode: Boolean,
    val maintenanceMessage: String?,
    val storeUrl: String?,
    val config: Map<String, Any?>,
    val updatedAt: String
)

data class AdminAppUpsertRequest(
    @field:NotBlank val appId: String,
    @field:NotBlank val packageName: String,
    @field:NotBlank val signingCertSha256: String,
    @field:NotBlank val category: String, // KIDS | GAME
    val isKidsApp: Boolean = false,
    @field:Min(1) val minVersionCode: Int = 1,
    @field:Min(1) val latestVersionCode: Int = 1,
    val maintenanceMode: Boolean = false,
    val maintenanceMessage: String? = null,
    val storeUrl: String? = null,
    val config: Map<String, Any?> = emptyMap()
)

data class AdminInquiryRecord(
    val inquiryId: String,
    val appId: String?,
    val email: String,
    val inquiryType: String,
    val message: String,
    val status: String,
    val adminNote: String?,
    val createdAt: String
)

data class AdminStatusUpdateRequest(
    @field:NotBlank val status: String,
    val adminNote: String? = null
)

data class AdminDeletionRecord(
    val requestId: String,
    val appId: String,
    val email: String,
    val userIdentifier: String?,
    val reason: String?,
    val status: String,
    val adminNote: String?,
    val createdAt: String,
    val completedAt: String?
)

data class AdminDashboardSummary(
    val totalApps: Int,
    val openInquiries: Int,
    val pendingDeletions: Int,
    val verifiedDevices: Int,
    val activeEntitlements: Int,
    val todayAiRequests: Long,
    val todayAiTokens: Long
)
