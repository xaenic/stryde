package com.dailyactive.domain

/** The longest duration the log form takes, in minutes (12 h 55 min, as the old sliders allowed). */
const val MAX_LOG_MINUTES = 12 * 60 + 55

/**
 * One tap of the duration stepper: 5 minutes at a time up to an hour, 15 beyond it, landing on a
 * round number first if the current one isn't (a GPS session's 37 min goes to 40 or 35).
 */
fun stepDuration(minutes: Int, up: Boolean): Int {
    val step = if (up) (if (minutes >= 60) 15 else 5) else (if (minutes > 60) 15 else 5)
    val next = if (up) (minutes / step + 1) * step else ((minutes + step - 1) / step - 1) * step
    return next.coerceIn(5, MAX_LOG_MINUTES)
}
