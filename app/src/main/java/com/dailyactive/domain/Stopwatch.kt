package com.dailyactive.domain

/**
 * A stopwatch kept as wall-clock timestamps, so it can be persisted and keeps counting while the
 * app is closed or the process is killed. All times are epoch millis.
 *
 * [startedAt] is 0 when idle. While paused, [pausedAt] is when the pause began; [pausedMs] is the
 * total of earlier, finished pauses.
 */
data class Stopwatch(
    val startedAt: Long = 0,
    val pausedMs: Long = 0,
    val pausedAt: Long = 0,
) {
    val running get() = startedAt > 0 && pausedAt == 0L
    val paused get() = startedAt > 0 && pausedAt > 0
    val active get() = startedAt > 0

    fun elapsedMs(now: Long): Long {
        if (!active) return 0
        val end = if (paused) pausedAt else now
        return (end - startedAt - pausedMs).coerceAtLeast(0)
    }

    fun start(now: Long) = Stopwatch(startedAt = now)
    fun pause(now: Long) = if (running) copy(pausedAt = now.coerceAtLeast(startedAt)) else this
    fun resume(now: Long) = if (paused) copy(pausedMs = pausedMs + (now - pausedAt).coerceAtLeast(0), pausedAt = 0) else this

    /** Whole seconds of activity, rounded to the nearest minute when logged (at least one minute). */
    fun loggedSeconds(now: Long): Int {
        val minutes = ((elapsedMs(now) + 30_000) / 60_000).coerceAtLeast(1)
        return (minutes * 60).toInt()
    }
}

/** 0:42, 12:05, 1:02:09. */
fun formatClock(ms: Long): String {
    val total = ms / 1000
    val h = total / 3600
    val m = (total / 60) % 60
    val s = total % 60
    return if (h > 0) "$h:${"%02d".format(m)}:${"%02d".format(s)}" else "$m:${"%02d".format(s)}"
}
