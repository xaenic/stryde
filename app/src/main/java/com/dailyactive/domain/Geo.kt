package com.dailyactive.domain

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

private const val EARTH_RADIUS_METERS = 6_371_000.0
private const val IDLE_MS = 10_000L
private const val MAX_FIX_GAP_MS = 30_000L
const val MAX_TRACK_ACCURACY_METERS = 35.0

fun haversine(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val halfLat = Math.toRadians(lat2 - lat1) / 2
    val halfLon = Math.toRadians(lon2 - lon1) / 2
    val chord = sin(halfLat) * sin(halfLat) +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(halfLon) * sin(halfLon)
    return 2 * EARTH_RADIUS_METERS * asin(sqrt(chord.coerceIn(0.0, 1.0)))
}

data class GeoFix(
    val latitude: Double,
    val longitude: Double,
    val altitude: Double?,
    val accuracy: Double,
    val elapsedMs: Long,
    val speed: Double? = null,
) {
    val usable get() = latitude in -90.0..90.0 && longitude in -180.0..180.0 &&
        accuracy > 0 && accuracy <= MAX_TRACK_ACCURACY_METERS
}

data class GeoLeg(val meters: Double = 0.0, val seconds: Double = 0.0) {
    val speed get() = if (seconds > 0) meters / seconds else 0.0
}

data class RecordedFix(val leg: GeoLeg, val altitude: Double?)

data class TrackStats(
    val elapsedMs: Long = 0,
    val movingSeconds: Double = 0.0,
    val meters: Double = 0.0,
    val currentSpeed: Double = 0.0,
    val elevationGain: Double? = null,
    val autoPaused: Boolean = false,
) {
    val averageSpeed get() = if (movingSeconds > 0) meters / movingSeconds else 0.0
}

fun shouldAutoPause(nowMs: Long, lastMovementMs: Long, enabled: Boolean): Boolean =
    enabled && nowMs - lastMovementMs >= IDLE_MS

/**
 * Uses monotonic time so changing the device clock can't add time or distance. With [smoothed]
 * fixes (see PositionSmoother) a fix without a reported speed is treated as possibly standing
 * still, so the slow drift of a filtered position can't add up to distance.
 */
class TrackRecorder(startMs: Long, autoPause: Boolean, private val smoothed: Boolean = false) {
    var autoPause = autoPause
        private set
    var paused = false
        private set
    private var autoPaused = false
    private var elapsedBeforePause = 0L
    private var runningSince = startMs
    private var lastMovement = startMs
    private var lastUsableFix = startMs
    private var anchor: GeoFix? = null
    private var distance = 0.0
    private var movingSeconds = 0.0
    private var speed = 0.0
    private val elevation = Elevation()

    fun record(fix: GeoFix): RecordedFix? {
        if (paused || !fix.usable || fix.elapsedMs < runningSince || fix.elapsedMs <= lastUsableFix) return null
        val previous = anchor
        val sinceLastFix = fix.elapsedMs - lastUsableFix
        val signalGap = sinceLastFix > MAX_FIX_GAP_MS
        val sinceAnchor = previous?.let { fix.elapsedMs - it.elapsedMs } ?: 0L
        val meters = previous?.let { haversine(it.latitude, it.longitude, fix.latitude, fix.longitude) } ?: 0.0
        val leg = when {
            previous == null || signalGap -> GeoLeg()
            sinceAnchor < 500L -> return null
            sinceLastFix < 5_000 && fix.accuracy > previous.accuracy * 2 + 5 -> return null
            meters / (sinceAnchor / 1000.0) > 100 -> return null
            else -> {
                val jitter = hypot(previous.accuracy, fix.accuracy)
                val noiseFloor = when {
                    // A filtered position drifts slowly while standing, so it needs a wider margin.
                    smoothed && (fix.speed == null || fix.speed < 0.45) -> jitter * 1.25
                    fix.speed != null && fix.speed < 0.45 -> jitter
                    else -> jitter * 0.65
                }
                lastUsableFix = fix.elapsedMs
                if (meters < maxOf(3.0, noiseFloor)) return null
                val seconds = if (sinceAnchor < IDLE_MS) {
                    sinceAnchor / 1000.0
                } else {
                    val reported = fix.speed?.takeIf { it >= 0.45 }?.let { meters / it }
                    (reported ?: sinceLastFix / 1000.0).coerceIn(1.0, IDLE_MS / 1000.0)
                }
                GeoLeg(meters, seconds)
            }
        }

        refreshPause(fix.elapsedMs)
        if (leg.meters > 0) {
            if (autoPaused) {
                autoPaused = false
                runningSince = fix.elapsedMs
            }
            val newSpeed = leg.speed
            speed = if (fix.elapsedMs - lastMovement >= IDLE_MS || speed == 0.0) newSpeed else speed * 0.6 + newSpeed * 0.4
            lastMovement = fix.elapsedMs
            distance += leg.meters
            movingSeconds += leg.seconds
        } else {
            elevation.breakSegment()
        }
        lastUsableFix = fix.elapsedMs
        anchor = fix
        return RecordedFix(leg, elevation.add(fix.altitude))
    }

    fun setPaused(value: Boolean, nowMs: Long) {
        if (paused == value) return
        refreshPause(nowMs)
        if (value && !autoPaused) closeClock(nowMs)
        paused = value
        autoPaused = false
        runningSince = nowMs
        lastMovement = nowMs
        lastUsableFix = nowMs
        anchor = null
        speed = 0.0
    }

    fun setAutoPause(enabled: Boolean, nowMs: Long) {
        if (autoPause == enabled) return
        autoPause = enabled
        if (enabled && nowMs - lastMovement >= IDLE_MS) {
            lastMovement = nowMs
            speed = 0.0
        }
        if (!enabled && autoPaused) {
            autoPaused = false
            runningSince = nowMs
        }
        refreshPause(nowMs)
    }

    fun stats(nowMs: Long): TrackStats {
        refreshPause(nowMs)
        val running = !paused && !autoPaused
        return TrackStats(
            elapsedMs = elapsedBeforePause + if (running) (nowMs - runningSince).coerceAtLeast(0) else 0,
            movingSeconds = movingSeconds,
            meters = distance,
            currentSpeed = if (running && nowMs - lastMovement < IDLE_MS) speed else 0.0,
            elevationGain = elevation.gain,
            autoPaused = autoPaused,
        )
    }

    private fun refreshPause(nowMs: Long) {
        if (!paused && !autoPaused && shouldAutoPause(nowMs, lastMovement, autoPause)) {
            closeClock(lastMovement + IDLE_MS)
            autoPaused = true
        }
    }

    private fun closeClock(atMs: Long) {
        elapsedBeforePause += (atMs - runningSince).coerceAtLeast(0)
    }

    /**
     * Carries totals over from a saved checkpoint (see TrackResume.kt) after the process restarted.
     * The clock base is new, so the next fix starts a fresh leg instead of jumping from an old anchor.
     */
    fun restore(elapsedMs: Long, meters: Double, movingSeconds: Double, elevationGain: Double?, paused: Boolean, nowMs: Long) {
        elapsedBeforePause = elapsedMs.coerceAtLeast(0)
        distance = meters.coerceAtLeast(0.0)
        this.movingSeconds = movingSeconds.coerceAtLeast(0.0)
        elevation.seed(elevationGain)
        this.paused = paused
        autoPaused = false
        runningSince = nowMs
        lastMovement = nowMs
        lastUsableFix = nowMs
        anchor = null
        speed = 0.0
    }
}

/** Median filter rejects altitude spikes. A reversal must clear the deadband before it adds gain. */
class Elevation {
    private val window = ArrayDeque<Double>()
    private var trough: Double? = null
    private var peak: Double? = null
    private var climbing = false
    var gain: Double? = null
        private set

    fun add(altitude: Double?): Double? {
        if (altitude == null || !altitude.isFinite()) return null
        window.addLast(altitude)
        if (window.size > 5) window.removeFirst()
        if (window.size < 3) return null
        val smoothed = window.sorted()[window.size / 2]
        val low = trough ?: smoothed
        val high = peak ?: smoothed
        if (climbing) {
            if (smoothed > high) {
                gain = (gain ?: 0.0) + smoothed - high
                peak = smoothed
            } else if (high - smoothed >= 3) {
                climbing = false
                trough = smoothed
            }
        } else if (smoothed - low >= 3) {
            climbing = true
            gain = (gain ?: 0.0) + smoothed - low
            peak = smoothed
        } else {
            trough = minOf(low, smoothed)
        }
        if (gain == null) gain = 0.0
        return smoothed
    }

    fun seed(previousGain: Double?) {
        gain = previousGain?.takeIf { it.isFinite() && it >= 0 }
    }

    fun breakSegment() {
        window.clear()
        trough = null
        peak = null
        climbing = false
    }
}

data class TrackSplit(val meters: Double, val seconds: Double, val complete: Boolean) {
    val pace get() = seconds / meters
}

fun trackSplits(legs: List<GeoLeg>, unitMeters: Double): List<TrackSplit> {
    require(unitMeters.isFinite() && unitMeters > 0)
    val splits = mutableListOf<TrackSplit>()
    var meters = 0.0
    var seconds = 0.0
    for (leg in legs) {
        if (!leg.meters.isFinite() || leg.meters <= 0 || !leg.seconds.isFinite() || leg.seconds <= 0) continue
        var remaining = leg.meters
        while (remaining > 1e-6) {
            val part = minOf(unitMeters - meters, remaining)
            meters += part
            seconds += leg.seconds * (part / leg.meters)
            remaining -= part
            if (meters >= unitMeters - 1e-6) {
                splits += TrackSplit(unitMeters, seconds, complete = true)
                meters = 0.0
                seconds = 0.0
            }
        }
    }
    if (meters > 1e-6) splits += TrackSplit(meters, seconds, complete = false)
    return splits
}

fun fastestSplit(splits: List<TrackSplit>): Int? =
    splits.indices.filter { splits[it].complete }.minByOrNull { splits[it].pace }
        ?: splits.indices.minByOrNull { splits[it].pace }
