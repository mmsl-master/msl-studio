package com.mslstudio.api.controller

import com.fasterxml.jackson.databind.ObjectMapper
import com.mslstudio.api.domain.BootstrapResponse
import com.mslstudio.api.domain.PublicAppSummary
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException

@RestController
@RequestMapping("/v1")
class AppBootstrapController(
    private val jdbc: JdbcTemplate,
    private val objectMapper: ObjectMapper
) {
    @GetMapping("/app/bootstrap")
    fun bootstrap(
        @RequestParam appId: String,
        @RequestParam versionCode: Int
    ): BootstrapResponse {
        val result = jdbc.query(
            """
            SELECT app_id, min_version_code, latest_version_code,
                   maintenance_mode, maintenance_message, store_url, config_json
            FROM apps
            WHERE app_id = ?
            """.trimIndent(),
            { rs, _ ->
                val minVer = rs.getInt("min_version_code")
                val latestVer = rs.getInt("latest_version_code")
                val configMap = parseJsonMap(rs.getString("config_json"))
                BootstrapResponse(
                    appId = rs.getString("app_id"),
                    forceUpdate = versionCode < minVer,
                    recommendedUpdate = versionCode in minVer until latestVer,
                    latestVersionCode = latestVer,
                    minSupportedVersionCode = minVer,
                    maintenanceMode = rs.getBoolean("maintenance_mode"),
                    maintenanceMessage = rs.getString("maintenance_message"),
                    storeUrl = rs.getString("store_url"),
                    config = configMap
                )
            },
            appId
        ).firstOrNull()

        return result ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown appId: $appId")
    }

    @GetMapping("/apps")
    fun listPublicApps(): List<PublicAppSummary> {
        return jdbc.query(
            """
            SELECT app_id, package_name, category, is_kids_app,
                   min_version_code, latest_version_code, maintenance_mode, store_url, config_json
            FROM apps
            ORDER BY is_kids_app DESC, app_id ASC
            """.trimIndent()
        ) { rs, _ ->
            PublicAppSummary(
                appId = rs.getString("app_id"),
                packageName = rs.getString("package_name"),
                category = rs.getString("category"),
                isKidsApp = rs.getBoolean("is_kids_app"),
                minVersionCode = rs.getInt("min_version_code"),
                latestVersionCode = rs.getInt("latest_version_code"),
                maintenanceMode = rs.getBoolean("maintenance_mode"),
                storeUrl = rs.getString("store_url"),
                config = parseJsonMap(rs.getString("config_json"))
            )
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
