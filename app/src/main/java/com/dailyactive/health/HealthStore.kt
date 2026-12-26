package com.dailyactive.health

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * Health Connect sync state, in its own small DataStore so it never touches AppSettings.
 * Every key has a safe default: someone updating from 1.0.0 starts disconnected.
 */
data class HealthPrefs(
    /** The user connected Stryde and hasn't disconnected since. */
    val connected: Boolean = false,
    val changesToken: String? = null,
    val lastSyncAt: Long = 0,
    /** Workouts added or refreshed by the last sync. */
    val lastImported: Int = 0,
    val lastError: String? = null,
    val exportEnabled: Boolean = true,
    val exportDistance: Boolean = true,
    val exportCalories: Boolean = true,
    /** Use Health Connect's step total on Today instead of the phone's sensor. */
    val stepsEnabled: Boolean = true,
    /** Packages whose new workouts are not imported. */
    val disabledSources: Set<String> = emptySet(),
)

private val Context.healthStore by preferencesDataStore("health_connect")

class HealthStore(private val context: Context) {
    private object K {
        val connected = booleanPreferencesKey("connected")
        val token = stringPreferencesKey("changes_token")
        val lastSync = longPreferencesKey("last_sync_at")
        val lastImported = intPreferencesKey("last_imported")
        val lastError = stringPreferencesKey("last_error")
        val export = booleanPreferencesKey("export_enabled")
        val exportDistance = booleanPreferencesKey("export_distance")
        val exportCalories = booleanPreferencesKey("export_calories")
        val steps = booleanPreferencesKey("steps_enabled")
        val disabled = stringSetPreferencesKey("disabled_sources")
    }

    val prefs: Flow<HealthPrefs> = context.healthStore.data.map { it.toPrefs() }

    suspend fun current(): HealthPrefs = prefs.first()

    private fun Preferences.toPrefs() = HealthPrefs().let { d ->
        HealthPrefs(
            connected = this[K.connected] ?: d.connected,
            changesToken = this[K.token],
            lastSyncAt = this[K.lastSync] ?: d.lastSyncAt,
            lastImported = this[K.lastImported] ?: d.lastImported,
            lastError = this[K.lastError],
            exportEnabled = this[K.export] ?: d.exportEnabled,
            exportDistance = this[K.exportDistance] ?: d.exportDistance,
            exportCalories = this[K.exportCalories] ?: d.exportCalories,
            stepsEnabled = this[K.steps] ?: d.stepsEnabled,
            disabledSources = this[K.disabled] ?: d.disabledSources,
        )
    }

    suspend fun update(transform: (HealthPrefs) -> HealthPrefs) {
        context.healthStore.edit { p ->
            val s = transform(p.toPrefs())
            p[K.connected] = s.connected
            if (s.changesToken != null) p[K.token] = s.changesToken else p.remove(K.token)
            p[K.lastSync] = s.lastSyncAt
            p[K.lastImported] = s.lastImported
            if (s.lastError != null) p[K.lastError] = s.lastError else p.remove(K.lastError)
            p[K.export] = s.exportEnabled
            p[K.exportDistance] = s.exportDistance
            p[K.exportCalories] = s.exportCalories
            p[K.steps] = s.stepsEnabled
            p[K.disabled] = s.disabledSources
        }
    }
}
