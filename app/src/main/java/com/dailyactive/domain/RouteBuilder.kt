package com.dailyactive.domain

/*
 * A planned route: waypoints joined by straight lines, edited by tapping a map. Offline-first, so
 * there is no routing service: the line between two points is what gets followed.
 */

/** Undo reaches back this many edits; older ones drop off. */
const val ROUTE_HISTORY_LIMIT = 100

/** A route with more points than this can't be edited point by point on a phone. */
const val MAX_ROUTE_WAYPOINTS = 400

/** Two taps closer than this are the same place: a GPS can't tell them apart either. */
internal const val SAME_PLACE_METERS = 0.5

fun List<RouteCoordinate>.withWaypoint(point: RouteCoordinate): List<RouteCoordinate> =
    if (size >= MAX_ROUTE_WAYPOINTS || !point.usable) this else this + point

/** Puts [point] before [index], so inserting at 1 splits the first leg. */
fun List<RouteCoordinate>.insertWaypoint(index: Int, point: RouteCoordinate): List<RouteCoordinate> {
    if (size >= MAX_ROUTE_WAYPOINTS || !point.usable || index !in 0..size) return this
    return toMutableList().apply { add(index, point) }
}

/** Moving a loop's start moves its end with it, so the loop stays closed. */
fun List<RouteCoordinate>.moveWaypoint(index: Int, point: RouteCoordinate): List<RouteCoordinate> {
    if (index !in indices || !point.usable) return this
    val loop = isLoop()
    return toMutableList().apply {
        set(index, point)
        if (loop && index == 0) set(lastIndex, point)
        if (loop && index == lastIndex) set(0, point)
    }
}

/** Removing a loop's start makes the next point the start, and the loop still closes there. */
fun List<RouteCoordinate>.deleteWaypoint(index: Int): List<RouteCoordinate> {
    if (index !in indices) return this
    if (isLoop() && (index == 0 || index == lastIndex)) {
        val open = subList(1, lastIndex).toList()
        return if (open.size >= 2) open.closeLoop() else open
    }
    return filterIndexed { i, _ -> i != index }
}

fun List<RouteCoordinate>.isLoop(): Boolean =
    size >= 3 && haversine(first().lat, first().lon, last().lat, last().lon) <= SAME_PLACE_METERS

/** Joins the end back to the start. A route already back home is left as it is. */
fun List<RouteCoordinate>.closeLoop(): List<RouteCoordinate> {
    if (size < 2 || haversine(first().lat, first().lon, last().lat, last().lon) <= SAME_PLACE_METERS) return this
    // The closing point may go one past the limit: refusing the loop would be the bigger surprise.
    return this + first()
}

/** Walks the same way home: A B C becomes A B C B A. */
fun List<RouteCoordinate>.outAndBack(): List<RouteCoordinate> {
    if (size < 2 || size * 2 - 1 > MAX_ROUTE_WAYPOINTS) return this
    return this + reversed().drop(1)
}

fun routeLength(points: List<RouteCoordinate>): Double =
    points.zipWithNext { a, b -> haversine(a.lat, a.lon, b.lat, b.lon) }.sum()

/**
 * The saved trail's vertices: one connected section, without points that repeat the one before
 * (a double tap, or the turn of an out-and-back), which would be zero-length legs.
 */
fun plannedVertices(points: List<RouteCoordinate>): List<RouteVertex> {
    val kept = mutableListOf<RouteCoordinate>()
    for (point in points) {
        if (!point.usable) continue
        val last = kept.lastOrNull()
        if (last == null || haversine(last.lat, last.lon, point.lat, point.lon) > SAME_PLACE_METERS) kept += point
    }
    return kept.mapIndexed { index, point -> RouteVertex(point, index > 0) }
}

/**
 * Waypoints to edit a saved trail with. A trail planned here comes back point for point; a
 * long one is simplified until it fits under [MAX_ROUTE_WAYPOINTS].
 */
fun waypointsOf(route: List<RouteVertex>): List<RouteCoordinate> {
    val points = route.map { it.coordinate }.filter { it.usable }
    if (points.size <= MAX_ROUTE_WAYPOINTS) return points
    var tolerance = 2.0
    var simplified = points
    while (simplified.size > MAX_ROUTE_WAYPOINTS && tolerance < 5_000) {
        simplified = simplifyRoute(points, tolerance)
        tolerance *= 2
    }
    return simplified.take(MAX_ROUTE_WAYPOINTS)
}

/** Screen position of a waypoint, in pixels. */
data class ScreenPoint(val x: Double, val y: Double)

/** The waypoint under a finger at [touch], nearest first, or null when none is within [radius]. */
fun waypointAt(points: List<ScreenPoint>, touch: ScreenPoint, radius: Double): Int? =
    points.indices
        .map { it to kotlin.math.hypot(points[it].x - touch.x, points[it].y - touch.y) }
        .filter { it.second <= radius }
        .minByOrNull { it.second }?.first

/**
 * The leg under a finger, as the index a new point would be inserted at (1 splits the first
 * leg), or null when the touch is not within [radius] of any leg.
 */
fun legAt(points: List<ScreenPoint>, touch: ScreenPoint, radius: Double): Int? {
    var best: Int? = null
    var bestDistance = radius
    for (index in 1..points.lastIndex) {
        val distance = distanceToSegment(touch, points[index - 1], points[index])
        if (distance <= bestDistance) {
            bestDistance = distance
            best = index
        }
    }
    return best
}

private fun distanceToSegment(p: ScreenPoint, a: ScreenPoint, b: ScreenPoint): Double {
    val dx = b.x - a.x
    val dy = b.y - a.y
    val lengthSquared = dx * dx + dy * dy
    val t = if (lengthSquared == 0.0) 0.0 else (((p.x - a.x) * dx + (p.y - a.y) * dy) / lengthSquared).coerceIn(0.0, 1.0)
    return kotlin.math.hypot(p.x - (a.x + t * dx), p.y - (a.y + t * dy))
}

/**
 * Undo and redo over whole waypoint lists. A drag shows every step with [preview] and becomes
 * one undo step with [settle], so undo jumps back to where the point was picked up.
 */
class RouteHistory private constructor(
    val present: List<RouteCoordinate>,
    private val past: List<List<RouteCoordinate>>,
    private val future: List<List<RouteCoordinate>>,
) {
    constructor(start: List<RouteCoordinate> = emptyList()) : this(start, emptyList(), emptyList())

    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()

    fun commit(next: List<RouteCoordinate>): RouteHistory =
        if (next == present) this else RouteHistory(next, (past + listOf(present)).takeLast(ROUTE_HISTORY_LIMIT), emptyList())

    /** Shows [next] without recording it, for a waypoint being dragged. */
    fun preview(next: List<RouteCoordinate>): RouteHistory = RouteHistory(next, past, future)

    /** Records everything since [before] (the list when the drag began) as one step. */
    fun settle(before: List<RouteCoordinate>): RouteHistory =
        if (before == present) this else RouteHistory(present, (past + listOf(before)).takeLast(ROUTE_HISTORY_LIMIT), emptyList())

    fun undo(): RouteHistory =
        if (past.isEmpty()) this else RouteHistory(past.last(), past.dropLast(1), listOf(present) + future)

    fun redo(): RouteHistory =
        if (future.isEmpty()) this else RouteHistory(future.first(), past + listOf(present), future.drop(1))
}
