package com.mslstudio.api.controller

import com.fasterxml.jackson.databind.ObjectMapper
import com.mslstudio.api.domain.AdminAppRecord
import com.mslstudio.api.domain.AdminAppUpsertRequest
import com.mslstudio.api.domain.AdminDashboardSummary
import com.mslstudio.api.domain.AdminDeletionRecord
import com.mslstudio.api.domain.AdminInquiryRecord
import com.mslstudio.api.domain.AdminStatusUpdateRequest
import com.mslstudio.api.service.DbDialect
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import java.sql.Date
import java.sql.Timestamp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

@RestController
@RequestMapping("/v1/admin")
class AdminController(
    private val jdbc: JdbcTemplate,
    private val dialect: DbDialect,
    private val objectMapper: ObjectMapper
) {
    private val kstZone = ZoneId.of("Asia/Seoul")

    @GetMapping("/summary")
    fun summary(): AdminDashboardSummary {
        val today = Date.valueOf(LocalDate.now(kstZone))
        val totalApps = jdbc.queryForObject("SELECT COUNT(*) FROM apps", Int::class.java) ?: 0
        val openInquiries = jdbc.queryForObject(
            "SELECT COUNT(*) FROM inquiries WHERE status = 'OPEN'",
            Int::class.java
        ) ?: 0
        val pendingDeletions = jdbc.queryForObject(
            "SELECT COUNT(*) FROM deletion_requests WHERE status = 'PENDING'",
            Int::class.java
        ) ?: 0
        val verifiedDevices = jdbc.queryForObject("SELECT COUNT(*) FROM devices", Int::class.java) ?: 0
        val activeEntitlements = jdbc.queryForObject(
            "SELECT COUNT(*) FROM entitlements WHERE status = 'ACTIVE'",
            Int::class.java
        ) ?: 0
        val todayAiRequests = jdbc.queryForObject(
            "SELECT COALESCE(SUM(request_count), 0) FROM usage_quotas WHERE period_date = ?",
            Long::class.java,
            today
        ) ?: 0L
        val todayAiTokens = jdbc.queryForObject(
            "SELECT COALESCE(SUM(tokens_used), 0) FROM usage_quotas WHERE period_date = ?",
            Long::class.java,
            today
        ) ?: 0L

        return AdminDashboardSummary(
            totalApps = totalApps,
            openInquiries = openInquiries,
            pendingDeletions = pendingDeletions,
            verifiedDevices = verifiedDevices,
            activeEntitlements = activeEntitlements,
            todayAiRequests = todayAiRequests,
            todayAiTokens = todayAiTokens
        )
    }

    @GetMapping("/apps")
    fun listApps(): List<AdminAppRecord> {
        return jdbc.query(
            """
            SELECT app_id, package_name, signing_cert_sha256, category, is_kids_app,
                   min_version_code, latest_version_code, maintenance_mode, maintenance_message,
                   store_url, config_json, updated_at
            FROM apps
            ORDER BY is_kids_app DESC, app_id ASC
            """.trimIndent()
        ) { rs, _ ->
            AdminAppRecord(
                appId = rs.getString("app_id"),
                packageName = rs.getString("package_name"),
                signingCertSha256 = rs.getString("signing_cert_sha256"),
                category = rs.getString("category"),
                isKidsApp = rs.getBoolean("is_kids_app"),
                minVersionCode = rs.getInt("min_version_code"),
                latestVersionCode = rs.getInt("latest_version_code"),
                maintenanceMode = rs.getBoolean("maintenance_mode"),
                maintenanceMessage = rs.getString("maintenance_message"),
                storeUrl = rs.getString("store_url"),
                config = parseJsonMap(rs.getString("config_json")),
                updatedAt = rs.getTimestamp("updated_at").toInstant().toString()
            )
        }
    }

    @PutMapping("/apps/{appId}")
    fun upsertApp(
        @PathVariable appId: String,
        @Valid @RequestBody req: AdminAppUpsertRequest
    ): AdminAppRecord {
        if (appId != req.appId) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Path appId does not match body appId")
        }
        val normalizedCategory = req.category.uppercase()
        if (normalizedCategory !in setOf("KIDS", "GAME")) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "category must be KIDS or GAME")
        }

        val now = Timestamp.from(Instant.now())
        val configJson = objectMapper.writeValueAsString(req.config)
        val jsonExpr = dialect.jsonParamExpr()

        val exists = jdbc.queryForObject(
            "SELECT COUNT(*) FROM apps WHERE app_id = ?",
            Int::class.java,
            appId
        ) ?: 0

        if (exists == 0) {
            jdbc.update(
                """
                INSERT INTO apps (
                    app_id, package_name, signing_cert_sha256, category, is_kids_app,
                    min_version_code, latest_version_code, maintenance_mode, maintenance_message,
                    store_url, config_json, created_at, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, $jsonExpr, ?, ?)
                """.trimIndent(),
                appId, req.packageName, req.signingCertSha256, normalizedCategory, req.isKidsApp,
                req.minVersionCode, req.latestVersionCode, req.maintenanceMode, req.maintenanceMessage,
                req.storeUrl, configJson, now, now
            )
        } else {
            jdbc.update(
                """
                UPDATE apps
                SET package_name = ?,
                    signing_cert_sha256 = ?,
                    category = ?,
                    is_kids_app = ?,
                    min_version_code = ?,
                    latest_version_code = ?,
                    maintenance_mode = ?,
                    maintenance_message = ?,
                    store_url = ?,
                    config_json = $jsonExpr,
                    updated_at = ?
                WHERE app_id = ?
                """.trimIndent(),
                req.packageName, req.signingCertSha256, normalizedCategory, req.isKidsApp,
                req.minVersionCode, req.latestVersionCode, req.maintenanceMode, req.maintenanceMessage,
                req.storeUrl, configJson, now, appId
            )
        }

        return listApps().first { it.appId == appId }
    }

    @GetMapping("/inquiries")
    fun listInquiries(
        @RequestParam(required = false) status: String?
    ): List<AdminInquiryRecord> {
        val sql = if (status.isNullOrBlank()) {
            """
            SELECT inquiry_id, app_id, email, inquiry_type, message, status, admin_note, created_at
            FROM inquiries
            ORDER BY created_at DESC
            LIMIT 100
            """.trimIndent()
        } else {
            """
            SELECT inquiry_id, app_id, email, inquiry_type, message, status, admin_note, created_at
            FROM inquiries
            WHERE status = ?
            ORDER BY created_at DESC
            LIMIT 100
            """.trimIndent()
        }

        val mapper = { rs: java.sql.ResultSet, _: Int ->
            AdminInquiryRecord(
                inquiryId = rs.getObject("inquiry_id").toString(),
                appId = rs.getString("app_id"),
                email = rs.getString("email"),
                inquiryType = rs.getString("inquiry_type"),
                message = rs.getString("message"),
                status = rs.getString("status"),
                adminNote = rs.getString("admin_note"),
                createdAt = rs.getTimestamp("created_at").toInstant().toString()
            )
        }

        return if (status.isNullOrBlank()) {
            jdbc.query(sql, mapper)
        } else {
            jdbc.query(sql, mapper, status.uppercase())
        }
    }

    @PatchMapping("/inquiries/{inquiryId}")
    fun updateInquiryStatus(
        @PathVariable inquiryId: String,
        @Valid @RequestBody req: AdminStatusUpdateRequest
    ): Map<String, String> {
        val uuid = parseUuid(inquiryId)
        val normalized = req.status.uppercase()
        if (normalized !in setOf("OPEN", "IN_PROGRESS", "RESOLVED", "CLOSED")) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid inquiry status: $normalized")
        }
        val updated = jdbc.update(
            "UPDATE inquiries SET status = ?, admin_note = ?, updated_at = ? WHERE inquiry_id = ?",
            normalized, req.adminNote, Timestamp.from(Instant.now()), uuid
        )
        if (updated == 0) {
            throw ResponseStatusException(HttpStatus.NOT_FOUND, "Inquiry not found: $inquiryId")
        }
        return mapOf("inquiryId" to inquiryId, "status" to normalized)
    }

    @GetMapping("/deletion-requests")
    fun listDeletionRequests(
        @RequestParam(required = false) status: String?
    ): List<AdminDeletionRecord> {
        val sql = if (status.isNullOrBlank()) {
            """
            SELECT request_id, app_id, email, user_identifier, reason, status, admin_note, created_at, completed_at
            FROM deletion_requests
            ORDER BY created_at DESC
            LIMIT 100
            """.trimIndent()
        } else {
            """
            SELECT request_id, app_id, email, user_identifier, reason, status, admin_note, created_at, completed_at
            FROM deletion_requests
            WHERE status = ?
            ORDER BY created_at DESC
            LIMIT 100
            """.trimIndent()
        }

        val mapper = { rs: java.sql.ResultSet, _: Int ->
            AdminDeletionRecord(
                requestId = rs.getObject("request_id").toString(),
                appId = rs.getString("app_id"),
                email = rs.getString("email"),
                userIdentifier = rs.getString("user_identifier"),
                reason = rs.getString("reason"),
                status = rs.getString("status"),
                adminNote = rs.getString("admin_note"),
                createdAt = rs.getTimestamp("created_at").toInstant().toString(),
                completedAt = rs.getTimestamp("completed_at")?.toInstant()?.toString()
            )
        }

        return if (status.isNullOrBlank()) {
            jdbc.query(sql, mapper)
        } else {
            jdbc.query(sql, mapper, status.uppercase())
        }
    }

    @PatchMapping("/deletion-requests/{requestId}")
    fun updateDeletionStatus(
        @PathVariable requestId: String,
        @Valid @RequestBody req: AdminStatusUpdateRequest
    ): Map<String, String> {
        val uuid = parseUuid(requestId)
        val normalized = req.status.uppercase()
        if (normalized !in setOf("PENDING", "VERIFIED", "COMPLETED", "REJECTED")) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid deletion status: $normalized")
        }
        val completedAt = if (normalized == "COMPLETED") Timestamp.from(Instant.now()) else null
        val updated = jdbc.update(
            "UPDATE deletion_requests SET status = ?, admin_note = ?, completed_at = ? WHERE request_id = ?",
            normalized, req.adminNote, completedAt, uuid
        )
        if (updated == 0) {
            throw ResponseStatusException(HttpStatus.NOT_FOUND, "Deletion request not found: $requestId")
        }
        return mapOf("requestId" to requestId, "status" to normalized)
    }

    private fun parseUuid(raw: String): UUID {
        return runCatching { UUID.fromString(raw) }.getOrElse {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid UUID: $raw")
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun parseJsonMap(raw: String?): Map<String, Any?> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            objectMapper.readValue(raw, Map::class.java) as Map<String, Any?>
        }.getOrDefault(emptyMap())
    }
}
