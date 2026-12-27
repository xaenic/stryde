package com.dailyactive.domain

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Pure maths behind the Strava-style maps: pace colouring, split markers, the splits table, chart
 * series and the scrubbing link between a chart and the map. Inputs are plain samples so this file
 * stays free of Room and Android.
 */
data class TrackSample(
    val lat: Double,
    val lon: Double,
    val segmentMeters: Double,
    val segmentSeconds: Double,
    val altitude: Double? = null,
) {
    val coordinate get() = RouteCoordinate(lat, lon)
    val connects get() = segmentMeters > 0
}

/** Cumulative distance and time per sample, with a pace-smoothed speed for colouring and charts. */
class RouteProfile(val samples: List<TrackSample>, smoothingMeters: Double = 120.0) {
    val distances: DoubleArray = DoubleArray(samples.size)
    val times: DoubleArray = DoubleArray(samples.size)

    /** Metres per second around each sample, averaged over [smoothingMeters] so GPS jitter doesn't flash colours. */
    val speeds: DoubleArray

    init {
        var meters = 0.0
        var seconds = 0.0
        samples.forEachIndexed { index, sample ->
            if (sample.segmentMeters.isFinite() && sample.segmentMeters > 0) meters += sample.segmentMeters
            if (sample.segmentSeconds.isFinite() && sample.segmentSeconds > 0) seconds += sample.segmentSeconds
            distances[index] = meters
            times[index] = seconds
        }
        speeds = smoothSpeeds(smoothingMeters)
    }

    val totalMeters get() = distances.lastOrNull() ?: 0.0
    val totalSeconds get() = times.lastOrNull() ?: 0.0
    val isEmpty get() = samples.isEmpty()

    private fun smoothSpeeds(window: Double): DoubleArray {
        val out = DoubleArray(samples.size)
        if (samples.isEmpty()) return out
        val half = window / 2
        var start = 0
        var end = 0
        for (index in samples.indices) {
            val here = distances[index]
            while (start < index && distances[start] < here - half) start++
            if (end < index) end = index
            while (end < samples.lastIndex && distances[end + 1] <= here + half) end++
            val meters = distances[end] - distances[start]
            val seconds = times[end] - times[start]
            out[index] = when {
                seconds > 0 && meters > 0 -> meters / seconds
                samples[index].segmentSeconds > 0 -> samples[index].segmentMeters / samples[index].segmentSeconds
                else -> 0.0
            }
        }
        return out
    }

    /** The sample nearest [meters] along the route (binary search). */
    fun indexAt(meters: Double): Int {
        if (samples.isEmpty()) return -1
        var low = 0
        var high = samples.lastIndex
        while (low < high) {
            val mid = (low + high) / 2
            if (distances[mid] < meters) low = mid + 1 else high = mid
        }
        if (low > 0 && abs(distances[low - 1] - meters) <= abs(distances[low] - meters)) return low - 1
        return low
    }

    /** The position at [meters] along the route, interpolated between the two samples around it. */
    fun coordinateAt(meters: Double): RouteCoordinate? {
        if (samples.isEmpty()) return null
        if (meters <= 0) return samples.first().coordinate
        if (meters >= totalMeters) return samples.last().coordinate
        var low = 0
        var high = samples.lastIndex
        while (low < high) {
            val mid = (low + high) / 2
            if (distances[mid] < meters) low = mid + 1 else high = mid
        }
        val after = samples[low]
        val before = samples[(low - 1).coerceAtLeast(0)]
        val span = distances[low] - distances[(low - 1).coerceAtLeast(0)]
        if (span <= 0 || !after.connects) return after.coordinate
        val t = ((meters - distances[low - 1]) / span).coerceIn(0.0, 1.0)
        return RouteCoordinate(
            before.lat + (after.lat - before.lat) * t,
            before.lon + wrapLongitude(after.lon - before.lon) * t,
        )
    }

    /** Interpolated altitude at [meters], or null where the recording had none. */
    fun altitudeAt(meters: Double): Double? {
        val index = indexAt(meters)
        if (index < 0) return null
        samples[index].altitude?.let { return it }
        // Fall back to the nearest sample that has one.
        for (step in 1..samples.size) {
            samples.getOrNull(index - step)?.altitude?.let { return it }
            samples.getOrNull(index + step)?.altitude?.let { return it }
        }
        return null
    }
}

// ---- pace colouring ---------------------------------------------------------------------------

/** Speeds mapped to the legend: [slow] and [fast] are the legend's ends, [fractions] 0 (slow) to 1 (fast). */
data class PaceColouring(val fractions: FloatArray, val slow: Double, val fast: Double)

/**
 * Colours by percentile so a single GPS spike or a long stop doesn't squash the whole route into
 * one colour. Stopped samples (speed 0) count as slowest.
 */
fun paceColouring(speeds: DoubleArray, lowPercentile: Double = 0.05, highPercentile: Double = 0.95): PaceColouring {
    val moving = speeds.filter { it.isFinite() && it > 0 }.sorted()
    if (moving.isEmpty()) return PaceColouring(FloatArray(speeds.size) { 0.5f }, 0.0, 0.0)
    val slow = percentile(moving, lowPercentile)
    val fast = percentile(moving, highPercentile)
    val span = fast - slow
    val fractions = FloatArray(speeds.size) { index ->
        val speed = speeds[index]
        when {
            span <= 1e-9 -> 0.5f
            !speed.isFinite() || speed <= 0 -> 0f
            else -> ((speed - slow) / span).coerceIn(0.0, 1.0).toFloat()
        }
    }
    return PaceColouring(fractions, slow, fast)
}

internal fun percentile(sorted: List<Double>, fraction: Double): Double {
    if (sorted.isEmpty()) return 0.0
    val position = (sorted.lastIndex * fraction.coerceIn(0.0, 1.0))
    val below = position.toInt()
    val above = (below + 1).coerceAtMost(sorted.lastIndex)
    return sorted[below] + (sorted[above] - sorted[below]) * (position - below)
}

/** Where [fraction] falls between gradient stops: the stop index below it and the 0..1 mix to the next. */
fun gradientStop(fraction: Float, stops: Int): Pair<Int, Float> {
    require(stops >= 2)
    val scaled = fraction.coerceIn(0f, 1f) * (stops - 1)
    val index = scaled.toInt().coerceAtMost(stops - 2)
    return index to (scaled - index)
}

// ---- splits ---------------------------------------------------------------------------------------

data class SplitMarker(val number: Int, val coordinate: RouteCoordinate)

/** A marker at every whole [unitMeters] along the route, as Strava shows km or mile markers. */
fun splitMarkers(profile: RouteProfile, unitMeters: Double, limit: Int = 200): List<SplitMarker> {
    require(unitMeters.isFinite() && unitMeters > 0)
    val count = (profile.totalMeters / unitMeters + 1e-9).toInt().coerceAtMost(limit)
    return (1..count).mapNotNull { number -> profile.coordinateAt(number * unitMeters)?.let { SplitMarker(number, it) } }
}

data class RouteSplit(
    val number: Int,
    val meters: Double,
    val seconds: Double,
    val complete: Boolean,
    val elevationChange: Double?,
) {
    /** Seconds per metre, or null when the split had no recorded time. */
    val pace get() = if (meters > 0 && seconds > 0) seconds / meters else null
    val speed get() = if (meters > 0 && seconds > 0) meters / seconds else 0.0
}

/** Splits per [unitMeters] with time and elevation change; the last partial one is kept if it's over 1% of a unit. */
fun routeSplits(profile: RouteProfile, unitMeters: Double): List<RouteSplit> {
    require(unitMeters.isFinite() && unitMeters > 0)
    val legs = profile.samples.map { GeoLeg(it.segmentMeters, it.segmentSeconds) }
    val hasAltitude = profile.samples.any { it.altitude != null }
    var start = 0.0
    return trackSplits(legs, unitMeters)
        .filter { it.complete || it.meters >= unitMeters * 0.01 }
        .mapIndexed { index, split ->
            val end = start + split.meters
            val change = if (hasAltitude) {
                val from = profile.altitudeAt(start)
                val to = profile.altitudeAt(end)
                if (from != null && to != null) to - from else null
            } else null
            start = end
            RouteSplit(index + 1, split.meters, split.seconds, split.complete, change)
        }
}

/** 0..1 bar length for a split: the fastest complete split fills the bar. */
fun splitBar(split: RouteSplit, splits: List<RouteSplit>): Float {
    val fastest = splits.filter { it.complete }.ifEmpty { splits }.maxOfOrNull { it.speed } ?: return 0f
    if (fastest <= 0) return 0f
    return (split.speed / fastest).coerceIn(0.0, 1.0).toFloat()
}

// ---- charts and scrubbing --------------------------------------------------------------------------

/** One chart series: [values] at evenly spaced distances from 0 to [totalMeters]; null is a gap. */
data class ChartSeries(val values: List<Double?>, val totalMeters: Double) {
    val min get() = values.filterNotNull().minOrNull()
    val max get() = values.filterNotNull().maxOrNull()
    val hasData get() = values.any { it != null }
}

/** Altitude resampled into [buckets] evenly spaced columns. */
fun elevationSeries(profile: RouteProfile, buckets: Int = 160): ChartSeries {
    if (profile.samples.none { it.altitude != null } || profile.totalMeters <= 0) return ChartSeries(emptyList(), 0.0)
    return ChartSeries(
        (0 until buckets).map { profile.altitudeAt(profile.totalMeters * it / (buckets - 1).coerceAtLeast(1)) },
        profile.totalMeters,
    )
}

/** Speed (m/s) averaged per column, so the pace chart reads as Strava's: smooth, gaps where stopped. */
fun speedSeries(profile: RouteProfile, buckets: Int = 120): ChartSeries {
    val total = profile.totalMeters
    if (total <= 0 || profile.samples.size < 2) return ChartSeries(emptyList(), 0.0)
    val meters = DoubleArray(buckets)
    val seconds = DoubleArray(buckets)
    var travelled = 0.0
    for (sample in profile.samples) {
        val leg = sample.segmentMeters
        if (!leg.isFinite() || leg <= 0 || !sample.segmentSeconds.isFinite() || sample.segmentSeconds <= 0) continue
        val bucket = ((travelled + leg / 2) / total * buckets).toInt().coerceIn(0, buckets - 1)
        meters[bucket] += leg
        seconds[bucket] += sample.segmentSeconds
        travelled += leg
    }
    return ChartSeries((0 until buckets).map { if (seconds[it] > 0) meters[it] / seconds[it] else null }, total)
}

/** Chart x (0..1 of its width) to metres along the route. */
fun scrubMeters(fraction: Float, totalMeters: Double): Double =
    fraction.coerceIn(0f, 1f) * totalMeters.coerceAtLeast(0.0)

/** Metres along the route to the chart's 0..1 x. */
fun scrubFraction(meters: Double, totalMeters: Double): Float =
    if (totalMeters <= 0) 0f else (meters / totalMeters).coerceIn(0.0, 1.0).toFloat()

/** The series value under a scrub at [fraction], or the nearest non-gap value. */
fun ChartSeries.valueAt(fraction: Float): Double? {
    if (values.isEmpty()) return null
    val index = (fraction.coerceIn(0f, 1f) * values.lastIndex).toInt().coerceIn(0, values.lastIndex)
    values[index]?.let { return it }
    for (step in 1..values.size) {
        values.getOrNull(index - step)?.let { return it }
        values.getOrNull(index + step)?.let { return it }
    }
    return null
}

// ---- live recording -------------------------------------------------------------------------------

/** Compass bearing from [from] to [to] in degrees, 0 = north, clockwise. */
fun bearing(from: RouteCoordinate, to: RouteCoordinate): Double {
    val lat1 = Math.toRadians(from.lat)
    val lat2 = Math.toRadians(to.lat)
    val dLon = Math.toRadians(wrapLongitude(to.lon - from.lon))
    val y = sin(dLon) * cos(lat2)
    val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
    return (Math.toDegrees(atan2(y, x)) + 360) % 360
}

/**
 * Heading for the live arrow: the bearing from the newest point back at least [minMeters] along the
 * track, so standing still doesn't spin the arrow. Null until the user has moved that far.
 */
fun liveHeading(points: List<TrackSample>, minMeters: Double = 8.0): Double? {
    if (points.size < 2) return null
    val newest = points.last()
    var travelled = 0.0
    for (index in points.lastIndex downTo 1) {
        if (!points[index].connects) return null
        travelled += points[index].segmentMeters
        if (travelled >= minMeters) return bearing(points[index - 1].coordinate, newest.coordinate)
    }
    return null
}

// ---- sheet ----------------------------------------------------------------------------------------

/**
 * Where a dragged bottom sheet settles: [offset] is how far it is pushed down (0 = expanded,
 * [collapsed] = peeking). A fling over [flingSpeed] px/s wins; otherwise the nearer end.
 */
fun sheetSettle(offset: Float, velocity: Float, collapsed: Float, flingSpeed: Float = 1200f): Float {
    if (collapsed <= 0f) return 0f
    return when {
        velocity > flingSpeed -> collapsed
        velocity < -flingSpeed -> 0f
        offset > collapsed / 2 -> collapsed
        else -> 0f
    }
}

// ---- thumbnails -----------------------------------------------------------------------------------

/** One kept vertex of a [RouteOutline]: x, y in 0..1 (y down) and its index in the source route. */
data class OutlinePoint(val x: Float, val y: Float, val index: Int)

/**
 * A route squeezed into a unit square for thumbnails and the offline map: equirectangular
 * projection corrected for latitude, centred with its aspect kept. [sections] are the connected
 * runs, thinned to about maxPoints in total; [project] places any other coordinate in the same frame.
 */
class RouteOutline internal constructor(
    val sections: List<List<OutlinePoint>>,
    private val origin: RouteCoordinate,
    private val latScale: Double,
    private val minX: Double,
    private val minY: Double,
    private val offsetX: Double,
    private val offsetY: Double,
    private val span: Double,
) {
    val isEmpty get() = sections.isEmpty()

    fun project(coordinate: RouteCoordinate): Pair<Float, Float> {
        val x = wrapLongitude(coordinate.lon - origin.lon) * latScale
        val y = origin.lat - coordinate.lat
        return ((x - minX + offsetX) / span).toFloat() to ((y - minY + offsetY) / span).toFloat()
    }

    companion object {
        val EMPTY = RouteOutline(emptyList(), RouteCoordinate(0.0, 0.0), 1.0, 0.0, 0.0, 0.0, 0.0, 1.0)
    }
}

fun routeOutline(vertices: List<RouteVertex>, maxPoints: Int = 160): RouteOutline {
    val usable = vertices.withIndex().filter { it.value.coordinate.usable }
    if (usable.size < 2) return RouteOutline.EMPTY
    val origin = usable.first().value.coordinate
    val latScale = cos(Math.toRadians(usable.map { it.value.coordinate.lat }.average())).coerceAtLeast(1e-6)
    val xs = usable.map { wrapLongitude(it.value.coordinate.lon - origin.lon) * latScale }
    val ys = usable.map { origin.lat - it.value.coordinate.lat }
    val minX = xs.min()
    val minY = ys.min()
    val width = xs.max() - minX
    val height = ys.max() - minY
    val span = maxOf(width, height)
    if (span <= 1e-9) return RouteOutline.EMPTY
    val offsetX = (span - width) / 2
    val offsetY = (span - height) / 2
    val step = (usable.size / maxPoints.coerceAtLeast(2)).coerceAtLeast(1)
    val sections = mutableListOf<MutableList<OutlinePoint>>()
    usable.forEachIndexed { position, (index, vertex) ->
        val breaksNext = usable.getOrNull(position + 1)?.value?.connects == false
        val keep = position % step == 0 || position == usable.lastIndex || !vertex.connects || breaksNext
        if (!keep) return@forEachIndexed
        if (sections.isEmpty() || !vertex.connects) sections.add(mutableListOf())
        sections.last().add(
            OutlinePoint(((xs[position] - minX + offsetX) / span).toFloat(), ((ys[position] - minY + offsetY) / span).toFloat(), index),
        )
    }
    return RouteOutline(sections.filter { it.size > 1 }, origin, latScale, minX, minY, offsetX, offsetY, span)
}

/** The outline as plain (x, y) sections, for callers that don't need indices. */
fun thumbnailPath(vertices: List<RouteVertex>, maxPoints: Int = 160): List<List<Pair<Float, Float>>> =
    routeOutline(vertices, maxPoints).sections.map { section -> section.map { it.x to it.y } }

// ---- dark map tiles -------------------------------------------------------------------------------

/**
 * A 4x5 colour matrix (Android ColorMatrix layout, channels 0..255) that turns a light raster map
 * into a dark one: brightness is inverted and mapped from [dark] (for the brightest map colours,
 * like land and roads) up to [light] (for colours at or below [floor] luminance, like labels).
 * Colours are 0xRRGGBB.
 */
fun darkTileMatrix(dark: Int, light: Int, floor: Float = 150f): FloatArray {
    val range = (255f - floor).coerceAtLeast(1f)
    val out = FloatArray(20)
    for (channel in 0..2) {
        val shift = 16 - channel * 8
        val low = (dark shr shift and 0xFF).toFloat()
        val high = (light shr shift and 0xFF).toFloat()
        // out = high - (high - low) * (L - floor) / range, with L = 0.299 R + 0.587 G + 0.114 B.
        val k = (high - low) / range
        out[channel * 5] = -k * 0.299f
        out[channel * 5 + 1] = -k * 0.587f
        out[channel * 5 + 2] = -k * 0.114f
        out[channel * 5 + 4] = high + k * floor
    }
    out[18] = 1f
    return out
}

/** Applies a [darkTileMatrix] to one 0xRRGGBB colour, clamped like the GPU does. Used by tests. */
fun applyColorMatrix(matrix: FloatArray, color: Int): Int {
    val r = (color shr 16 and 0xFF).toFloat()
    val g = (color shr 8 and 0xFF).toFloat()
    val b = (color and 0xFF).toFloat()
    fun channel(row: Int) =
        (matrix[row * 5] * r + matrix[row * 5 + 1] * g + matrix[row * 5 + 2] * b + matrix[row * 5 + 3] * 255 + matrix[row * 5 + 4])
            .roundToInt().coerceIn(0, 255)
    return (channel(0) shl 16) or (channel(1) shl 8) or channel(2)
}

// ---- map styles -----------------------------------------------------------------------------------

/** The map look, stored by [id]. Dark is the default because it matches Stryde's palette. */
enum class MapStyle(val id: String) {
    DARK("dark"), STANDARD("standard"), TOPO("topo");

    companion object {
        fun fromId(id: String?): MapStyle = entries.firstOrNull { it.id == id } ?: DARK
    }
}
