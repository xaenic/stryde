package com.dailyactive.domain

import kotlin.math.floor

/**
 * The clock behind the route replay (a Relive-style flyby). Replay time is moving time: a leg
 * that doesn't connect (a pause, a lost signal) takes no time, and a single leg is capped at
 * [maxLegSeconds] so a long stop that slipped through doesn't freeze the marker. Legs with no
 * recorded duration fall back to the gap between their wall-clock [times].
 */
class ReplayTimeline(
    val samples: List<TrackSample>,
    times: List<Long>? = null,
    maxLegSeconds: Double = 30.0,
) {
    /** Replay seconds at each sample. */
    val seconds = DoubleArray(samples.size)

    /** Metres travelled at each sample. */
    val meters = DoubleArray(samples.size)

    init {
        for (index in 1 until samples.size) {
            val sample = samples[index]
            val legMeters = sample.segmentMeters.takeIf { it.isFinite() && it > 0 } ?: 0.0
            val legSeconds = when {
                legMeters <= 0 -> 0.0
                sample.segmentSeconds.isFinite() && sample.segmentSeconds > 0 -> sample.segmentSeconds
                times != null && times.size == samples.size -> (times[index] - times[index - 1]) / 1000.0
                else -> 0.0
            }.coerceIn(0.0, maxLegSeconds)
            seconds[index] = seconds[index - 1] + legSeconds
            meters[index] = meters[index - 1] + legMeters
        }
    }

    val totalSeconds get() = seconds.lastOrNull() ?: 0.0
    val totalMeters get() = meters.lastOrNull() ?: 0.0
    val isEmpty get() = samples.size < 2 || totalSeconds <= 0

    /** The last sample at or before [time] replay seconds. */
    fun indexAt(time: Double): Int {
        if (samples.isEmpty()) return -1
        if (time <= 0) return 0
        if (time >= totalSeconds) return samples.lastIndex
        var low = 0
        var high = samples.lastIndex
        while (low < high) {
            val mid = (low + high + 1) / 2
            if (seconds[mid] <= time) low = mid else high = mid - 1
        }
        // A run of zero-time samples (the start of a leg after a pause) resolves to its last one.
        while (low < samples.lastIndex && seconds[low + 1] <= time) low++
        return low
    }

    /** Where the marker is at [time] replay seconds, interpolated along the leg it's on. */
    fun frameAt(time: Double): ReplayFrame? {
        if (samples.isEmpty()) return null
        val clamped = time.coerceIn(0.0, totalSeconds)
        val index = indexAt(clamped)
        val here = samples[index]
        val next = samples.getOrNull(index + 1)
        val span = if (next != null) seconds[index + 1] - seconds[index] else 0.0
        if (next == null || span <= 0 || !next.connects) {
            return ReplayFrame(index, 0.0, here.coordinate, clamped, meters[index], here.altitude)
        }
        val t = ((clamped - seconds[index]) / span).coerceIn(0.0, 1.0)
        val coordinate = RouteCoordinate(
            here.lat + (next.lat - here.lat) * t,
            wrapLongitude(here.lon + wrapLongitude(next.lon - here.lon) * t),
        )
        val altitude = if (here.altitude != null && next.altitude != null) {
            here.altitude + (next.altitude - here.altitude) * t
        } else here.altitude ?: next.altitude
        return ReplayFrame(index, t, coordinate, clamped, meters[index] + (meters[index + 1] - meters[index]) * t, altitude)
    }

    /** Metres at [time], interpolated. */
    fun metersAt(time: Double): Double = frameAt(time)?.meters ?: 0.0

    /** Speed (m/s) over the last [window] replay seconds, so it reads like a live pace. */
    fun speedAt(time: Double, window: Double = 20.0): Double {
        val end = time.coerceIn(0.0, totalSeconds)
        val start = (end - window).coerceAtLeast(0.0)
        if (end - start <= 0) return 0.0
        return (metersAt(end) - metersAt(start)) / (end - start)
    }
}

data class ReplayFrame(
    val index: Int,
    /** 0..1 along the leg from [index] to the next sample. */
    val fraction: Double,
    val coordinate: RouteCoordinate,
    val seconds: Double,
    val meters: Double,
    val altitude: Double?,
)

/** How long a whole replay takes at 1x: 10 s for a short walk, 2 s more per km, at most 30 s. */
fun replayDurationMs(totalMeters: Double): Long {
    val km = totalMeters.takeIf { it.isFinite() && it > 0 } ?: 0.0
    return (10_000 + km / 1000 * 2_000).toLong().coerceIn(10_000L, 30_000L)
}

enum class ReplaySpeed(val factor: Int) {
    X1(1), X2(2), X4(4);

    fun next(): ReplaySpeed = entries[(ordinal + 1) % entries.size]
}

/** Moves the replay's 0..1 progress on by one frame of [frameMs] at [speed]. */
fun advanceReplay(progress: Double, frameMs: Long, durationMs: Long, speed: ReplaySpeed): Double {
    if (durationMs <= 0) return 1.0
    val step = frameMs.coerceIn(0L, 250L).toDouble() * speed.factor / durationMs
    return (progress + step).coerceIn(0.0, 1.0)
}

/** Whole split units (km or mi) passed at [meters]. */
fun splitsPassed(meters: Double, unitMeters: Double): Int =
    if (unitMeters <= 0 || !meters.isFinite() || meters <= 0) 0 else floor(meters / unitMeters + 1e-9).toInt()
