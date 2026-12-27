package com.dailyactive.data

import android.content.Context
import com.dailyactive.BuildConfig
import com.dailyactive.domain.DiscoveredTrail
import com.dailyactive.domain.PlaceResult
import com.dailyactive.domain.SearchArea
import com.dailyactive.domain.TrailCategory
import com.dailyactive.domain.overpassQuery
import com.dailyactive.domain.parseNominatim
import com.dailyactive.domain.parseOverpassTrails
import com.dailyactive.domain.trailSearchKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Why a search found nothing to show, so the screen can say something useful. */
class TrailSearchException(val kind: Kind, cause: Throwable? = null) : IOException(kind.name, cause) {
    enum class Kind { Offline, Busy, Failed }
}

/**
 * Finds trails on OpenStreetMap (Overpass) and places by name (Nominatim). Both are free public
 * services with usage policies: identify the app, cache answers, and never search on every keystroke.
 * Answers are cached for a week in cacheDir, so reopening a search costs nothing and works offline.
 */
class TrailDiscovery(context: Context) {
    private val cacheDir = File(context.cacheDir, "trail-discovery")
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .build()

    suspend fun search(category: TrailCategory, area: SearchArea): List<DiscoveredTrail> = withContext(Dispatchers.IO) {
        val key = trailSearchKey(category, area)
        val cached = File(cacheDir, "$key.json")
        val body = cached.takeIf { it.exists() && System.currentTimeMillis() - it.lastModified() < CACHE_MS }?.readText()
            ?: fetchOverpass(overpassQuery(category, area)).also { save(cached, it) }
        withContext(Dispatchers.Default) { parseOverpassTrails(body, category, area) }
    }

    suspend fun places(query: String): List<PlaceResult> = withContext(Dispatchers.IO) {
        val q = query.trim().take(120)
        if (q.isEmpty()) return@withContext emptyList()
        val url = "https://nominatim.openstreetmap.org/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", q)
            .addQueryParameter("format", "jsonv2")
            .addQueryParameter("limit", "6")
            .build()
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).header("Accept-Language", java.util.Locale.getDefault().toLanguageTag()).build()
        val text = try {
            client.newCall(request).execute().use { response ->
                if (response.code == 429) throw TrailSearchException(TrailSearchException.Kind.Busy)
                if (!response.isSuccessful) throw TrailSearchException(TrailSearchException.Kind.Failed)
                response.body?.string().orEmpty()
            }
        } catch (e: TrailSearchException) {
            throw e
        } catch (e: IOException) {
            throw TrailSearchException(TrailSearchException.Kind.Offline, e)
        }
        parseNominatim(text)
    }

    /** Tries each public Overpass server in turn: the main one is often busy at peak hours. */
    private fun fetchOverpass(query: String): String {
        var busy = false
        var lastError: IOException? = null
        for (endpoint in ENDPOINTS) {
            val request = Request.Builder().url(endpoint)
                .header("User-Agent", USER_AGENT)
                .post(FormBody.Builder().add("data", query).build())
                .build()
            try {
                client.newCall(request).execute().use { response ->
                    when {
                        response.isSuccessful -> {
                            val text = response.body?.string().orEmpty()
                            // Overpass reports a timeout or memory limit inside a 200 answer.
                            if (overpassGaveUp(text)) busy = true
                            else return text
                        }
                        response.code == 429 || response.code == 504 || response.code == 503 -> busy = true
                        else -> lastError = IOException("HTTP ${response.code}")
                    }
                }
            } catch (e: IOException) {
                lastError = e
            }
        }
        if (busy) throw TrailSearchException(TrailSearchException.Kind.Busy)
        throw TrailSearchException(
            if (lastError is java.net.UnknownHostException || lastError is java.net.ConnectException) TrailSearchException.Kind.Offline
            else TrailSearchException.Kind.Failed,
            lastError,
        )
    }

    private fun save(file: File, body: String) {
        runCatching {
            cacheDir.mkdirs()
            file.writeText(body)
            // Keep the cache small: the 40 newest searches.
            cacheDir.listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(40).forEach { it.delete() }
        }
    }

    companion object {
        private val EMPTY_ELEMENTS = Regex(""""elements"\s*:\s*\[\s*]""")

        /** A timeout or memory limit comes back as HTTP 200 with a runtime-error remark and no elements. */
        internal fun overpassGaveUp(text: String) = "\"remark\"" in text && "runtime error" in text && EMPTY_ELEMENTS.containsMatchIn(text)

        private const val CACHE_MS = 7L * 24 * 60 * 60 * 1000
        private val USER_AGENT = "Stryde/${BuildConfig.VERSION_NAME} (+https://github.com/xaenic/stryde)"
        private val ENDPOINTS = listOf(
            "https://overpass-api.de/api/interpreter",
            "https://overpass.kumi.systems/api/interpreter",
        )
    }
}
