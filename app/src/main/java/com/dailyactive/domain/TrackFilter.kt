package com.dailyactive.domain

/**
 * GPS settings per activity: how often to ask for a fix, the fastest speed that is still
 * believable, and how quickly the smoother lets the position move (metres per second of noise).
 * Slow activities sample less often to save battery; rides sample faster so corners stay sharp.
 */
data class TrackSampling(
    val intervalMs: Long,
    val minIntervalMs: Long,
    val maxSpeed: Double,
    val processNoise: Double,
)

fun trackSampling(typeId: String): TrackSampling = when (typeId) {
    "walking", "hiking" -> TrackSampling(intervalMs = 2_000, minIntervalMs = 1_000, maxSpeed = 7.0, processNoise = 1.5)
    "swimming" -> TrackSampling(intervalMs = 3_000, minIntervalMs = 1_000, maxSpeed = 4.0, processNoise = 1.0)
    "jogging", "running" -> TrackSampling(intervalMs = 1_000, minIntervalMs = 500, maxSpeed = 12.5, processNoise = 3.0)
    "cycling" -> TrackSampling(intervalMs = 1_000, minIntervalMs = 500, maxSpeed = 30.0, processNoise = 6.0)
    "motorcycle" -> TrackSampling(intervalMs = 500, minIntervalMs = 500, maxSpeed = 85.0, processNoise = 15.0)
    // A custom type could be anything, so only the clearly impossible is rejected.
    else -> TrackSampling(intervalMs = 1_000, minIntervalMs = 500, maxSpeed = 100.0, processNoise = 5.0)
}

enum class GpsSignal { NONE, WEAK, OK, STRONG }

/** The live screen's signal bars, from the latest fix's horizontal accuracy in metres. */
fun gpsSignal(accuracy: Double?): GpsSignal = when {
    accuracy == null || !accuracy.isFinite() || accuracy <= 0 -> GpsSignal.NONE
    accuracy <= 10 -> GpsSignal.STRONG
    accuracy <= 25 -> GpsSignal.OK
    else -> GpsSignal.WEAK
}

enum class FixVerdict { ACCEPT, INACCURATE, WARMING_UP, JUMP }

/**
 * Decides whether a raw fix is good enough to record. Fixes worse than [MAX_TRACK_ACCURACY_METERS]
 * are always dropped. While the receiver warms up the bar is stricter, because the first fixes
 * after a cold start can be confidently wrong; it relaxes after a few good fixes or [WARMUP_MS].
 * A fix that implies moving faster than the activity allows is a multipath jump, unless several
 * in a row agree, which means the earlier position was the wrong one.
 */
class FixFilter(private val sampling: TrackSampling, private val startMs: Long) {
    private var last: GeoFix? = null
    private var jumps = 0
    private var goodFixes = 0
    var warm = false
        private set

    fun check(fix: GeoFix): FixVerdict {
        if (!fix.usable) return FixVerdict.INACCURATE
        if (!warm) {
            if (fix.elapsedMs - startMs >= WARMUP_MS) warm = true
            else if (fix.accuracy > WARMUP_ACCURACY_METERS) return FixVerdict.WARMING_UP
            else if (++goodFixes >= WARMUP_FIXES) warm = true
        }
        val previous = last
        if (previous != null && fix.elapsedMs > previous.elapsedMs) {
            val seconds = (fix.elapsedMs - previous.elapsedMs) / 1000.0
            val meters = haversine(previous.latitude, previous.longitude, fix.latitude, fix.longitude)
            // Both error circles can explain part of the move.
            val speed = (meters - previous.accuracy - fix.accuracy).coerceAtLeast(0.0) / seconds
            if (speed > sampling.maxSpeed && jumps < MAX_JUMPS) {
                jumps++
                return FixVerdict.JUMP
            }
        }
        jumps = 0
        last = fix
        return FixVerdict.ACCEPT
    }

    /** After a pause the user may be somewhere else entirely, so the next fix starts fresh. */
    fun reset() {
        last = null
        jumps = 0
    }

    companion object {
        const val WARMUP_MS = 30_000L
        const val WARMUP_ACCURACY_METERS = 20.0
        const val WARMUP_FIXES = 3
        const val MAX_JUMPS = 4
    }
}

/**
 * A light Kalman filter on latitude and longitude for distance and pace. Each fix's accuracy is
 * its measurement noise, and [processNoise] (m/s) is how far the true position may wander per
 * second, so a fast activity is smoothed less. The smoothed fix keeps the raw accuracy, because
 * the recorder's noise floor should reflect what the receiver reported. The first few fixes after
 * a reset are not [settled]: recording from them would anchor the route on one raw fix and count
 * the estimate's drift towards the true position as distance.
 */
class PositionSmoother(private val processNoise: Double) {
    private var lat = 0.0
    private var lon = 0.0
    private var variance = -1.0
    private var lastMs = 0L
    private var count = 0

    val settled get() = count >= SETTLE_FIXES

    fun smooth(fix: GeoFix): GeoFix {
        val measured = fix.accuracy.coerceAtLeast(1.0).let { it * it }
        val gap = fix.elapsedMs - lastMs
        if (variance < 0 || gap > RESET_GAP_MS || gap < 0) {
            lat = fix.latitude
            lon = fix.longitude
            variance = measured
            lastMs = fix.elapsedMs
            count = 1
            return fix
        }
        variance += gap / 1000.0 * processNoise * processNoise
        val gain = variance / (variance + measured)
        lat += gain * (fix.latitude - lat)
        lon = wrapLongitude(lon + gain * wrapLongitude(fix.longitude - lon))
        variance *= 1 - gain
        lastMs = fix.elapsedMs
        count++
        return fix.copy(latitude = lat, longitude = lon)
    }

    fun reset() {
        variance = -1.0
        count = 0
    }

    companion object {
        const val SETTLE_FIXES = 5
        private const val RESET_GAP_MS = 30_000L
    }
}
