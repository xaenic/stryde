package com.dailyactive.domain

import kotlin.math.floor
import kotlin.math.roundToLong

fun coachUnitMeters(miles: Boolean) = if (miles) 1609.344 else 1000.0

fun paceSeconds(speed: Double, miles: Boolean): Double? =
    if (speed.isFinite() && speed > 0) coachUnitMeters(miles) / speed else null

data class CoachSplit(val totals: TrackStats, val paceChangeSeconds: Double?)

class SplitCoach(private val distanceMeters: Double?, private val minutes: Int) {
    private var prior = TrackStats()
    private var boundary = TrackStats()
    private var lastPace: Double? = null

    private fun progress(stats: TrackStats): Double =
        if (distanceMeters != null) stats.meters / distanceMeters else stats.elapsedMs / (minutes * 60_000.0)

    fun update(stats: TrackStats, miles: Boolean): CoachSplit? {
        val before = progress(prior)
        val after = progress(stats)
        val whole = floor(after)
        if (whole <= floor(before)) {
            prior = stats
            return null
        }
        // A GPS fix may overshoot the split. Keep its extra distance and time for the next split.
        val fraction = (whole - before) / (after - before)
        val totals = stats.copy(
            meters = distanceMeters?.let { whole * it } ?: prior.meters + (stats.meters - prior.meters) * fraction,
            elapsedMs = if (distanceMeters == null) (whole * minutes * 60_000).roundToLong()
                else prior.elapsedMs + ((stats.elapsedMs - prior.elapsedMs) * fraction).roundToLong(),
            movingSeconds = prior.movingSeconds + (stats.movingSeconds - prior.movingSeconds) * fraction,
        )
        val seconds = (totals.elapsedMs - boundary.elapsedMs) / 1000.0
        val meters = totals.meters - boundary.meters
        val pace = if (seconds > 0 && meters > 0) paceSeconds(meters / seconds, miles) else null
        val previous = lastPace
        boundary = totals
        lastPace = pace
        prior = stats
        return CoachSplit(totals, if (previous != null && pace != null) pace - previous else null)
    }
}

enum class PaceBand { WAITING, FAST, ON_TARGET, SLOW }

data class PaceTarget(val seconds: Int, val miles: Boolean) {
    val tolerance get() = 15
    fun band(speed: Double): PaceBand {
        val pace = paceSeconds(speed, miles) ?: return PaceBand.WAITING
        return when {
            pace < seconds - tolerance -> PaceBand.FAST
            pace > seconds + tolerance -> PaceBand.SLOW
            else -> PaceBand.ON_TARGET
        }
    }
}

/** A band must persist before it alerts. Repeating alerts share a cooldown across both bands. */
class PaceAlerts {
    private var previous = PaceBand.WAITING
    private var since = 0L
    private var lastAlert: Long? = null

    fun update(band: PaceBand, now: Long): PaceBand? {
        if (band != previous) {
            previous = band
            since = now
        }
        if (band != PaceBand.FAST && band != PaceBand.SLOW) return null
        if (now - since < 8_000 || lastAlert?.let { now - it < 30_000 } == true) return null
        lastAlert = now
        return band
    }
}
