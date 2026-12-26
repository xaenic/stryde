package com.dailyactive.wear.data

import android.content.Context
import androidx.core.content.edit
import com.dailyactive.wear.workout.ActiveWorkout
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Everything the watch keeps: the phone's last summary, workouts not yet confirmed by the phone and
 * the workout in progress. SharedPreferences because the tile and complication services read it
 * synchronously, often in a cold process.
 */
class WearStore(context: Context) {
    private val prefs = context.getSharedPreferences("stryde_wear", Context.MODE_PRIVATE)

    private val _summary = MutableStateFlow(WearCodec.summary(prefs.getString(KEY_SUMMARY, null)))
    val summary: StateFlow<WatchSummary?> = _summary.asStateFlow()

    private val _pending = MutableStateFlow(WearCodec.workoutList(prefs.getString(KEY_PENDING, null)))
    val pending: StateFlow<List<WearWorkout>> = _pending.asStateFlow()

    fun saveSummary(json: String) {
        val parsed = WearCodec.summary(json) ?: return
        // An older item can arrive after a newer one when the phone reconnects: keep the newest.
        if ((_summary.value?.generatedAt ?: 0) > parsed.generatedAt) return
        prefs.edit { putString(KEY_SUMMARY, json) }
        _summary.value = parsed
    }

    @Synchronized
    fun addPending(workout: WearWorkout) {
        val list = prunePending(_pending.value.filter { it.id != workout.id } + workout, System.currentTimeMillis())
        prefs.edit { putString(KEY_PENDING, WearCodec.encodeList(list)) }
        _pending.value = list
    }

    /** The phone saved it and deleted the DataItem. */
    @Synchronized
    fun removePending(id: String) {
        val list = _pending.value.filter { it.id != id }
        if (list.size == _pending.value.size) return
        prefs.edit { putString(KEY_PENDING, WearCodec.encodeList(list)) }
        _pending.value = list
    }

    fun home(now: java.time.Instant = java.time.Instant.now(), zone: java.time.ZoneId = java.time.ZoneId.systemDefault()) =
        watchHome(summary.value, pending.value, now, zone)

    var active: ActiveWorkout?
        get() = prefs.getString(KEY_ACTIVE, null)?.let { runCatching { WearCodec.json.decodeFromString(ActiveWorkout.serializer(), it) }.getOrNull() }
        set(value) = prefs.edit {
            if (value == null) remove(KEY_ACTIVE) else putString(KEY_ACTIVE, WearCodec.json.encodeToString(ActiveWorkout.serializer(), value))
        }

    private companion object {
        const val KEY_SUMMARY = "summary_json"
        const val KEY_PENDING = "pending_workouts"
        const val KEY_ACTIVE = "active_workout"
    }
}
