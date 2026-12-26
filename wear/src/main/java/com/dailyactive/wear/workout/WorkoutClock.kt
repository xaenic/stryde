package com.dailyactive.wear.workout

import kotlinx.serialization.Serializable

/**
 * Active time of a workout, in wall-clock millis so it survives the process being killed: the
 * running workout is persisted and restored from this.
 */
@Serializable
data class WorkoutClock(
    val startedAt: Long,
    val pausedAt: Long? = null,
    val pausedTotalMs: Long = 0,
) {
    val paused: Boolean get() = pausedAt != null

    fun pause(now: Long): WorkoutClock = if (paused) this else copy(pausedAt = now)

    fun resume(now: Long): WorkoutClock =
        if (pausedAt == null) this else copy(pausedAt = null, pausedTotalMs = pausedTotalMs + (now - pausedAt).coerceAtLeast(0))

    fun activeMs(now: Long): Long {
        val end = pausedAt ?: now
        return (end - startedAt - pausedTotalMs).coerceAtLeast(0)
    }
}

/** Which Health Services exercise a Stryde type maps to. Custom types fall back to [Other]. */
enum class ExerciseKind { Hiking, Running, Walking, Biking, Strength, Swimming, Other }

fun exerciseKind(typeId: String): ExerciseKind = when (typeId) {
    "hiking" -> ExerciseKind.Hiking
    "jogging", "running" -> ExerciseKind.Running
    "walking" -> ExerciseKind.Walking
    "cycling" -> ExerciseKind.Biking
    "gym" -> ExerciseKind.Strength
    "swimming" -> ExerciseKind.Swimming
    else -> ExerciseKind.Other
}
