package com.dailyactive.domain

import kotlinx.serialization.Serializable

@Serializable
data class IntervalPlan(
    val name: String,
    val warmup: Int,
    val work: Int,
    val rest: Int,
    val rounds: Int,
    val cooldown: Int,
    val restAfterLast: Boolean = true,
) {
    val valid get() = name.isNotBlank() && name.length <= 80 && rounds in 1..99 &&
        work in 1..3600 && listOf(warmup, rest, cooldown).all { it in 0..3600 }

    fun phases(): List<IntervalPhase> {
        require(valid)
        return buildList {
            if (warmup > 0) add(IntervalPhase(PhaseKind.WARMUP, warmup))
            for (round in 1..rounds) {
                add(IntervalPhase(PhaseKind.WORK, work, round))
                if (rest > 0 && (round < rounds || restAfterLast)) add(IntervalPhase(PhaseKind.REST, rest, round))
            }
            if (cooldown > 0) add(IntervalPhase(PhaseKind.COOLDOWN, cooldown))
        }
    }
}

val intervalPresets = listOf(
    IntervalPlan("Tabata", 0, 20, 10, 8, 0),
    IntervalPlan("4×4", 600, 240, 180, 4, 300, restAfterLast = false),
    IntervalPlan("30/30", 180, 30, 30, 10, 180),
    IntervalPlan("Run-walk", 300, 60, 90, 8, 300),
)

enum class PhaseKind { WARMUP, WORK, REST, COOLDOWN }

data class IntervalPhase(val kind: PhaseKind, val seconds: Int, val round: Int = 0) {
    val millis get() = seconds * 1000L
}

data class IntervalPosition(val index: Int, val remainingMs: Long, val workedMs: Long)

/** Uses monotonic timestamps. Skipping advances the schedule without logging skipped time. */
class IntervalTimer(plan: IntervalPlan, startedAt: Long) {
    val phases = plan.phases()
    private var index = 0
    private var phaseStart = startedAt
    private var completedMs = 0L
    private var pausedAt: Long? = null
    val paused get() = pausedAt != null

    fun advance(now: Long): IntervalPosition {
        val clock = pausedAt ?: now
        while (index < phases.size && clock - phaseStart >= phases[index].millis) {
            val duration = phases[index++].millis
            completedMs += duration
            phaseStart += duration
        }
        val phase = phases.getOrNull(index) ?: return IntervalPosition(index, 0, completedMs)
        val elapsed = (clock - phaseStart).coerceAtLeast(0L)
        return IntervalPosition(index, phase.millis - elapsed, completedMs + elapsed)
    }

    fun toggle(now: Long) {
        advance(now)
        val pause = pausedAt
        if (pause == null) {
            pausedAt = now
        } else {
            phaseStart += now - pause
            pausedAt = null
        }
    }

    fun skip(now: Long) {
        val current = advance(now)
        if (index >= phases.size) return
        completedMs = current.workedMs
        index++
        phaseStart = pausedAt ?: now
    }

    /** Clock-free position, so a restarted process can rebuild the timer on its own clock. */
    fun state(now: Long): IntervalTimerState {
        advance(now)
        val clock = pausedAt ?: now
        return IntervalTimerState(index, (clock - phaseStart).coerceAtLeast(0L), completedMs, paused)
    }

    companion object {
        fun restore(plan: IntervalPlan, state: IntervalTimerState, now: Long): IntervalTimer =
            IntervalTimer(plan, now - state.phaseElapsedMs.coerceAtLeast(0L)).apply {
                index = state.index.coerceIn(0, phases.size)
                completedMs = state.completedMs.coerceAtLeast(0L)
                if (state.paused) pausedAt = now
            }
    }
}

@Serializable
data class IntervalTimerState(val index: Int, val phaseElapsedMs: Long, val completedMs: Long, val paused: Boolean)
