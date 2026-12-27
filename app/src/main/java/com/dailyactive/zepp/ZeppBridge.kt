package com.dailyactive.zepp

import android.content.Context
import android.util.Log
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.dailyactive.AppGraph
import com.dailyactive.domain.PairingCode
import com.dailyactive.domain.WatchWorkout
import com.dailyactive.domain.ZeppBridgeProtocol
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.time.Instant
import java.time.ZoneId

/** Settings → Watches state. Its own DataStore file, so it never touches the main settings. */
data class ZeppPrefs(
    /** Off by default: no port is opened for people who don't use a Zepp watch. */
    val enabled: Boolean = false,
    val code: String = "",
    val lastSyncAt: Long = 0,
    val lastImported: Int = 0,
    /** Off by default: runs the bridge in a quiet foreground service so the watch syncs while Stryde is closed. */
    val keepRunning: Boolean = false,
) {
    val runsInBackground get() = enabled && keepRunning
}

enum class BridgeStatus { Off, Listening, PortBusy }

private val Context.zeppStore by preferencesDataStore("zepp_bridge")

/**
 * Owns the [LocalBridge]: starts it while the user has the bridge switched on, and answers its
 * requests from the repositories. It runs while Stryde's process is alive (open, or recently in the
 * background); Android may stop it after that, and the watch then keeps its queue until next time.
 */
class ZeppBridge(private val context: Context, private val graph: AppGraph) {
    private object Keys {
        val enabled = booleanPreferencesKey("enabled")
        val code = stringPreferencesKey("pairing_code")
        val lastSyncAt = longPreferencesKey("last_sync_at")
        val lastImported = intPreferencesKey("last_imported")
        val keepRunning = booleanPreferencesKey("keep_running")
    }

    val prefs: Flow<ZeppPrefs> = context.zeppStore.data.map { p ->
        ZeppPrefs(
            enabled = p[Keys.enabled] ?: false,
            code = p[Keys.code].orEmpty(),
            lastSyncAt = p[Keys.lastSyncAt] ?: 0L,
            lastImported = p[Keys.lastImported] ?: 0,
            keepRunning = p[Keys.keepRunning] ?: false,
        )
    }

    private val _status = MutableStateFlow(BridgeStatus.Off)
    val status: StateFlow<BridgeStatus> = _status.asStateFlow()

    @Volatile private var currentCode: String? = null
    private var server: LocalBridge? = null

    private val handler = object : LocalBridge.Handler {
        override fun summary(): String = runBlocking {
            val summary = ZeppBridgeProtocol.summary(
                sessions = graph.sessions.all.first().map { it.session },
                types = graph.types.all.first(),
                settings = graph.settings.settings.first(),
                now = Instant.now(),
                zone = ZoneId.systemDefault(),
            )
            context.zeppStore.edit { it[Keys.lastSyncAt] = System.currentTimeMillis() }
            ZeppBridgeProtocol.encode(summary)
        }

        override fun importWorkouts(workouts: List<WatchWorkout>): List<String> = runBlocking { import(workouts) }
    }

    /** Called once from DailyActiveApp.onCreate. */
    fun install() {
        graph.scope.launch {
            prefs.map { it.enabled to it.code }.distinctUntilChanged().collect { (enabled, code) ->
                if (enabled && code.isEmpty()) {
                    newCode() // the collector runs again with the code
                    return@collect
                }
                currentCode = code
                if (enabled) startServer() else stopServer()
            }
        }
    }

    suspend fun setEnabled(on: Boolean) {
        context.zeppStore.edit { it[Keys.enabled] = on }
    }

    suspend fun setKeepRunning(on: Boolean) {
        context.zeppStore.edit { it[Keys.keepRunning] = on }
    }

    /** A fresh code: the watch's old one stops working at once. */
    suspend fun newCode() {
        val code = PairingCode.generate()
        context.zeppStore.edit { it[Keys.code] = code }
    }

    @Synchronized
    private fun startServer() {
        if (server?.running == true) {
            _status.value = BridgeStatus.Listening
            return
        }
        val bridge = LocalBridge(code = { currentCode }, handler = handler)
        _status.value = try {
            bridge.start()
            server = bridge
            BridgeStatus.Listening
        } catch (e: Exception) {
            Log.w("Stryde", "Zepp bridge couldn't open port ${LocalBridge.DEFAULT_PORT}", e)
            BridgeStatus.PortBusy
        }
    }

    @Synchronized
    private fun stopServer() {
        server?.stop()
        server = null
        _status.value = BridgeStatus.Off
    }

    /** Saves new workouts as Sessions (source "zepp") and acknowledges every one it now holds. */
    internal suspend fun import(workouts: List<WatchWorkout>): List<String> {
        if (workouts.isEmpty()) return emptyList()
        val zone = ZoneId.systemDefault()
        val types = graph.types.all.first()
        val known = types.map { it.id }.toSet()
        val fallback = when {
            "walking" in known -> "walking"
            else -> types.firstOrNull { it.countsAsActive }?.id ?: "walking"
        }
        val accepted = mutableListOf<String>()
        var imported = 0
        for (w in workouts) {
            val session = ZeppBridgeProtocol.toSession(w, known, fallback)
            val range = ZeppBridgeProtocol.dayRange(w, zone)
            val existing = graph.sessions.range(range.first, range.last).first().map { it.session }
            if (!ZeppBridgeProtocol.isDuplicate(session, existing)) {
                graph.sessions.save(session, emptyList())
                imported++
            }
            accepted += w.id
        }
        context.zeppStore.edit {
            it[Keys.lastSyncAt] = System.currentTimeMillis()
            if (imported > 0) it[Keys.lastImported] = imported
        }
        return accepted
    }
}
