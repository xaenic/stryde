package com.dailyactive.platform.background

import android.content.Context
import com.dailyactive.domain.IntervalCheckpoint
import com.dailyactive.domain.LiveTrackCheckpoint
import kotlinx.serialization.json.Json

/**
 * The live recording and interval timer checkpoints. SharedPreferences rather than DataStore
 * because a restarted service must read them synchronously in onStartCommand, before Android's
 * five-second foreground deadline. Absent keys mean nothing is in progress, so existing users
 * start clean.
 */
object LiveSessionStore {
    private const val FILE = "live_session"
    private const val TRACK = "track"
    private const val INTERVAL = "interval"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun saveTrack(context: Context, checkpoint: LiveTrackCheckpoint, now: Boolean = false) =
        write(context, TRACK, json.encodeToString(checkpoint), now)

    fun loadTrack(context: Context): LiveTrackCheckpoint? = read(context, TRACK) { json.decodeFromString<LiveTrackCheckpoint>(it) }

    fun clearTrack(context: Context) = clear(context, TRACK)

    fun saveInterval(context: Context, checkpoint: IntervalCheckpoint, now: Boolean = false) =
        write(context, INTERVAL, json.encodeToString(checkpoint), now)

    fun loadInterval(context: Context): IntervalCheckpoint? =
        read(context, INTERVAL) { json.decodeFromString<IntervalCheckpoint>(it) }?.takeIf { it.plan.valid }

    fun clearInterval(context: Context) = clear(context, INTERVAL)

    private fun write(context: Context, key: String, value: String, now: Boolean) {
        val edit = prefs(context).edit().putString(key, value)
        // commit() when the process may be about to die (task removed); apply() for routine saves.
        if (now) edit.commit() else edit.apply()
    }

    private fun <T> read(context: Context, key: String, decode: (String) -> T): T? {
        val text = prefs(context).getString(key, null) ?: return null
        // A checkpoint from an incompatible build is dropped rather than crashing the service.
        return runCatching { decode(text) }.getOrNull() ?: run { clear(context, key); null }
    }

    private fun clear(context: Context, key: String) {
        prefs(context).edit().remove(key).commit()
    }
}
