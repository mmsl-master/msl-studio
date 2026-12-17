package com.mslstudio.common.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class BootstrapPolicy(
    val forceUpdate: Boolean,
    val maintenanceMode: Boolean,
    val maintenanceMessage: String?,
    val storeUrl: String?
)

/**
 * 의존성 없는 초경량 부트스트랩 호출 예제 (Retrofit/Ktor로 교체 가능)
 * 앱 실행 직후 OCI 백엔드 GET /v1/app/bootstrap 호출
 */
object AppBootstrapClient {
    private const val BASE_URL = "https://api.msl-studio.com"

    suspend fun fetchPolicy(appId: String, versionCode: Int): Result<BootstrapPolicy> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = URL("$BASE_URL/v1/app/bootstrap?appId=$appId&versionCode=$versionCode")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 5000
                    readTimeout = 5000
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                BootstrapPolicy(
                    forceUpdate = json.optBoolean("forceUpdate", false),
                    maintenanceMode = json.optBoolean("maintenanceMode", false),
                    maintenanceMessage = json.optString("maintenanceMessage").ifBlank { null },
                    storeUrl = json.optString("storeUrl").ifBlank { null }
                )
            }
        }
}
