package com.dailyactive.coach

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.dailyactive.domain.IntervalPlan
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import androidx.datastore.preferences.core.emptyPreferences
import java.io.IOException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID

private val Context.coachingStore by preferencesDataStore("coaching")

@Serializable
enum class CoachStat(val label: String) {
    DISTANCE("Distance"), TIME("Time"), CURRENT("Current pace"), AVERAGE("Average pace"), COMPARISON("Split comparison")
}

@Serializable
enum class CoachLanguage(val label: String, val tag: String) {
    ENGLISH("English", "en"), SPANISH("Español", "es")
}

@Serializable
data class CoachPreferences(
    val voice: Boolean = false,
    val byDistance: Boolean = true,
    val minutes: Int = 5,
    val stats: Set<CoachStat> = CoachStat.entries.toSet(),
    val language: CoachLanguage = CoachLanguage.ENGLISH,
    val duck: Boolean = true,
    val countdown: Boolean = false,
)

@Serializable
data class SavedInterval(val id: String, val plan: IntervalPlan)

class CoachStore(context: Context) {
    private val store = context.applicationContext.coachingStore
    private val prefsKey = stringPreferencesKey("coach")
    private val plansKey = stringPreferencesKey("interval_workouts")
    private val json = Json { ignoreUnknownKeys = true }
    private fun readPrefs(raw: String?) =
        raw?.let { runCatching { json.decodeFromString<CoachPreferences>(it) }.getOrNull() } ?: CoachPreferences()
    private fun readPlans(raw: String?) =
        raw?.let { runCatching { json.decodeFromString<List<SavedInterval>>(it) }.getOrNull() }.orEmpty()
            .filter { it.plan.valid }

    private val data = store.data.catch { error ->
        if (error is IOException) emit(emptyPreferences()) else throw error
    }
    val preferences = data.map { readPrefs(it[prefsKey]) }
    val workouts = data.map { readPlans(it[plansKey]) }

    suspend fun update(transform: (CoachPreferences) -> CoachPreferences) {
        store.edit { it[prefsKey] = json.encodeToString(transform(readPrefs(it[prefsKey]))) }
    }

    suspend fun save(plan: IntervalPlan, existing: String?): String {
        require(plan.valid)
        val id = existing ?: UUID.randomUUID().toString()
        store.edit { prefs ->
            val plans = readPlans(prefs[plansKey])
            val entry = SavedInterval(id, plan)
            val index = plans.indexOfFirst { it.id == entry.id }
            prefs[plansKey] = json.encodeToString(
                if (index < 0) plans + entry else plans.toMutableList().apply { this[index] = entry },
            )
        }
        return id
    }

    suspend fun delete(id: String) {
        store.edit { it[plansKey] = json.encodeToString(readPlans(it[plansKey]).filterNot { plan -> plan.id == id }) }
    }
}
