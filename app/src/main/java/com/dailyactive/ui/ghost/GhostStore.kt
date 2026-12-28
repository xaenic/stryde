package com.dailyactive.ui.ghost

import android.content.Context
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.dailyactive.domain.GhostResult
import com.dailyactive.domain.decodeGhostResults
import com.dailyactive.domain.encodeGhostResults
import com.dailyactive.domain.withGhostResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.ghostStore by preferencesDataStore("ghost")

/** The race in progress, kept so it survives Android restarting Stryde mid-recording. */
internal data class StoredRace(val opponentId: Long, val typeId: String, val lockOffsetSec: Double?)

/**
 * Its own DataStore file. Every key is optional: absent means no race in progress and no results,
 * which is what existing installs start with.
 */
internal class GhostStore(context: Context) {
    private val store = context.applicationContext.ghostStore
    private val opponentKey = longPreferencesKey("race_opponent")
    private val typeKey = stringPreferencesKey("race_type")
    private val offsetKey = doublePreferencesKey("race_lock_offset")
    private val resultsKey = stringPreferencesKey("results")

    private val data = store.data.catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }

    val results: Flow<List<GhostResult>> = data.map { decodeGhostResults(it[resultsKey]) }

    suspend fun race(): StoredRace? = data.first().let { prefs ->
        val id = prefs[opponentKey] ?: return null
        StoredRace(id, prefs[typeKey].orEmpty(), prefs[offsetKey])
    }

    suspend fun startRace(opponentId: Long, typeId: String) = runCatching {
        store.edit {
            it[opponentKey] = opponentId
            it[typeKey] = typeId
            it.remove(offsetKey)
        }
    }

    suspend fun locked(offsetSec: Double) = runCatching { store.edit { it[offsetKey] = offsetSec } }

    suspend fun endRace() = runCatching {
        store.edit {
            it.remove(opponentKey)
            it.remove(typeKey)
            it.remove(offsetKey)
        }
    }

    suspend fun addResult(result: GhostResult) = runCatching {
        store.edit { it[resultsKey] = encodeGhostResults(withGhostResult(decodeGhostResults(it[resultsKey]), result)) }
    }
}
