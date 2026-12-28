package com.dailyactive.domain

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt

/*
 * Racing your past self: a past GPS session becomes a "ghost" that moves along its own route at its
 * own pace. While recording, the live position is projected onto that route to get the distance
 * covered, and the elapsed time is compared with the ghost's time at that same distance.
 */

/** Beyond this from the ghost's route the comparison stops and says "Off route". */
const val GHOST_ROUTE_RADIUS_M = 40.0

/** The first lock onto the route must be this close to its start, so a race never begins halfway. */
const val GHOST_START_WINDOW_M = 250.0

/** Within this of the ghost's finish, the race is over. */
const val GHOST_FINISH_M = 25.0

/** Misses in a row (about a second each) before a race shows "Off route", so one bad fix doesn't. */
const val GHOST_OFF_ROUTE_MISSES = 3

/** Misses in a row after which the whole rest of the route is searched, to rejoin after a detour. */
const val GHOST_WIDE_SEARCH_MISSES = 10

/** Backward slack along the route, for GPS jitter at a standstill. */
private const val GHOST_BACK_SLACK_M = 30.0

/** One recorded point of the ghost's session: where it was and the moving time of the leg into it. */
data class GhostSample(val lat: Double, val lon: Double, val legSeconds: Double)

/** A point on the ghost's route: [atM] along it and [atSec] into the race. Both never decrease. */
data class GhostPoint(val lat: Double, val lon: Double, val atM: Double, val atSec: Double) {
    val coordinate get() = RouteCoordinate(lat, lon)
}

class GhostRoute(val points: List<GhostPoint>) {
    init { require(points.size >= 2) }

    val lengthM get() = points.last().atM
    val totalSec get() = points.last().atSec
    val start get() = points.first().coordinate
    val bounds: RouteBounds = routeBounds(points.map { it.coordinate })!!

    /** The ghost's time at [meters] along its route, interpolated between its points. */
    fun timeAt(meters: Double): Double {
        if (meters <= 0) return 0.0
        if (meters >= lengthM) return totalSec
        val i = firstIndex { it.atM >= meters }
        val a = points[i - 1]
        val b = points[i]
        val span = b.atM - a.atM
        val t = if (span > 0) (meters - a.atM) / span else 1.0
        return a.atSec + (b.atSec - a.atSec) * t
    }

    /** Where the ghost is [seconds] into the race; it waits at the finish once it's there. */
    fun positionAt(seconds: Double): RouteCoordinate {
        if (seconds <= 0) return start
        if (seconds >= totalSec) return points.last().coordinate
        val i = firstIndex { it.atSec >= seconds }
        val a = points[i - 1]
        val b = points[i]
        val span = b.atSec - a.atSec
        val t = if (span > 0) (seconds - a.atSec) / span else 1.0
        return RouteCoordinate(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t)
    }

    /** First index from 1 whose point satisfies [reached]; the axes are sorted, so binary search. */
    private inline fun firstIndex(reached: (GhostPoint) -> Boolean): Int {
        var low = 1
        var high = points.lastIndex
        while (low < high) {
            val mid = (low + high) / 2
            if (reached(points[mid])) high = mid else low = mid + 1
        }
        return low
    }

    companion object {
        /**
         * The ghost from a session's recorded points. Time runs on the legs' moving seconds,
         * stretched to [durationSec] when that's longer (the clock also ran during slow stretches
         * the legs don't count), so the ghost finishes in the time the session shows. Points
         * under a metre apart merge. Null without two distinct points or any time.
         */
        fun of(samples: List<GhostSample>, durationSec: Int? = null): GhostRoute? {
            val usable = samples.filter { RouteCoordinate(it.lat, it.lon).usable }
            if (usable.size < 2) return null
            val out = ArrayList<GhostPoint>(usable.size)
            var meters = 0.0
            var seconds = 0.0
            for (sample in usable) {
                val legSeconds = sample.legSeconds.takeIf { it.isFinite() && it > 0 } ?: 0.0
                seconds += legSeconds
                val last = out.lastOrNull()
                if (last == null) {
                    out += GhostPoint(sample.lat, sample.lon, 0.0, 0.0)
                    continue
                }
                val step = haversine(last.lat, last.lon, sample.lat, sample.lon)
                if (step < 1.0) {
                    out[out.lastIndex] = last.copy(atSec = seconds)
                    continue
                }
                meters += step
                out += GhostPoint(sample.lat, sample.lon, meters, seconds)
            }
            if (out.size < 2 || seconds <= 0 || meters <= 0) return null
            val scale = durationSec?.takeIf { it > seconds }?.let { (it / seconds).coerceAtMost(3.0) } ?: 1.0
            return GhostRoute(if (scale == 1.0) out else out.map { it.copy(atSec = it.atSec * scale) })
        }
    }
}

enum class GhostStatus {
    /** Recording, but not yet at the start of the ghost's route. */
    WAITING,
    RACING,
    OFF_ROUTE,
    PAUSED,
    FINISHED,
}

/**
 * One comparison. [deltaSec] is positive when behind the ghost and negative when ahead; it's the
 * last known gap while paused or off route, and null before the race starts. [ghost] is where the
 * ghost is at the current elapsed time, null before the start.
 */
data class GhostReading(
    val status: GhostStatus,
    val deltaSec: Int? = null,
    val alongM: Double = 0.0,
    val ghost: RouteCoordinate? = null,
) {
    val ahead get() = deltaSec != null && deltaSec < 0
}

/**
 * Follows one recording along [route]. Call [update] about once a second with the live position,
 * the distance recorded so far and the elapsed (running) time. It keeps how far along the route
 * the recording is, so on a loop or an out-and-back the pass that's due wins over the other one.
 *
 * The race clock starts when the recording first reaches the route's start, so walking to the
 * trailhead doesn't count against you; [lockOffsetSec] is that moment, to keep across a restart.
 */
class GhostTracker(private val route: GhostRoute) {
    private data class Segment(val start: GhostPoint, val end: GhostPoint)

    private val segments = route.points.zipWithNext(::Segment).filter { it.end.atM > it.start.atM }
    private val box = route.bounds.grow(GHOST_ROUTE_RADIUS_M)
    private var along: Double? = null
    private var matchedAtMeters = 0.0
    private var misses = 0
    private var delta: Int? = null
    private var finished = false

    /** Elapsed seconds that aren't part of the race (before reaching the start); null until then. */
    var lockOffsetSec: Double? = null
        private set

    val started get() = along != null

    /**
     * Picks a race back up after the app restarted mid-recording. Where along the route isn't
     * known, so the next fixes search all of it, guided by the distance recorded so far.
     */
    fun restore(offsetSec: Double) {
        if (!offsetSec.isFinite()) return
        lockOffsetSec = offsetSec
        along = 0.0
        matchedAtMeters = 0.0
        misses = GHOST_WIDE_SEARCH_MISSES
    }

    fun update(position: RouteCoordinate?, meters: Double, elapsedSec: Double, paused: Boolean): GhostReading {
        val prior = along
        val raceSec = elapsedSec - (lockOffsetSec ?: 0.0)
        val ghost = if (prior != null) route.positionAt(raceSec) else null
        if (finished) return GhostReading(GhostStatus.FINISHED, delta, route.lengthM, route.points.last().coordinate)
        if (paused) return GhostReading(if (prior == null) GhostStatus.WAITING else GhostStatus.PAUSED, delta, prior ?: 0.0, ghost)
        val wide = misses >= GHOST_WIDE_SEARCH_MISSES
        val match = position?.takeIf { it.usable && box.contains(it) }
            ?.let { match(it, prior, (meters - matchedAtMeters).coerceAtLeast(0.0), wide) }
        if (match == null) {
            if (prior == null) return GhostReading(GhostStatus.WAITING)
            misses++
            val status = if (misses >= GHOST_OFF_ROUTE_MISSES) GhostStatus.OFF_ROUTE else GhostStatus.RACING
            return GhostReading(status, delta, prior, ghost)
        }
        misses = 0
        if (prior == null) lockOffsetSec = elapsedSec - route.timeAt(match)
        // Never step back: standing still with a wandering fix shouldn't make the gap flicker.
        val next = if (prior == null) match else maxOf(prior, match)
        along = next
        matchedAtMeters = meters
        val sinceLock = elapsedSec - (lockOffsetSec ?: 0.0)
        val gap = (sinceLock - route.timeAt(next)).roundToInt()
        delta = gap
        if (next >= route.lengthM - GHOST_FINISH_M) {
            finished = true
            return GhostReading(GhostStatus.FINISHED, gap, route.lengthM, route.points.last().coordinate)
        }
        return GhostReading(GhostStatus.RACING, gap, next, route.positionAt(sinceLock))
    }

    /** Distance along the route for [position], or null when it isn't on the part that's due. */
    private fun match(position: RouteCoordinate, prior: Double?, traveledM: Double, wide: Boolean): Double? {
        val expected = (prior ?: 0.0) + traveledM
        val reach = maxOf(75.0, traveledM * 2 + 35.0)
        val from = if (prior == null) 0.0 else prior - GHOST_BACK_SLACK_M
        // After a long detour (or a restart) the rest of the route is searched, nearest the expected spot.
        val to = when {
            prior == null -> GHOST_START_WINDOW_M
            wide -> route.lengthM
            else -> prior + reach
        }
        var best: Double? = null
        var bestScore = Double.MAX_VALUE
        for (segment in segments) {
            if (segment.end.atM < from) continue
            if (segment.start.atM > to) break
            val (fraction, offset) = projectOnto(position, segment.start, segment.end)
            if (offset > GHOST_ROUTE_RADIUS_M) continue
            val candidate = segment.start.atM + fraction * (segment.end.atM - segment.start.atM)
            if (candidate < from || candidate > to) continue
            // Near the line first, then the spot that fits how far the recording has gone.
            val score = offset + 0.25 * abs(candidate - expected)
            if (score < bestScore) {
                bestScore = score
                best = candidate
            }
        }
        return best
    }
}

private fun RouteBounds.grow(meters: Double): RouteBounds {
    val lat = meters / 111_320.0
    val lon = meters / (111_320.0 * cos(Math.toRadians((north + south) / 2)).coerceAtLeast(0.01))
    return RouteBounds(west - lon, east + lon, north + lat, south - lat)
}

private fun RouteBounds.contains(point: RouteCoordinate): Boolean {
    if (point.lat < south || point.lat > north) return false
    val lon = wrapLongitude(point.lon)
    return (lon in west..east) || (lon + 360 in west..east)
}

/** Fraction along a→b of the nearest point to [p], and how far [p] is from it, in metres. */
private fun projectOnto(p: RouteCoordinate, a: GhostPoint, b: GhostPoint): Pair<Double, Double> {
    val scale = cos(Math.toRadians(a.lat)) * 111_195.0
    val bx = wrapLongitude(b.lon - a.lon) * scale
    val by = (b.lat - a.lat) * 111_195.0
    val px = wrapLongitude(p.lon - a.lon) * scale
    val py = (p.lat - a.lat) * 111_195.0
    val lengthSquared = bx * bx + by * by
    val t = if (lengthSquared == 0.0) 0.0 else ((px * bx + py * by) / lengthSquared).coerceIn(0.0, 1.0)
    val dx = px - t * bx
    val dy = py - t * by
    return t to kotlin.math.sqrt(dx * dx + dy * dy)
}

/* Picking the opponent. */

/** A past session that could be raced: its time, its start and its route resampled for matching. */
data class GhostCandidate(
    val sessionId: Long,
    val typeId: String,
    val startAt: Long,
    val durationSec: Int,
    val distanceM: Double,
    val start: RouteCoordinate,
    val route: List<RouteCoordinate>,
)

/** Quickest first; a tie goes to the earlier session, the one that set the time. */
private val fastest = compareBy<GhostCandidate> { it.durationSec }.thenBy { it.startAt }

private fun GhostCandidate.raceable(typeId: String) =
    this.typeId == typeId && durationSec > 0 && route.size >= 2

/**
 * The fastest past session of [typeId] over a saved trail: it starts near the trail's start and
 * follows the trail's line (checked both ways, as matched activities are).
 */
fun fastestOnTrail(trail: List<RouteCoordinate>, typeId: String, candidates: List<GhostCandidate>): GhostCandidate? {
    val line = resampleRoute(trail)
    if (line.size < 2) return null
    val start = line.first()
    return candidates.asSequence()
        .filter { it.raceable(typeId) }
        .filter { haversine(start.lat, start.lon, it.start.lat, it.start.lon) <= MATCH_END_RADIUS_M }
        .filter { routesSimilar(line, it.route) }
        .sortedWith(fastest)
        .firstOrNull()
}

/**
 * What to offer when a recording starts at [here] with no opponent: past sessions of [typeId]
 * that started near here are grouped into routes, the route done most often wins (a tie goes to
 * the one done most recently), and its fastest session is the opponent.
 */
fun nearbyOpponent(here: RouteCoordinate, typeId: String, candidates: List<GhostCandidate>): GhostCandidate? {
    val near = candidates
        .filter { it.raceable(typeId) && haversine(here.lat, here.lon, it.start.lat, it.start.lon) <= MATCH_END_RADIUS_M }
        .sortedByDescending { it.startAt }
    if (near.isEmpty()) return null
    val groups = mutableListOf<MutableList<GhostCandidate>>()
    for (candidate in near) {
        val group = groups.firstOrNull { routesSimilar(it.first().route, candidate.route) }
        if (group != null) group += candidate else groups += mutableListOf(candidate)
    }
    // Groups were opened newest first, so on equal size the first one is the most recent route.
    val most = groups.maxOf { it.size }
    return groups.first { it.size == most }.minWith(fastest)
}

/* What a race left behind, for the session detail line. */

/**
 * How a saved recording did against its ghost: [deltaSec] as in [GhostReading], [completed] when
 * it reached the ghost's finish, and [meters] how far along the ghost's route it got.
 */
data class GhostResult(
    val sessionId: Long,
    val opponentId: Long,
    val deltaSec: Int,
    val completed: Boolean,
    val meters: Double,
)

/** Most results kept; older races drop off first. */
const val GHOST_RESULTS_KEPT = 200

/** Results as one compact string for a DataStore key. */
fun encodeGhostResults(results: List<GhostResult>): String =
    results.takeLast(GHOST_RESULTS_KEPT).joinToString(";") {
        "${it.sessionId},${it.opponentId},${it.deltaSec},${if (it.completed) 1 else 0},${it.meters.roundToInt()}"
    }

/** Reads [encodeGhostResults]; anything unreadable is skipped, so a bad entry can't lose the rest. */
fun decodeGhostResults(raw: String?): List<GhostResult> =
    raw.orEmpty().split(';').mapNotNull { entry ->
        val parts = entry.split(',')
        if (parts.size != 5) return@mapNotNull null
        GhostResult(
            sessionId = parts[0].toLongOrNull() ?: return@mapNotNull null,
            opponentId = parts[1].toLongOrNull() ?: return@mapNotNull null,
            deltaSec = parts[2].toIntOrNull() ?: return@mapNotNull null,
            completed = when (parts[3]) { "1" -> true; "0" -> false; else -> return@mapNotNull null },
            meters = parts[4].toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 } ?: return@mapNotNull null,
        )
    }

/** [results] with [result] in place of any earlier one for the same session. */
fun withGhostResult(results: List<GhostResult>, result: GhostResult): List<GhostResult> =
    (results.filterNot { it.sessionId == result.sessionId } + result).takeLast(GHOST_RESULTS_KEPT)

/**
 * Whether a split is worth a spoken "ahead/behind" line: the race is on and there's a gap to tell.
 * Returns the gap in seconds (as in [GhostReading]) or null.
 */
fun ghostSpokenGap(reading: GhostReading?): Int? =
    reading?.takeIf { it.status == GhostStatus.RACING || it.status == GhostStatus.FINISHED }?.deltaSec
