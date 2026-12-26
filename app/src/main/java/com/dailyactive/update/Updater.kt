package com.dailyactive.update

import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.dailyactive.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** latest.json, published as an asset of every GitHub release by tools/release.sh. */
@Serializable
data class Release(
    val versionCode: Int,
    val versionName: String,
    val apk: String,
    val sha256: String,
    val size: Long? = null,
    val notes: String? = null,
)

object Releases {
    const val REPO = "xaenic/stryde"
    const val PAGE = "https://github.com/$REPO/releases"

    /** GitHub redirects /releases/latest/download/<asset> to the newest release's asset. */
    const val LATEST_JSON = "https://github.com/$REPO/releases/latest/download/latest.json"
    const val LATEST_APK = "https://github.com/$REPO/releases/latest/download/Stryde.apk"

    private val json = Json { ignoreUnknownKeys = true }
    fun parse(text: String): Release = json.decodeFromString(text)

    /** True when [release] is newer than the running app. */
    fun isNewer(release: Release, installedCode: Int = BuildConfig.VERSION_CODE) = release.versionCode > installedCode
}

/**
 * In-app updates: reads latest.json, downloads the APK, checks its SHA-256 and hands it to
 * Android's installer. Android always asks the user to confirm, and the signature must match, so
 * only APKs signed with the Stryde release key can replace the app.
 */
object Updater {
    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object UpToDate : State
        data class Available(val release: Release) : State
        data class Downloading(val release: Release, val progress: Float) : State
        data class Ready(val release: Release, val file: File) : State
        data class Failed(val message: String, val release: Release? = null) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state

    /** "Later" hides the prompt until the next launch. */
    val dismissed = MutableStateFlow(false)

    private const val PREFS = "updates"
    private const val LAST = "checked_at"
    private const val INTERVAL = 6 * 3600_000L

    /** Checks at most every 6 hours unless [force] (Settings → Check for updates). */
    suspend fun check(context: Context, force: Boolean = false) = withContext(Dispatchers.IO) {
        val busy = _state.value
        if (busy is State.Downloading || busy is State.Ready || busy is State.Checking) return@withContext
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!force && System.currentTimeMillis() - prefs.getLong(LAST, 0) < INTERVAL) return@withContext
        _state.value = State.Checking
        _state.value = try {
            val release = Releases.parse(get(Releases.LATEST_JSON).decodeToString())
            prefs.edit().putLong(LAST, System.currentTimeMillis()).apply()
            if (Releases.isNewer(release)) State.Available(release) else State.UpToDate
        } catch (e: Exception) {
            if (force) State.Failed(appString(R.string.upd_check_failed, e.message ?: appString(R.string.upd_no_connection))) else State.Idle
        }
    }

    suspend fun download(context: Context, release: Release) = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, "Stryde-${release.versionName}.apk")
        _state.value = State.Downloading(release, 0f)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val connection = open(release.apk)
            try {
                val total = connection.contentLengthLong.takeIf { it > 0 } ?: release.size ?: -1L
                var done = 0L
                var shown = 0f
                connection.inputStream.use { input ->
                    file.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            done += read
                            val progress = if (total > 0) done.toFloat() / total else 0f
                            if (progress - shown >= 0.01f) {
                                shown = progress
                                _state.value = State.Downloading(release, progress)
                            }
                        }
                    }
                }
            } finally {
                connection.disconnect()
            }
            val sum = digest.digest().joinToString("") { "%02x".format(it) }
            if (!sum.equals(release.sha256, ignoreCase = true)) {
                file.delete()
                throw IllegalStateException(appString(R.string.upd_damaged))
            }
            _state.value = State.Ready(release, file)
        } catch (e: Exception) {
            file.delete()
            _state.value = State.Failed(appString(R.string.upd_failed, e.message), release)
        }
    }

    /** True while Android still needs "Install unknown apps" allowed for Stryde. */
    fun needsPermission(context: Context): Boolean = !context.packageManager.canRequestPackageInstalls()

    fun openPermissionSettings(context: Context) {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    /** Opens Android's installer for the downloaded APK. */
    fun install(context: Context, file: File) {
        if (needsPermission(context)) {
            openPermissionSettings(context)
            return
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.share", file)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    private fun open(url: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "Stryde/${BuildConfig.VERSION_NAME}")
        if (c.responseCode !in 200..299) {
            val code = c.responseCode
            c.disconnect()
            throw IllegalStateException("HTTP $code")
        }
        return c
    }

    private fun get(url: String): ByteArray = open(url).let { c -> try { c.inputStream.use { it.readBytes() } } finally { c.disconnect() } }
}
