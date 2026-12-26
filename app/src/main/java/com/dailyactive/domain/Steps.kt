package com.dailyactive.domain

/**
 * What we remember about the step counter for one day. Sensor.TYPE_STEP_COUNTER counts steps since
 * boot, so today's steps are `carried + last - base`:
 *  - [base] is the counter reading that today started from,
 *  - [last] is the most recent reading,
 *  - [carried] holds today's steps from before a reboot reset the counter to zero.
 */
data class StepDay(val epochDay: Long, val base: Long, val last: Long, val carried: Long = 0) {
    val steps: Int get() = (carried + last - base).coerceAtLeast(0).toInt()
}

/**
 * Folds a new counter reading [raw], taken on [today], into the stored day.
 *
 * A new day starts from the last reading of the previous day when the counter has only grown since,
 * so steps taken after the last reading still count. A background job reads the counter just after
 * midnight (platform/steps), which makes that last reading land close to the day boundary.
 * After a longer gap, or a reboot, today starts from the current reading.
 */
fun advanceSteps(previous: StepDay?, raw: Long, today: Long): StepDay {
    if (previous == null || previous.epochDay > today) return StepDay(today, raw, raw)
    if (previous.epochDay < today) {
        val continues = previous.epochDay == today - 1 && raw >= previous.last
        val base = if (continues) previous.last else raw
        return StepDay(today, base, raw)
    }
    if (raw < previous.last) {
        // Rebooted: the counter restarted at zero. Keep what was counted so far today.
        return StepDay(today, 0, raw, carried = previous.steps.toLong())
    }
    return previous.copy(last = raw)
}

/** Ring progress toward [goal] steps, 0..1. */
fun stepProgress(steps: Int, goal: Int): Float = if (goal <= 0) 0f else (steps.toFloat() / goal).coerceIn(0f, 1f)

const val DEFAULT_STEP_GOAL = 8_000
