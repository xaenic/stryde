package com.dailyactive.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.dailyactive.domain.Stopwatch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.timerStore by preferencesDataStore("timer")

/**
 * The live stopwatch, persisted as timestamps so it keeps running across app restarts and
 * process death. The UI derives elapsed time from the wall clock; nothing ticks in the background.
 */
class TimerRepository(private val context: Context) {
    private object K {
        val startedAt = longPreferencesKey("started_at")
        val pausedMs = longPreferencesKey("paused_ms")
        val pausedAt = longPreferencesKey("paused_at")
    }

    val stopwatch: Flow<Stopwatch> = context.timerStore.data.map {
        Stopwatch(startedAt = it[K.startedAt] ?: 0, pausedMs = it[K.pausedMs] ?: 0, pausedAt = it[K.pausedAt] ?: 0)
    }

    suspend fun update(transform: (Stopwatch) -> Stopwatch) {
        context.timerStore.edit { p ->
            val current = Stopwatch(p[K.startedAt] ?: 0, p[K.pausedMs] ?: 0, p[K.pausedAt] ?: 0)
            val next = transform(current)
            p[K.startedAt] = next.startedAt
            p[K.pausedMs] = next.pausedMs
            p[K.pausedAt] = next.pausedAt
        }
    }

    suspend fun start() = update { it.start(System.currentTimeMillis()) }
    suspend fun pause() = update { it.pause(System.currentTimeMillis()) }
    suspend fun resume() = update { it.resume(System.currentTimeMillis()) }
    suspend fun reset() = update { Stopwatch() }
}
