package com.dailyactive.wear.workout

import com.dailyactive.wear.data.HrStats
import com.dailyactive.wear.data.WearWorkout
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

/** The workout in progress, persisted on every change so a killed process picks it up again. */
@Serializable
data class ActiveWorkout(
    val id: String,
    val typeId: String,
    val typeName: String,
    val tracksDistance: Boolean,
    val clock: WorkoutClock,
    /** True when Health Services is recording it (heart rate, distance), false for timer only. */
    val usesHealthServices: Boolean = false,
    val distanceM: Double = 0.0,
    val calories: Double = 0.0,
    val hrCount: Int = 0,
    val hrSum: Long = 0,
    val hrMax: Int = 0,
) {
    val hr: HrStats get() = HrStats(hrCount, hrSum, hrMax)

    fun withHr(stats: HrStats) = copy(hrCount = stats.count, hrSum = stats.sum, hrMax = stats.max)

    /** The record sent to the phone, or null when it's too short to be worth a session (under a minute). */
    fun finish(now: Long): WearWorkout? {
        val activeSec = (clock.activeMs(now) / 1000).toInt()
        if (activeSec < MIN_SECONDS) return null
        return WearWorkout(
            id = id,
            typeId = typeId,
            startAt = clock.startedAt,
            endAt = clock.pausedAt ?: now,
            durationSec = activeSec,
            distanceM = distanceM.takeIf { tracksDistance && it >= 10.0 },
            avgHr = hr.average,
            maxHr = hr.maximum,
            calories = calories.roundToInt().takeIf { it > 0 },
        )
    }

    companion object {
        const val MIN_SECONDS = 60
    }
}

enum class GpsState { Off, Searching, Ready, Lost }

/** [ActiveWorkout] plus the live readings that aren't worth persisting. */
data class LiveWorkout(
    val workout: ActiveWorkout,
    val heartRate: Int? = null,
    val gps: GpsState = GpsState.Off,
)
