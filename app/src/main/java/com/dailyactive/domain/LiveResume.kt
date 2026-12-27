package com.dailyactive.domain

import kotlinx.serialization.Serializable

/**
 * What a live GPS recording needs to carry on after Android kills Stryde's process. The points
 * themselves are already staged in Room; this holds the clock, the totals and the user's choices.
 * Times are wall-clock milliseconds, because the monotonic clock restarts with the phone.
 */
@Serializable
data class LiveTrackCheckpoint(
    val typeId: String,
    val name: String,
    val startedAt: Long,
    val savedAt: Long,
    val miles: Boolean = false,
    val autoPause: Boolean = true,
    val trailId: Long? = null,
    val targetPaceSeconds: Int = 0,
    val paused: Boolean = false,
    val autoPaused: Boolean = false,
    val elapsedMs: Long = 0,
    val movingSeconds: Double = 0.0,
    val meters: Double = 0.0,
    val elevationGain: Double? = null,
)

fun TrackStats.checkpoint(base: LiveTrackCheckpoint, paused: Boolean, nowWall: Long) = base.copy(
    savedAt = nowWall, paused = paused, autoPaused = autoPaused, elapsedMs = elapsedMs,
    movingSeconds = movingSeconds, meters = meters, elevationGain = elevationGain,
)

/** Checkpoint for the interval timer: its plan and a clock-free position in it. */
@Serializable
data class IntervalCheckpoint(
    val plan: IntervalPlan,
    val typeId: String,
    val startedAt: Long,
    val savedAt: Long,
    val timer: IntervalTimerState,
    val language: String = "APP",
    val duck: Boolean = true,
    val haptics: Boolean = true,
) {
    val workedMs get() = timer.completedMs + timer.phaseElapsedMs
}

object LiveResume {
    /**
     * Time the process was gone is counted only up to this: a short kill is still the same effort,
     * but after a longer gap Stryde can't know if you kept going, so it resumes paused and lets you say.
     */
    const val MAX_CREDIT_MS = 10 * 60_000L

    /** Older than this, the recording is saved as it stood instead of resumed. */
    const val STALE_MS = 6 * 3600_000L

    /** Shorter than this with no distance, there is nothing worth saving. */
    const val MIN_KEEP_MS = 60_000L
    const val MIN_KEEP_METERS = 100.0
}

sealed interface TrackResumePlan {
    /** Carry on recording with these totals. [heldPaused] is true when the gap was too long to credit. */
    data class Continue(val elapsedMs: Long, val paused: Boolean, val creditedMs: Long, val heldPaused: Boolean) : TrackResumePlan
    /** Too old to resume: save what was recorded. */
    data class Finish(val elapsedMs: Long) : TrackResumePlan
    /** Nothing worth keeping. */
    data object Discard : TrackResumePlan
}

fun planTrackResume(saved: LiveTrackCheckpoint, nowWall: Long): TrackResumePlan {
    // A clock set backwards gives a negative gap: treat it as no time passed.
    val gap = (nowWall - saved.savedAt).coerceAtLeast(0L)
    val worthKeeping = saved.elapsedMs >= LiveResume.MIN_KEEP_MS || saved.meters >= LiveResume.MIN_KEEP_METERS
    if (gap > LiveResume.STALE_MS) {
        return if (worthKeeping) TrackResumePlan.Finish(saved.elapsedMs) else TrackResumePlan.Discard
    }
    val running = !saved.paused && !saved.autoPaused
    if (!running) return TrackResumePlan.Continue(saved.elapsedMs, saved.paused, 0, heldPaused = false)
    return if (gap <= LiveResume.MAX_CREDIT_MS) {
        TrackResumePlan.Continue(saved.elapsedMs + gap, paused = false, creditedMs = gap, heldPaused = false)
    } else {
        TrackResumePlan.Continue(saved.elapsedMs, paused = true, creditedMs = 0, heldPaused = true)
    }
}

sealed interface IntervalResumePlan {
    data class Continue(val timer: IntervalTimerState, val heldPaused: Boolean) : IntervalResumePlan
    data class Finish(val workedMs: Long) : IntervalResumePlan
    data object Discard : IntervalResumePlan
}

fun planIntervalResume(saved: IntervalCheckpoint, nowWall: Long): IntervalResumePlan {
    val gap = (nowWall - saved.savedAt).coerceAtLeast(0L)
    if (gap > LiveResume.STALE_MS) {
        return if (saved.workedMs >= LiveResume.MIN_KEEP_MS) IntervalResumePlan.Finish(saved.workedMs) else IntervalResumePlan.Discard
    }
    val timer = saved.timer
    if (timer.paused) return IntervalResumePlan.Continue(timer, heldPaused = false)
    return if (gap <= LiveResume.MAX_CREDIT_MS) {
        // IntervalTimer.advance rolls any overflow into the following phases.
        IntervalResumePlan.Continue(timer.copy(phaseElapsedMs = timer.phaseElapsedMs + gap), heldPaused = false)
    } else {
        IntervalResumePlan.Continue(timer.copy(paused = true), heldPaused = true)
    }
}
