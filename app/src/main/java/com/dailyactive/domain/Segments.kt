package com.dailyactive.domain

import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToLong

/** Shortest segment Stryde will save. Shorter stretches are mostly GPS noise. */
const val MIN_SEGMENT_METERS = 200.0

/** One recorded position. [connects] is false after a signal gap or pause: no line from the point before. */
data class TimedPoint(
    val lat: Double,
    val lon: Double,
    val timeMs: Long,
    val connects: Boolean = true,
    val altitude: Double? = null,
)

data class SegmentBox(val minLat: Double, val maxLat: Double, val minLon: Double, val maxLon: Double) {
    fun intersects(other: SegmentBox) =
        minLat <= other.maxLat && other.minLat <= maxLat && minLon <= other.maxLon && other.minLon <= maxLon

    fun contains(lat: Double, lon: Double) = lat in minLat..maxLat && lon in minLon..maxLon

    /** Grown by [meters] on every side. */
    fun expanded(meters: Double): SegmentBox {
        val dLat = meters / METERS_PER_DEGREE
        val mid = Math.toRadians((minLat + maxLat) / 2)
        val dLon = meters / (METERS_PER_DEGREE * cos(mid).coerceAtLeast(0.01))
        return SegmentBox(minLat - dLat, maxLat + dLat, minLon - dLon, maxLon + dLon)
    }
}

fun segmentBox(points: List<RouteCoordinate>): SegmentBox? =
    if (points.isEmpty()) null
    else SegmentBox(points.minOf { it.lat }, points.maxOf { it.lat }, points.minOf { it.lon }, points.maxOf { it.lon })

/** Tolerances from the spec: near the start and end, and close to the line in between. */
data class SegmentTolerance(
    val endpointMeters: Double = 25.0,
    val corridorMeters: Double = 30.0,
    val coverage: Double = 0.9,
)

/** One timed pass: the interpolated moments the track crossed the segment's start and end. */
data class SegmentMatch(val startMs: Long, val endMs: Long) {
    val seconds get() = (endMs - startMs) / 1000.0
}

private const val METERS_PER_DEGREE = 111_195.0

/** Flat x/y in meters around [lat0], good to well under a meter over a few tens of kilometers. */
private class Projection(private val lat0: Double, private val lon0: Double) {
    private val kx = METERS_PER_DEGREE * cos(Math.toRadians(lat0))

    fun x(lon: Double) = (lon - lon0) * kx
    fun y(lat: Double) = (lat - lat0) * METERS_PER_DEGREE
}

private data class Nearest(val distance: Double, val fraction: Double)

/** A point on the line and the unit direction the line runs there. [atEnd] puts the gate at [to]. */
private class Gate(from: Pair<Double, Double>, to: Pair<Double, Double>, atEnd: Boolean = false) {
    val x = if (atEnd) to.first else from.first
    val y = if (atEnd) to.second else from.second
    private val length = hypot(to.first - from.first, to.second - from.second).coerceAtLeast(1e-9)
    val ux = (to.first - from.first) / length
    val uy = (to.second - from.second) / length
}

/** Distance from (px, py) to the leg a→b, and how far along it the closest point is. */
private fun nearestOnLeg(px: Double, py: Double, ax: Double, ay: Double, bx: Double, by: Double): Nearest {
    val dx = bx - ax
    val dy = by - ay
    val lengthSquared = dx * dx + dy * dy
    val t = if (lengthSquared <= 1e-12) 0.0 else (((px - ax) * dx + (py - ay) * dy) / lengthSquared).coerceIn(0.0, 1.0)
    return Nearest(hypot(px - (ax + t * dx), py - (ay + t * dy)), t)
}

/**
 * Finds every pass along [segment] in [track], in order. A pass starts within the endpoint
 * tolerance of the segment's start, stays inside the corridor for most of the segment's sampled
 * points in the segment's direction, and ends within the tolerance of its end. Riding it the other
 * way never matches, and riding it twice gives two passes.
 */
fun matchSegment(
    segment: List<RouteCoordinate>,
    track: List<TimedPoint>,
    tolerance: SegmentTolerance = SegmentTolerance(),
): List<SegmentMatch> {
    if (segment.size < 2 || track.size < 2) return emptyList()
    val box = segmentBox(segment)!!.expanded(maxOf(tolerance.corridorMeters, tolerance.endpointMeters))
    val inBox = BooleanArray(track.size) { box.contains(track[it].lat, track[it].lon) }
    if (inBox.none { it }) return emptyList()

    val projection = Projection(segment.first().lat, segment.first().lon)
    val sx = DoubleArray(segment.size) { projection.x(segment[it].lon) }
    val sy = DoubleArray(segment.size) { projection.y(segment[it].lat) }
    val tx = DoubleArray(track.size) { projection.x(track[it].lon) }
    val ty = DoubleArray(track.size) { projection.y(track[it].lat) }

    // Distance along the track to each point; gaps add nothing, so a jump doesn't count as travel.
    val along = DoubleArray(track.size)
    for (i in 1 until track.size) {
        along[i] = along[i - 1] + if (track[i].connects) hypot(tx[i] - tx[i - 1], ty[i] - ty[i - 1]) else 0.0
    }
    var segmentLength = 0.0
    for (i in 1 until segment.size) segmentLength += hypot(sx[i] - sx[i - 1], sy[i] - sy[i - 1])
    if (segmentLength <= 0) return emptyList()
    val samples = sampleLine(sx, sy, segmentLength)

    fun near(px: Double, py: Double, leg: Int): Nearest =
        if (track[leg + 1].connects) nearestOnLeg(px, py, tx[leg], ty[leg], tx[leg + 1], ty[leg + 1])
        else Nearest(hypot(px - tx[leg], py - ty[leg]), 0.0)

    fun legInBox(leg: Int) = inBox[leg] || inBox[leg + 1]
    fun alongAt(leg: Int, fraction: Double) = along[leg] + fraction * (along[leg + 1] - along[leg])
    fun timeAt(leg: Int, fraction: Double) =
        track[leg].timeMs + (fraction * (track[leg + 1].timeMs - track[leg].timeMs)).roundToLong()

    val legs = track.size - 1
    // Gates across the line at its start and end, square to the way it runs. Crossing a gate
    // times far better than the closest fix, which sideways GPS noise drags back and forth.
    val startGate = Gate(samples[0], samples[1])
    val endGate = Gate(samples[samples.lastIndex - 1], samples.last(), atEnd = true)
    fun offset(gate: Gate, i: Int) = (tx[i] - gate.x) * gate.ux + (ty[i] - gate.y) * gate.uy

    /**
     * Every separate visit within [radius] of [gate], in order, as (leg, fraction): where it
     * crosses the gate (the last crossing when [lastCrossing], so waiting at the start line
     * doesn't count), or its closest point when it never quite crosses.
     */
    fun approaches(
        gate: Gate, from: Int, radius: Double, lastCrossing: Boolean,
        untilAlong: Double = Double.MAX_VALUE, accept: (Int, Nearest) -> Boolean = { _, _ -> true },
    ): Sequence<Pair<Int, Double>> = sequence {
        val run = mutableListOf<Pair<Int, Nearest>>()
        fun pick(): Pair<Int, Double> {
            // A crossing heads the segment's way; running along the gate line doesn't count.
            val crossings = run.filter { (leg, _) ->
                val a = offset(gate, leg)
                val b = offset(gate, leg + 1)
                track[leg + 1].connects && a < 0 && b >= 0 && b - a >= 0.5 * hypot(tx[leg + 1] - tx[leg], ty[leg + 1] - ty[leg])
            }
            val crossing = if (lastCrossing) crossings.lastOrNull() else crossings.firstOrNull()
            if (crossing != null) {
                val a = offset(gate, crossing.first)
                val b = offset(gate, crossing.first + 1)
                return crossing.first to (-a / (b - a)).coerceIn(0.0, 1.0)
            }
            val closest = run.minBy { it.second.distance }
            return closest.first to closest.second.fraction
        }
        for (leg in from until legs) {
            if (along[leg] > untilAlong) break
            val hit = if (legInBox(leg)) near(gate.x, gate.y, leg).takeIf { it.distance <= radius && accept(leg, it) } else null
            if (hit != null) {
                run += leg to hit
            } else if (run.isNotEmpty()) {
                yield(pick())
                run.clear()
            }
        }
        if (run.isNotEmpty()) yield(pick())
    }

    val minTravel = segmentLength * 0.5
    val maxTravel = segmentLength * 3 + 500
    val allowedMisses = samples.size - kotlin.math.ceil(samples.size * tolerance.coverage).toInt()
    val found = mutableListOf<Triple<Double, Double, SegmentMatch>>()

    for ((startLeg, startFraction) in approaches(startGate, 0, tolerance.endpointMeters, lastCrossing = true)) {
        val startAlong = alongAt(startLeg, startFraction)
        // The end must come after a fair share of the segment, so a loop's start isn't its finish.
        val (endLeg, endFraction) = approaches(endGate, startLeg, tolerance.endpointMeters, lastCrossing = false, startAlong + maxTravel) { leg, hit ->
            alongAt(leg, hit.fraction) - startAlong >= minTravel
        }.firstOrNull()?.takeIf { (leg, fraction) -> alongAt(leg, fraction) - startAlong in 0.0..maxTravel } ?: continue

        var cursor = startLeg
        var misses = 0
        for (k in samples.indices) {
            val (px, py) = samples[k]
            var hit = -1
            for (leg in cursor..endLeg) {
                if (near(px, py, leg).distance <= tolerance.corridorMeters) { hit = leg; break }
            }
            if (hit >= 0) cursor = hit else if (++misses > allowedMisses) break
        }
        if (misses > allowedMisses) continue

        val match = SegmentMatch(timeAt(startLeg, startFraction), timeAt(endLeg, endFraction))
        if (track[startLeg].timeMs <= 0 || match.endMs <= match.startMs) continue
        found += Triple(startAlong, alongAt(endLeg, endFraction), match)
    }

    // Two starts can lead to the same finish (a lap back to the start line, then the real pass):
    // overlapping passes keep the quicker one, which starts last.
    val passes = mutableListOf<Triple<Double, Double, SegmentMatch>>()
    for (candidate in found.sortedBy { it.first }) {
        val previous = passes.lastOrNull()
        if (previous != null && candidate.first < previous.second - 1.0) {
            if (candidate.third.seconds < previous.third.seconds) passes[passes.lastIndex] = candidate
        } else passes += candidate
    }
    return passes.map { it.third }
}

/** Points every few meters along the line, start and end included, none crowding the end. */
private fun sampleLine(x: DoubleArray, y: DoubleArray, length: Double): List<Pair<Double, Double>> {
    val spacing = maxOf(10.0, length / 300)
    val out = mutableListOf(x[0] to y[0])
    var next = spacing
    var travelled = 0.0
    for (i in 1 until x.size) {
        val leg = hypot(x[i] - x[i - 1], y[i] - y[i - 1])
        while (leg > 0 && next <= travelled + leg && next < length - spacing / 2) {
            val t = (next - travelled) / leg
            out += (x[i - 1] + t * (x[i] - x[i - 1])) to (y[i - 1] + t * (y[i] - y[i - 1]))
            next += spacing
        }
        travelled += leg
    }
    out += x.last() to y.last()
    return out
}

// ---- creating a segment from a recorded route -------------------------------------------------

/** Distance along [track] to each point, in meters. Gaps (unconnected points) add nothing. */
fun routeDistances(track: List<TimedPoint>): DoubleArray {
    val out = DoubleArray(track.size)
    for (i in 1 until track.size) {
        val a = track[i - 1]
        val b = track[i]
        out[i] = out[i - 1] + if (b.connects) haversine(a.lat, a.lon, b.lat, b.lon) else 0.0
    }
    return out
}

data class RouteSelection(
    val points: List<RouteCoordinate>,
    val distanceM: Double,
    val elevationGainM: Double?,
    /** End altitude minus start altitude, for the average grade. */
    val elevationDeltaM: Double?,
) {
    val start get() = points.first()
    val end get() = points.last()
    val longEnough get() = distanceM >= MIN_SEGMENT_METERS - 1e-6
}

/**
 * The stretch of [track] from [fromM] to [toM] meters along it, with interpolated ends, so the
 * picker's handles can sit between recorded points. [distances] is [routeDistances] of [track].
 */
fun selectRoute(track: List<TimedPoint>, distances: DoubleArray, fromM: Double, toM: Double): RouteSelection? {
    if (track.size < 2) return null
    val total = distances.last()
    val from = fromM.coerceIn(0.0, total)
    val to = toM.coerceIn(from, total)
    val first = pointAt(track, distances, from)
    val last = pointAt(track, distances, to)
    val inside = track.indices.filter { distances[it] > from && distances[it] < to }
    val coordinates = buildList {
        add(first.first)
        inside.forEach { add(RouteCoordinate(track[it].lat, track[it].lon)) }
        add(last.first)
    }
    val altitudes = listOfNotNull(first.second) + inside.mapNotNull { track[it].altitude } + listOfNotNull(last.second)
    val withAltitude = altitudes.size >= 2 && first.second != null && last.second != null
    return RouteSelection(
        coordinates,
        to - from,
        if (withAltitude) climb(altitudes) else null,
        if (withAltitude) last.second!! - first.second!! else null,
    )
}

private fun pointAt(track: List<TimedPoint>, distances: DoubleArray, meters: Double): Pair<RouteCoordinate, Double?> {
    val index = distances.indexOfFirst { it >= meters }.let { if (it < 0) track.lastIndex else it }
    if (index == 0) return RouteCoordinate(track[0].lat, track[0].lon) to track[0].altitude
    val a = track[index - 1]
    val b = track[index]
    val span = distances[index] - distances[index - 1]
    val t = if (span <= 0) 1.0 else ((meters - distances[index - 1]) / span).coerceIn(0.0, 1.0)
    val altitude = when {
        a.altitude != null && b.altitude != null -> a.altitude + t * (b.altitude - a.altitude)
        else -> if (t < 0.5) a.altitude ?: b.altitude else b.altitude ?: a.altitude
    }
    return RouteCoordinate(a.lat + t * (b.lat - a.lat), a.lon + t * (b.lon - a.lon)) to altitude
}

/** Total climb, ignoring wobbles under [deadband] meters so altitude noise doesn't add up. */
fun climb(altitudes: List<Double>, deadband: Double = 3.0): Double {
    var gain = 0.0
    var low = altitudes.firstOrNull() ?: return 0.0
    var high = low
    var climbing = false
    for (altitude in altitudes.drop(1)) {
        if (climbing) {
            if (altitude > high) {
                gain += altitude - high
                high = altitude
            } else if (high - altitude >= deadband) {
                climbing = false
                low = altitude
            }
        } else if (altitude - low >= deadband) {
            climbing = true
            gain += altitude - low
            high = altitude
        } else {
            low = minOf(low, altitude)
        }
    }
    return gain
}

/** Rise over run in percent, or null without altitude. */
fun averageGrade(elevationDeltaM: Double?, distanceM: Double): Double? =
    if (elevationDeltaM == null || distanceM <= 0) null else elevationDeltaM / distanceM * 100

// ---- leaderboard -------------------------------------------------------------------------------

data class EffortTime(val id: Long, val seconds: Double, val startAt: Long)

// Medal is shared with best efforts (BestEfforts.kt).
fun medalFor(rank: Int): Medal? = when (rank) {
    1 -> Medal.Gold
    2 -> Medal.Silver
    3 -> Medal.Bronze
    else -> null
}

/** Fastest first. A tie goes to whoever set it first, the way a record would. */
fun rankEfforts(efforts: List<EffortTime>): List<EffortTime> =
    efforts.sortedWith(compareBy<EffortTime> { it.seconds }.thenBy { it.startAt }.thenBy { it.id })

/** Effort id to its place on the leaderboard, 1 for the best. */
fun effortRanks(efforts: List<EffortTime>): Map<Long, Int> =
    rankEfforts(efforts).withIndex().associate { (index, effort) -> effort.id to index + 1 }

/**
 * Effort times oldest to newest, scaled so the fastest is 1 and the slowest 0, for the trend
 * chart: up means faster. A single time, or all equal, sits in the middle.
 */
fun effortTrend(efforts: List<EffortTime>): List<Float> {
    val ordered = efforts.sortedBy { it.startAt }
    val fastest = ordered.minOfOrNull { it.seconds } ?: return emptyList()
    val slowest = ordered.maxOf { it.seconds }
    val span = slowest - fastest
    return ordered.map { if (span <= 1e-9) 0.5f else ((slowest - it.seconds) / span).toFloat() }
}

/** Speed for rides, as "24.3 km/h" or "15.1 mi/h". */
fun formatSegmentSpeed(meters: Double, seconds: Double, miles: Boolean): String? {
    if (seconds <= 0 || meters <= 0) return null
    val perHour = fromMeters(meters, miles) / (seconds / 3600)
    return String.format(java.util.Locale.getDefault(), "%.1f %s/h", perHour, distanceUnit(miles))
}

/** Pace as m:ss per km or mi. */
fun formatSegmentPace(meters: Double, seconds: Double, miles: Boolean): String? {
    if (seconds <= 0 || meters <= 0) return null
    val perUnit = (seconds / fromMeters(meters, miles)).roundToLong()
    return "${perUnit / 60}:${"%02d".format(perUnit % 60)} /${distanceUnit(miles)}"
}

/** "+4.2%" or "-1.0%". */
fun formatGrade(percent: Double): String =
    String.format(java.util.Locale.getDefault(), "%+.1f%%", percent)
