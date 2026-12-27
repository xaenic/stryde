package com.dailyactive.domain

import kotlin.math.cos
import kotlin.math.abs

/*
 * Matched activities: past GPS sessions over the same route as this one (same start, same finish,
 * about the same distance and a route that stays close). Cheap checks run on a summary of every
 * route first; only the few survivors have their full tracks compared.
 */

const val MATCH_END_RADIUS_M = 150.0
const val MATCH_DISTANCE_TOLERANCE = 0.10
const val MATCH_ROUTE_SAMPLES = 50
const val MATCH_MEAN_DISTANCE_M = 60.0

/** Most routes compared in full for one session, so a long history stays quick. */
const val MATCH_MAX_CANDIDATES = 120

/** What the prefilter needs about one recorded route: its ends, its box and its length. */
data class RouteSummary(
    val sessionId: Long,
    val typeId: String,
    val distanceM: Double,
    val start: RouteCoordinate,
    val end: RouteCoordinate,
    val bounds: RouteBounds,
)

/** Summary of an ordered route, or null when it has fewer than two points or no length. */
fun routeSummary(sessionId: Long, typeId: String, distanceM: Double, points: List<RouteCoordinate>): RouteSummary? {
    if (points.size < 2 || !distanceM.isFinite() || distanceM <= 0) return null
    val bounds = routeBounds(points) ?: return null
    return RouteSummary(sessionId, typeId, distanceM, points.first(), points.last(), bounds)
}

private fun distanceClose(a: Double, b: Double): Boolean =
    abs(a - b) <= MATCH_DISTANCE_TOLERANCE * maxOf(a, b)

/** Boxes overlap once [a] is grown by [marginM] on every side. */
private fun boxesOverlap(a: RouteBounds, b: RouteBounds, marginM: Double): Boolean {
    val latMargin = marginM / 111_320.0
    val midLat = Math.toRadians((a.north + a.south) / 2)
    val lonMargin = marginM / (111_320.0 * cos(midLat).coerceAtLeast(0.01))
    return a.south - latMargin <= b.north && b.south <= a.north + latMargin &&
        a.west - lonMargin <= b.east && b.west <= a.east + lonMargin
}

/**
 * The cheap part of matching: same type, length within 10%, overlapping boxes, and both ends
 * within [MATCH_END_RADIUS_M]. Sorted by how close the starts are and capped at [limit].
 */
fun matchCandidates(target: RouteSummary, others: List<RouteSummary>, limit: Int = MATCH_MAX_CANDIDATES): List<RouteSummary> =
    others.asSequence()
        .filter { it.sessionId != target.sessionId && it.typeId == target.typeId }
        .filter { distanceClose(it.distanceM, target.distanceM) }
        .filter { boxesOverlap(target.bounds, it.bounds, MATCH_END_RADIUS_M) }
        .map { it to haversine(target.start.lat, target.start.lon, it.start.lat, it.start.lon) }
        .filter { (other, startGap) ->
            startGap <= MATCH_END_RADIUS_M &&
                haversine(target.end.lat, target.end.lon, other.end.lat, other.end.lon) <= MATCH_END_RADIUS_M
        }
        .sortedBy { it.second }
        .take(limit)
        .map { it.first }
        .toList()

/** [count] points spaced evenly by distance along [points]; the first and last are kept. */
fun resampleRoute(points: List<RouteCoordinate>, count: Int = MATCH_ROUTE_SAMPLES): List<RouteCoordinate> {
    if (points.size < 2 || count < 2) return points.take(count.coerceAtLeast(0))
    val cumulative = DoubleArray(points.size)
    for (i in 1 until points.size) {
        cumulative[i] = cumulative[i - 1] + haversine(points[i - 1].lat, points[i - 1].lon, points[i].lat, points[i].lon)
    }
    val total = cumulative.last()
    if (total <= 0) return List(count) { points.first() }
    val out = ArrayList<RouteCoordinate>(count)
    var segment = 1
    for (k in 0 until count) {
        val at = total * k / (count - 1)
        while (segment < points.lastIndex && cumulative[segment] < at) segment++
        val from = cumulative[segment - 1]
        val span = cumulative[segment] - from
        val t = if (span > 0) ((at - from) / span).coerceIn(0.0, 1.0) else 0.0
        val a = points[segment - 1]
        val b = points[segment]
        out += RouteCoordinate(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t)
    }
    return out
}

/** Mean distance from each point of [a] to the nearest point of [b]. */
fun meanNearestDistance(a: List<RouteCoordinate>, b: List<RouteCoordinate>): Double {
    if (a.isEmpty() || b.isEmpty()) return Double.POSITIVE_INFINITY
    return a.sumOf { p -> b.minOf { q -> haversine(p.lat, p.lon, q.lat, q.lon) } } / a.size
}

/**
 * Two resampled routes follow the same line when, both ways round, points sit on average within
 * [MATCH_MEAN_DISTANCE_M] of the other route. Checking both ways stops a short out-and-back from
 * matching a loop that merely contains it.
 */
fun routesSimilar(a: List<RouteCoordinate>, b: List<RouteCoordinate>): Boolean =
    meanNearestDistance(a, b) <= MATCH_MEAN_DISTANCE_M && meanNearestDistance(b, a) <= MATCH_MEAN_DISTANCE_M

/**
 * The ids among [candidates] (already through [matchCandidates]) whose routes follow [target]'s.
 * [route] gives a candidate's ordered points; it's only called for candidates.
 */
fun matchingRoutes(
    target: List<RouteCoordinate>,
    candidates: List<RouteSummary>,
    route: (Long) -> List<RouteCoordinate>,
): List<Long> {
    val mine = resampleRoute(target)
    if (mine.size < 2) return emptyList()
    return candidates.filter { routesSimilar(mine, resampleRoute(route(it.sessionId))) }.map { it.sessionId }
}

/** One session in a matched set, with what's needed to rank and chart it. */
data class MatchedEffort(val sessionId: Long, val startAt: Long, val durationSec: Int, val distanceM: Double) {
    /** Meters per second, or 0 without time. */
    val speed get() = if (durationSec > 0) distanceM / durationSec else 0.0
}

/**
 * Fastest first. Walks and runs over the same route compare by time; rides compare by average
 * speed, the figure a rider reads. Ties go to the earlier session.
 */
fun rankEfforts(efforts: List<MatchedEffort>, bySpeed: Boolean): List<MatchedEffort> =
    if (bySpeed) efforts.sortedWith(compareByDescending<MatchedEffort> { it.speed }.thenBy { it.startAt })
    else efforts.sortedWith(compareBy<MatchedEffort> { it.durationSec }.thenBy { it.startAt })

/** "3rd fastest of 7": this session's 1-based place among [efforts], or null when it isn't there. */
data class MatchRank(val place: Int, val of: Int)

fun matchRank(efforts: List<MatchedEffort>, sessionId: Long, bySpeed: Boolean): MatchRank? {
    val ranked = rankEfforts(efforts, bySpeed)
    val index = ranked.indexOfFirst { it.sessionId == sessionId }
    return if (index < 0) null else MatchRank(index + 1, ranked.size)
}

/**
 * How [other] compares with [reference]: seconds (positive = slower) for time, or m/s
 * (positive = faster) for speed. [faster] says which colour it earns.
 */
data class MatchDelta(val value: Double, val faster: Boolean, val same: Boolean)

fun matchDelta(other: MatchedEffort, reference: MatchedEffort, bySpeed: Boolean): MatchDelta =
    if (bySpeed) {
        val diff = other.speed - reference.speed
        MatchDelta(diff, faster = diff > 0, same = abs(diff) < 0.014) // under 0.05 km/h
    } else {
        val diff = (other.durationSec - reference.durationSec).toDouble()
        MatchDelta(diff, faster = diff < 0, same = diff == 0.0)
    }

/** English ordinal suffix for [n]: 1st, 2nd, 3rd, 4th, 11th, 12th, 13th, 21st. */
fun englishOrdinal(n: Int): String {
    val suffix = if (n % 100 in 11..13) "th" else when (n % 10) {
        1 -> "st"
        2 -> "nd"
        3 -> "rd"
        else -> "th"
    }
    return "$n$suffix"
}

/** A stopwatch reading for comparing efforts: 25:03 or 1:02:03. */
fun formatElapsed(seconds: Int): String {
    val s = seconds.coerceAtLeast(0)
    val h = s / 3600
    val m = s % 3600 / 60
    val rest = s % 60
    return if (h > 0) "$h:${"%02d".format(m)}:${"%02d".format(rest)}" else "$m:${"%02d".format(rest)}"
}

/** A signed time difference: +0:53 when slower, −1:05 when faster, ±0:00 when level. */
fun formatTimeDelta(seconds: Int): String = when {
    seconds > 0 -> "+${formatElapsed(seconds)}"
    seconds < 0 -> "−${formatElapsed(-seconds)}"
    else -> "±${formatElapsed(0)}"
}

/** A signed speed difference in km/h or mph, e.g. +1.2 km/h. */
fun formatSpeedDelta(metersPerSecond: Double, miles: Boolean): String {
    val value = fromMeters(metersPerSecond * 3600, miles)
    val sign = when {
        value >= 0.05 -> "+"
        value <= -0.05 -> "−"
        else -> "±"
    }
    return "$sign${String.format(java.util.Locale.getDefault(), "%.1f", abs(value))} ${distanceUnit(miles)}/h"
}
