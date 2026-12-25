package com.mslstudio.api

import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.nio.charset.StandardCharsets
import java.util.Base64

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MslApiIntegrationTest {

    @Autowired
    lateinit var mockMvc: MockMvc

    @Autowired
    lateinit var objectMapper: ObjectMapper

    private val adminKey = "test-admin-key-12345"

    @Test
    fun `public apps and bootstrap policy work for all 4 real apps`() {
        mockMvc.perform(get("/v1/apps"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.length()").value(4))

        // fishroyale has min=1, latest=49 -> versionCode=49 needs no update
        mockMvc.perform(get("/v1/app/bootstrap").param("appId", "fishroyale").param("versionCode", "49"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.forceUpdate").value(false))
            .andExpect(jsonPath("$.recommendedUpdate").value(false))
            .andExpect(jsonPath("$.config.kidsModeLocked").value(false))

        // quizmath has min=2, latest=3 -> versionCode=1 triggers forceUpdate
        mockMvc.perform(get("/v1/app/bootstrap").param("appId", "quizmath").param("versionCode", "1"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.forceUpdate").value(true))
            .andExpect(jsonPath("$.recommendedUpdate").value(false))
            .andExpect(jsonPath("$.config.kidsModeLocked").value(true))

        // fishroyale has min=1, latest=49 -> versionCode=20 triggers recommendedUpdate
        mockMvc.perform(get("/v1/app/bootstrap").param("appId", "fishroyale").param("versionCode", "20"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.forceUpdate").value(false))
            .andExpect(jsonPath("$.recommendedUpdate").value(true))

        // unknown app -> 404
        mockMvc.perform(get("/v1/app/bootstrap").param("appId", "nonexistent").param("versionCode", "1"))
            .andExpect(status().isNotFound)
    }

    @Test
    fun `play integrity challenge, jwt issue, replay protection, and ai quota 429`() {
        // AI proxy without JWT -> 401
        mockMvc.perform(
            post("/v1/ai/proxy")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"prompt":"2 + 3 = ?"}""")
        ).andExpect(status().isUnauthorized)

        // 1) Request challenge nonce
        val challengeBody = mockMvc.perform(
            post("/v1/auth/challenge")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"appId":"quizmath","deviceHash":"dev-hash-quizmath-001"}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.nonce").isNotEmpty)
            .andReturn().response.contentAsString

        val nonce = objectMapper.readTree(challengeBody).get("nonce").asText()

        // 2) Verify integrity -> receives JWT
        val verifyReq = mapOf(
            "appId" to "quizmath",
            "deviceHash" to "dev-hash-quizmath-001",
            "nonce" to nonce,
            "integrityToken" to "DEV_MOCK_OK:token-123"
        )
        val verifyBody = mockMvc.perform(
            post("/v1/auth/verify-integrity")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(verifyReq))
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.accessToken").isNotEmpty)
            .andExpect(jsonPath("$.verdict").value("MEETS_DEVICE_INTEGRITY"))
            .andReturn().response.contentAsString

        val accessToken = objectMapper.readTree(verifyBody).get("accessToken").asText()
        assertNotNull(accessToken)

        // 3) Nonce replay must be rejected (401)
        mockMvc.perform(
            post("/v1/auth/verify-integrity")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(verifyReq))
        ).andExpect(status().isUnauthorized)

        // 4) AI Proxy calls (quizmath test quota = 2)
        mockMvc.perform(
            post("/v1/ai/proxy")
                .header("Authorization", "Bearer $accessToken")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"prompt":"Give a gentle hint for 7 + 5"}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.quota.usedCount").value(1))
            .andExpect(jsonPath("$.quota.remaining").value(1))

        mockMvc.perform(
            post("/v1/ai/proxy")
                .header("Authorization", "Bearer $accessToken")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"prompt":"Give a gentle hint for 9 + 4"}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.quota.usedCount").value(2))
            .andExpect(jsonPath("$.quota.remaining").value(0))

        // 3rd call exceeds daily quota -> 429 Too Many Requests
        mockMvc.perform(
            post("/v1/ai/proxy")
                .header("Authorization", "Bearer $accessToken")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"prompt":"One more hint"}""")
        ).andExpect(status().isTooManyRequests)

        // Quota endpoint reflects 2/2 used
        mockMvc.perform(
            get("/v1/ai/quota")
                .header("Authorization", "Bearer $accessToken")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.usedCount").value(2))
            .andExpect(jsonPath("$.remaining").value(0))
    }

    @Test
    fun `play billing verification and rtdn webhook revocation with idempotency`() {
        val token = obtainJwt("fishroyale", "dev-hash-fishroyale-001")
        val purchaseToken = "DEV_MOCK_PURCHASE_REMOVE_ADS_001"

        // 1) Verify purchase
        mockMvc.perform(
            post("/v1/billing/verify")
                .header("Authorization", "Bearer $token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """{"productId":"remove_ads","purchaseToken":"$purchaseToken","purchaseType":"INAPP"}"""
                )
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.status").value("ACTIVE"))

        // 2) List entitlements
        mockMvc.perform(
            get("/v1/billing/entitlements")
                .header("Authorization", "Bearer $token")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$[0].productId").value("remove_ads"))
            .andExpect(jsonPath("$[0].status").value("ACTIVE"))

        // 3) RTDN voided purchase webhook revokes entitlement
        val rtdnJson = """
            {
              "packageName": "com.msl.studio.fishroyale",
              "voidedPurchaseNotification": {
                "purchaseToken": "$purchaseToken"
              }
            }
        """.trimIndent()
        val encoded = Base64.getEncoder().encodeToString(rtdnJson.toByteArray(StandardCharsets.UTF_8))
        val envelope = """{"message":{"data":"$encoded","messageId":"msg-rtdn-1001"}}"""

        mockMvc.perform(
            post("/v1/webhooks/google-play")
                .param("token", "test-pubsub-secret")
                .contentType(MediaType.APPLICATION_JSON)
                .content(envelope)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.status").value("PROCESSED"))
            .andExpect(jsonPath("$.updatedEntitlements").value(1))

        // Duplicate webhook messageId is ignored idempotently
        mockMvc.perform(
            post("/v1/webhooks/google-play")
                .param("token", "test-pubsub-secret")
                .contentType(MediaType.APPLICATION_JSON)
                .content(envelope)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.status").value("DUPLICATE_IGNORED"))

        // Entitlement is now REVOKED
        mockMvc.perform(
            get("/v1/billing/entitlements")
                .header("Authorization", "Bearer $token")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$[0].status").value("REVOKED"))
    }

    @Test
    fun `support forms and admin console apis work end to end`() {
        // Admin endpoint without key -> 401
        mockMvc.perform(get("/v1/admin/summary"))
            .andExpect(status().isUnauthorized)

        // Create inquiry
        val inqBody = mockMvc.perform(
            post("/v1/inquiries")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"appId":"quizlogic","email":"parent@example.com","type":"PARENT_SUPPORT","message":"스크린타임 설정 문의합니다."}""")
        )
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.status").value("RECEIVED"))
            .andReturn().response.contentAsString
        val inquiryId = objectMapper.readTree(inqBody).get("inquiryId").asText()

        // Create deletion request
        val delBody = mockMvc.perform(
            post("/v1/deletion-requests")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"appId":"fishroyale","email":"player@example.com","userIdentifier":"shark-99","reason":"Delete account"}""")
        )
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.status").value("PENDING"))
            .andReturn().response.contentAsString
        val requestId = objectMapper.readTree(delBody).get("requestId").asText()

        // Admin summary works
        mockMvc.perform(get("/v1/admin/summary").header("X-Admin-Key", adminKey))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.totalApps").value(4))

        // Admin resolves inquiry & completes deletion
        mockMvc.perform(
            patch("/v1/admin/inquiries/$inquiryId")
                .header("X-Admin-Key", adminKey)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"status":"RESOLVED","adminNote":"Replied by email"}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.status").value("RESOLVED"))

        mockMvc.perform(
            patch("/v1/admin/deletion-requests/$requestId")
                .header("X-Admin-Key", adminKey)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"status":"COMPLETED","adminNote":"Purged"}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.status").value("COMPLETED"))

        // Admin updates quizword maintenance mode and bootstrap reflects it
        val updateApp = """
            {
              "appId": "quizword",
              "packageName": "com.quizword.app",
              "signingCertSha256": "REPLACE_WITH_PLAY_SIGNING_SHA256",
              "category": "KIDS",
              "isKidsApp": true,
              "minVersionCode": 3,
              "latestVersionCode": 6,
              "maintenanceMode": true,
              "maintenanceMessage": "단어장 업데이트 점검 중",
              "storeUrl": "https://play.google.com/store/apps/details?id=com.quizword.app",
              "config": {"kidsModeLocked": true, "dailyAiQuota": 25}
            }
        """.trimIndent()

        mockMvc.perform(
            put("/v1/admin/apps/quizword")
                .header("X-Admin-Key", adminKey)
                .contentType(MediaType.APPLICATION_JSON)
                .content(updateApp)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.maintenanceMode").value(true))

        val bootResp = mockMvc.perform(get("/v1/app/bootstrap").param("appId", "quizword").param("versionCode", "2"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.forceUpdate").value(true))
            .andExpect(jsonPath("$.maintenanceMode").value(true))
            .andReturn().response.contentAsString

        assertEquals("단어장 업데이트 점검 중", objectMapper.readTree(bootResp).get("maintenanceMessage").asText())
    }

    private fun obtainJwt(appId: String, deviceHash: String): String {
        val cBody = mockMvc.perform(
            post("/v1/auth/challenge")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"appId":"$appId","deviceHash":"$deviceHash"}""")
        ).andExpect(status().isOk).andReturn().response.contentAsString

        val nonce = objectMapper.readTree(cBody).get("nonce").asText()
        val vBody = mockMvc.perform(
            post("/v1/auth/verify-integrity")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"appId":"$appId","deviceHash":"$deviceHash","nonce":"$nonce","integrityToken":"DEV_MOCK_OK:1"}""")
        ).andExpect(status().isOk).andReturn().response.contentAsString

        return objectMapper.readTree(vBody).get("accessToken").asText()
    }
}
