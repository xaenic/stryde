package com.dailyactive.domain

import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asinh
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.sinh
import kotlin.math.tan

@Serializable
data class RouteCoordinate(val lat: Double, val lon: Double) {
    val usable get() = lat in -90.0..90.0 && lon in -180.0..180.0
}

@Serializable
data class RouteVertex(val coordinate: RouteCoordinate, val connects: Boolean)

private const val MERCATOR_LIMIT = 85.05112878
private const val METERS_PER_DEGREE = 111_195.0

internal fun wrapLongitude(lon: Double): Double = ((lon + 180) % 360 + 360) % 360 - 180

private fun mercatorY(lat: Double): Double =
    (1 - asinh(tan(Math.toRadians(lat.coerceIn(-MERCATOR_LIMIT, MERCATOR_LIMIT)))) / PI) / 2

data class RouteBounds(val west: Double, val east: Double, val north: Double, val south: Double) {
    fun fit(width: Int, height: Int, padding: Int, tileSize: Int, maxZoom: Double): RouteCamera {
        val top = mercatorY(north)
        val bottom = mercatorY(south)
        val xScale = (width - 2 * padding).coerceAtLeast(1) / tileSize.toDouble()
        val yScale = (height - 2 * padding).coerceAtLeast(1) / tileSize.toDouble()
        val zoom = minOf(log2(xScale / ((east - west) / 360)), log2(yScale / (bottom - top)), maxZoom)
        val latitude = Math.toDegrees(atan(sinh(PI * (1 - top - bottom))))
        return RouteCamera(RouteCoordinate(latitude, wrapLongitude((west + east) / 2)), zoom.coerceAtLeast(0.0))
    }
}

data class RouteCamera(val center: RouteCoordinate, val zoom: Double)

fun routeBounds(points: Iterable<RouteCoordinate>): RouteBounds? {
    val coordinates = points.filter { it.usable }
    if (coordinates.isEmpty()) return null
    val longitudes = coordinates.map { wrapLongitude(it.lon) }.sorted()
    // The shortest longitude interval excludes the largest gap on the circle.
    var largestGap = longitudes.first() + 360 - longitudes.last()
    var west = longitudes.first()
    var east = longitudes.last()
    for (index in 1..longitudes.lastIndex) {
        val gap = longitudes[index] - longitudes[index - 1]
        if (gap > largestGap) {
            largestGap = gap
            west = longitudes[index]
            east = longitudes[index - 1] + 360
        }
    }
    return RouteBounds(west, east, coordinates.maxOf { it.lat }, coordinates.minOf { it.lat })
}

data class RouteTile(val zoom: Int, val x: Int, val y: Int)

fun RouteBounds.offlineTiles(maxZoom: Int, limit: Int): List<RouteTile>? {
    val tiles = mutableListOf<RouteTile>()
    for (zoom in 0..maxZoom) {
        val count = 2.0.pow(zoom).toInt()
        val firstX = floor((west + 180) / 360 * count).toInt()
        val lastX = minOf(firstX + count - 1, floor((east + 180) / 360 * count).toInt())
        val firstY = floor(mercatorY(north) * count).toInt().coerceIn(0, count - 1)
        val lastY = floor(mercatorY(south) * count).toInt().coerceIn(0, count - 1)
        if ((lastX - firstX + 1L) * (lastY - firstY + 1L) > limit - tiles.size) return null
        for (x in firstX..lastX) for (y in firstY..lastY) {
            tiles += RouteTile(zoom, Math.floorMod(x, count), y)
        }
    }
    return tiles
}

fun routeSections(vertices: List<RouteVertex>): List<List<RouteCoordinate>> {
    val sections = mutableListOf<MutableList<RouteCoordinate>>()
    for (vertex in vertices) {
        if (sections.isEmpty() || !vertex.connects) sections.add(mutableListOf())
        sections.last().add(vertex.coordinate)
    }
    return sections
}

private data class SegmentProjection(val fraction: Double, val offsetM: Double)

private fun project(point: RouteCoordinate, start: RouteCoordinate, end: RouteCoordinate): SegmentProjection {
    val longitudeScale = cos(Math.toRadians(start.lat)) * METERS_PER_DEGREE
    val endX = wrapLongitude(end.lon - start.lon) * longitudeScale
    val endY = (end.lat - start.lat) * METERS_PER_DEGREE
    val x = wrapLongitude(point.lon - start.lon) * longitudeScale
    val y = (point.lat - start.lat) * METERS_PER_DEGREE
    val lengthSquared = endX * endX + endY * endY
    val fraction = if (lengthSquared == 0.0) 0.0 else ((x * endX + y * endY) / lengthSquared).coerceIn(0.0, 1.0)
    return SegmentProjection(fraction, hypot(x - fraction * endX, y - fraction * endY))
}

/** Iterative Ramer–Douglas–Peucker keeps the ends of each connected section. */
fun simplifyRoute(points: List<RouteCoordinate>, toleranceM: Double): List<RouteCoordinate> {
    if (points.size < 3 || toleranceM <= 0) return points
    val retained = BooleanArray(points.size)
    retained[0] = true
    retained[points.lastIndex] = true
    val stack = ArrayDeque<IntRange>()
    stack.addLast(points.indices)
    while (stack.isNotEmpty()) {
        val (start, end) = stack.removeLast().let { it.first to it.last }
        var furthest = start
        var maxOffset = toleranceM
        for (index in start + 1 until end) {
            val offset = project(points[index], points[start], points[end]).offsetM
            if (offset > maxOffset) {
                maxOffset = offset
                furthest = index
            }
        }
        if (furthest != start) {
            retained[furthest] = true
            stack.addLast(start..furthest)
            stack.addLast(furthest..end)
        }
    }
    return points.filterIndexed { index, _ -> retained[index] }
}

data class TrailProgress(val meters: Double, val offRoute: Boolean = false)

class TrailMatcher(sections: List<List<RouteCoordinate>>) {
    private data class Segment(
        val start: RouteCoordinate,
        val end: RouteCoordinate,
        val atM: Double,
        val lengthM: Double,
    )

    private var total = 0.0
    private val segments = sections.flatMap { section ->
        section.zipWithNext { a, b ->
            val length = haversine(a.lat, a.lon, b.lat, b.lon)
            Segment(a, b, total, length).also { total += length }
        }
    }.filter { it.lengthM > 0 }
    val lengthM get() = total

    fun match(position: RouteCoordinate, previous: TrailProgress?, traveledM: Double): TrailProgress {
        val prior = previous?.meters ?: 0.0
        var bestOffset = 40.0
        var along: Double? = null
        val expected = prior + traveledM
        // At intersections prefer the nearby section of the trail over a distant crossing.
        val reach = maxOf(75.0, traveledM * 2 + 35.0)
        for (segment in segments) {
            if (previous != null && segment.atM + segment.lengthM < prior - reach) continue
            if (previous != null && segment.atM > prior + reach) break
            val projection = project(position, segment.start, segment.end)
            val candidate = segment.atM + projection.fraction * segment.lengthM
            if (previous != null && abs(candidate - prior) > reach) continue
            val current = along
            val meaningfullyCloser = projection.offsetM < bestOffset - 8.0
            val plausibleContinuation = previous != null && current != null &&
                abs(projection.offsetM - bestOffset) <= 8.0 && abs(candidate - expected) < abs(current - expected)
            if (projection.offsetM < 40.0 && (current == null || meaningfullyCloser || plausibleContinuation)) {
                bestOffset = projection.offsetM
                along = candidate
            }
        }
        return along?.let { TrailProgress(it) } ?: TrailProgress(prior, offRoute = true)
    }
}
