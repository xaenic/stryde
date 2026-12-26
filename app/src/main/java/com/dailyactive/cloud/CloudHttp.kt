package com.dailyactive.cloud

import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI

internal val cloudJson = Json { encodeDefaults = true; ignoreUnknownKeys = true }

@Serializable
data class CloudConfig(val supabaseUrl: String = "", val supabaseAnonKey: String = "", val enabled: Boolean = true, val googleEnabled: Boolean = false) {
    internal fun validated(): CloudConfig? {
        val url = runCatching { URI(supabaseUrl.trim().trimEnd('/')) }.getOrNull() ?: return null
        val key = supabaseAnonKey.trim()
        // Release configuration is public. Only official hosted project URLs and client keys belong here.
        if (!enabled || url.scheme != "https" || url.host?.matches(Regex("[a-z0-9]+\\.supabase\\.co")) != true ||
            url.rawPath.isNotEmpty() || url.rawQuery != null || url.rawFragment != null || url.rawUserInfo != null ||
            url.port != -1 || !isClientKey(key)
        ) return null
        return copy(supabaseUrl = url.toString(), supabaseAnonKey = key)
    }

    private fun isClientKey(key: String): Boolean {
        if (key.matches(Regex("sb_publishable_[a-zA-Z0-9_-]+"))) return true
        val parts = key.split('.')
        if (parts.size != 3) return false
        return runCatching {
            val claims = java.util.Base64.getUrlDecoder().decode(parts[1]).decodeToString()
            (cloudJson.parseToJsonElement(claims) as JsonObject)["role"]?.toString() == "\"anon\""
        }.getOrDefault(false)
    }
}

internal class CloudHttpError(val status: Int, val code: String?) : IOException(appString(R.string.cloud_http_error, status))

internal suspend fun cloudRequest(
    url: String,
    body: JsonElement? = null,
    config: CloudConfig? = null,
    token: String? = null,
    method: String = if (body == null) "GET" else "POST",
): String = withContext(Dispatchers.IO) {
    val connection = URI(url).toURL().openConnection() as HttpURLConnection
    try {
        // GitHub redirects public release assets to its CDN. Authenticated requests stay on the configured host.
        connection.instanceFollowRedirects = config == null
        connection.connectTimeout = 10_000
        connection.readTimeout = 15_000
        connection.requestMethod = method
        connection.setRequestProperty("Accept", "application/json")
        config?.let { connection.setRequestProperty("apikey", it.supabaseAnonKey) }
        token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
        if (body != null) {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { it.write(body.toString().encodeToByteArray()) }
        }
        val status = connection.responseCode
        if (status !in 200..299) {
            val code = connection.errorStream?.bufferedReader()?.use { reader ->
                runCatching {
                    val error = cloudJson.parseToJsonElement(reader.readText()) as JsonObject
                    (error["error_code"] ?: error["code"])?.toString()?.trim('"')
                }.getOrNull()
            }
            throw CloudHttpError(status, code)
        }
        connection.inputStream.bufferedReader().use { it.readText() }
    } finally {
        connection.disconnect()
    }
}
