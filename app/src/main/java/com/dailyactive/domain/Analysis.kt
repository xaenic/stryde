package com.dailyactive.domain

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The session analysis screen's maths: a smoothed elevation profile with gain, loss and grade,
 * splits with elevation change, and a smoothed speed series with its range. Built on [RouteProfile]
 * so the charts and the map agree on where a distance is.
 */

/** Fewer fixes than this make charts of GPS noise, so the analysis stays hidden. */
const val ANALYSIS_MIN_POINTS = 20

fun hasEnoughForAnalysis(route: RouteProfile): Boolean =
    route.samples.size >= ANALYSIS_MIN_POINTS && route.totalMeters > 0

/**
 * Centred moving median over [window] neighbours, skipping gaps. One spike can't move a median,
 * which is why this beats a mean for barometer-free GPS altitude. Nulls stay null.
 */
fun movingMedian(values: List<Double?>, window: Int = 5): List<Double?> {
    require(window >= 1)
    val half = window / 2
    return values.mapIndexed { index, value ->
        if (value == null || !value.isFinite()) return@mapIndexed null
        val around = (index - half..index + half).mapNotNull { i -> values.getOrNull(i)?.takeIf { it.isFinite() } }.sorted()
        if (around.size % 2 == 1) around[around.size / 2] else (around[around.size / 2 - 1] + around[around.size / 2]) / 2
    }
}

/**
 * Altitude per fix for the profile: the recorder's own smoothed value where it has one (live
 * recordings), otherwise a small moving median of the raw value (imports, the first fixes of a
 * recording). Null where neither exists.
 */
fun analysisAltitudes(raw: List<Double?>, smoothed: List<Double?>): List<Double?> {
    require(raw.size == smoothed.size)
    val median = movingMedian(raw)
    return raw.indices.map { i -> smoothed[i]?.takeIf { it.isFinite() } ?: median[i] }
}

/** Altitude against distance along the route, for the profile chart and the scrub readout. */
class ElevationProfile internal constructor(
    /** Metres along the route of each altitude, ascending. */
    val distances: DoubleArray,
    val altitudes: DoubleArray,
    /** The whole route's length, which may run past the last fix with an altitude. */
    val totalMeters: Double,
    deadband: Double,
) {
    val min: Double = altitudes.min()
    val max: Double = altitudes.max()
    val gain: Double
    val loss: Double

    init {
        // A change counts only once it clears the deadband, so hovering GPS doesn't pile up climb.
        var up = 0.0
        var down = 0.0
        var reference = altitudes.first()
        for (altitude in altitudes) {
            val change = altitude - reference
            if (abs(change) >= deadband) {
                if (change > 0) up += change else down -= change
                reference = altitude
            }
        }
        gain = up
        loss = down
    }

    /** Linearly interpolated altitude at [meters]; the ends hold flat past the first and last fix. */
    fun altitudeAt(meters: Double): Double {
        if (meters <= distances.first()) return altitudes.first()
        if (meters >= distances.last()) return altitudes.last()
        var low = 0
        var high = distances.lastIndex
        while (high - low > 1) {
            val mid = (low + high) / 2
            if (distances[mid] <= meters) low = mid else high = mid
        }
        val span = distances[high] - distances[low]
        if (span <= 0) return altitudes[high]
        return altitudes[low] + (altitudes[high] - altitudes[low]) * (meters - distances[low]) / span
    }

    /**
     * Grade in percent around [meters], over [window] metres so one fix can't make a cliff. Near
     * the ends the window shifts inward. Null when the route is shorter than [minSpan].
     */
    fun gradeAt(meters: Double, window: Double = 60.0, minSpan: Double = 20.0): Double? {
        val first = distances.first()
        val last = distances.last()
        if (last - first < minSpan) return null
        val half = window / 2
        var from = meters - half
        var to = meters + half
        if (from < first) { to += first - from; from = first }
        if (to > last) { from -= to - last; to = last }
        from = from.coerceAtLeast(first)
        val span = to - from
        if (span < minSpan) return null
        return ((altitudeAt(to) - altitudeAt(from)) / span * 100).coerceIn(-60.0, 60.0)
    }

    /** [buckets] altitudes evenly spaced from 0 to [totalMeters], for drawing. */
    fun resample(buckets: Int): DoubleArray {
        require(buckets >= 2)
        return DoubleArray(buckets) { altitudeAt(totalMeters * it / (buckets - 1)) }
    }
}

/**
 * The profile for [route] from per-fix [altitudes] (see [analysisAltitudes]). Null without at
 * least two fixes with an altitude spread along the route.
 */
fun elevationProfile(route: RouteProfile, altitudes: List<Double?>, deadband: Double = 2.0): ElevationProfile? {
    require(altitudes.size == route.samples.size)
    val distances = ArrayList<Double>()
    val values = ArrayList<Double>()
    altitudes.forEachIndexed { index, altitude ->
        if (altitude == null || !altitude.isFinite()) return@forEachIndexed
        distances += route.distances[index]
        values += altitude
    }
    if (values.size < 2 || distances.last() - distances.first() <= 0) return null
    return ElevationProfile(distances.toDoubleArray(), values.toDoubleArray(), route.totalMeters, deadband)
}

/** [routeSplits] with each split's elevation change read from the smoothed [elevation] profile. */
fun analysisSplits(route: RouteProfile, elevation: ElevationProfile?, unitMeters: Double): List<RouteSplit> {
    if (route.totalMeters <= 0) return emptyList()
    var start = 0.0
    return routeSplits(route, unitMeters).map { split ->
        val end = start + split.meters
        val change = elevation?.let { it.altitudeAt(end) - it.altitudeAt(start) }
        start = end
        split.copy(elevationChange = change)
    }
}

/** The number of the fastest split: complete ones only, unless every split is partial. */
fun fastestRouteSplit(splits: List<RouteSplit>): Int? =
    splits.filter { it.complete }.ifEmpty { splits }.filter { it.speed > 0 }.maxByOrNull { it.speed }?.number

/** Moving mean of the non-null values within [radius] of each point; gaps (stops) stay gaps. */
fun smoothSeries(values: List<Double?>, radius: Int = 2): List<Double?> = values.mapIndexed { index, value ->
    if (value == null) return@mapIndexed null
    val around = (index - radius..index + radius).mapNotNull { values.getOrNull(it) }
    around.average()
}

/** Average moving speed in m/s: distance over the time spent covering it. */
fun averageSpeed(route: RouteProfile): Double =
    if (route.totalSeconds > 0) route.totalMeters / route.totalSeconds else 0.0

/**
 * The y range for a speed chart: 2nd to 98th percentile with a little headroom, so a GPS spike
 * doesn't flatten the rest. Always contains [average] so its line stays on the chart.
 */
fun speedRange(values: List<Double?>, average: Double): ClosedFloatingPointRange<Double>? {
    val sorted = values.filterNotNull().filter { it.isFinite() && it > 0 }.sorted()
    if (sorted.isEmpty()) return null
    var low = minOf(percentile(sorted, 0.02), average.takeIf { it > 0 } ?: Double.MAX_VALUE)
    var high = maxOf(percentile(sorted, 0.98), average)
    val pad = ((high - low) * 0.1).coerceAtLeast(0.1)
    low = (low - pad).coerceAtLeast(0.0)
    high += pad
    return low..high
}

/** Grade as the scrub readout shows it: "+6%", "−2%", one decimal under 10%. */
fun formatScrubGrade(percent: Double): String {
    val size = abs(percent)
    val number = if (size < 9.95) String.format(Locale.getDefault(), "%.1f", size) else size.roundToInt().toString()
    val sign = when {
        number.all { it == '0' || !it.isDigit() } -> ""
        percent > 0 -> "+"
        else -> "−"
    }
    return "$sign$number%"
}

/** An altitude (not a climb, so no sign): "412 m" or "1352 ft". */
fun formatAltitude(meters: Double, miles: Boolean): String =
    if (miles) "${(meters * 3.28084).roundToInt()} ft" else "${meters.roundToInt()} m"

/** A descent for the stats row: "−84 m". */
fun formatLoss(meters: Double, miles: Boolean): String = "−" + formatAltitude(abs(meters), miles)
