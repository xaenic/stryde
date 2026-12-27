package com.dailyactive.ui.matched

import android.util.LruCache
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.sqlite.db.SimpleSQLiteQuery
import com.dailyactive.AppGraph
import com.dailyactive.data.AppDatabase
import com.dailyactive.data.Session
import com.dailyactive.domain.MATCH_DISTANCE_TOLERANCE
import com.dailyactive.domain.MatchedEffort
import com.dailyactive.domain.RouteBounds
import com.dailyactive.domain.RouteCoordinate
import com.dailyactive.domain.RouteSummary
import com.dailyactive.domain.matchCandidates
import com.dailyactive.domain.matchingRoutes
import com.dailyactive.domain.resampleRoute
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.abs

/** A route's ends, box and length straight from SQL, so the prefilter never loads whole tracks. */
private data class TrackShape(val start: RouteCoordinate, val end: RouteCoordinate, val bounds: RouteBounds, val meters: Double)

/**
 * Finds matched activities from the stored tracks. Shapes and resampled routes stay in memory:
 * a track never changes once it's attached, so opening another session is quick.
 */
internal object MatchedRoutes {
    // Keyed by id and start time, and dropped for a different database, so a restored
    // backup that reuses an id can never show another session's route.
    private val shapes = LruCache<Pair<Long, Long>, TrackShape>(2_000)
    private val routes = LruCache<Pair<Long, Long>, List<RouteCoordinate>>(400)
    private val mutex = Mutex()
    private var owner: AppDatabase? = null

    /** [target] and the sessions that match it, oldest first; empty when it has no GPS route. */
    suspend fun matches(db: AppDatabase, target: Session, all: List<Session>): List<Session> = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (owner !== db) {
                shapes.evictAll()
                routes.evictAll()
                owner = db
            }
            val targetShape = shapesFor(db, listOf(target))[target.id] ?: return@withLock emptyList()
            val targetMeters = target.distanceM?.takeIf { it > 0 } ?: targetShape.meters
            // Same type and a stated distance in range, before touching any track.
            val sameType = all.filter { s ->
                s.id != target.id && s.typeId == target.typeId &&
                    (s.distanceM == null || s.distanceM <= 0 || abs(s.distanceM - targetMeters) <= MATCH_DISTANCE_TOLERANCE * maxOf(s.distanceM, targetMeters))
            }
            if (sameType.isEmpty()) return@withLock emptyList()
            val found = shapesFor(db, sameType)
            val summaries = sameType.mapNotNull { s ->
                val shape = found[s.id] ?: return@mapNotNull null
                RouteSummary(s.id, s.typeId, s.distanceM?.takeIf { it > 0 } ?: shape.meters, shape.start, shape.end, shape.bounds)
            }
            val me = RouteSummary(target.id, target.typeId, targetMeters, targetShape.start, targetShape.end, targetShape.bounds)
            val candidates = matchCandidates(me, summaries)
            if (candidates.isEmpty()) return@withLock emptyList()
            val byId = sameType.associateBy { it.id }
            val loaded = candidates.associate { it.sessionId to route(db, byId.getValue(it.sessionId)) }
            val ids = matchingRoutes(route(db, target), candidates) { loaded.getValue(it) }.toHashSet()
            if (ids.isEmpty()) emptyList() else (sameType.filter { it.id in ids } + target).sortedBy { it.startAt }
        }
    }

    private suspend fun route(db: AppDatabase, session: Session): List<RouteCoordinate> {
        val key = session.id to session.startAt
        routes.get(key)?.let { return it }
        val points = db.tracks().observe(session.id).first().map { RouteCoordinate(it.lat, it.lon) }
        // Resampled once here and kept: 50 points is all the comparison looks at.
        return resampleRoute(points).also { if (it.size >= 2) routes.put(key, it) }
    }

    private fun shapesFor(db: AppDatabase, sessions: List<Session>): Map<Long, TrackShape> {
        val out = HashMap<Long, TrackShape>()
        val startAt = sessions.associate { it.id to it.startAt }
        val missing = sessions.map { it.id }.filter { id -> shapes.get(id to startAt.getValue(id))?.also { out[id] = it } == null }
        // SQLite caps bound arguments, so ask in chunks.
        missing.chunked(400).forEach { chunk ->
            val marks = chunk.joinToString(",") { "?" }
            val sql = """
                SELECT a.sessionId, f.lat, f.lon, l.lat, l.lon, a.minLat, a.maxLat, a.minLon, a.maxLon, a.meters, a.points
                FROM (
                    SELECT sessionId, MIN(id) AS firstId, MAX(id) AS lastId, MIN(lat) AS minLat, MAX(lat) AS maxLat,
                        MIN(lon) AS minLon, MAX(lon) AS maxLon, SUM(segmentMeters) AS meters, COUNT(*) AS points
                    FROM track_point WHERE sessionId IN ($marks) GROUP BY sessionId
                ) a
                JOIN track_point f ON f.id = a.firstId
                JOIN track_point l ON l.id = a.lastId
            """.trimIndent()
            db.query(SimpleSQLiteQuery(sql, chunk.toTypedArray())).use { c ->
                while (c.moveToNext()) {
                    if (c.getInt(10) < 2) continue
                    val shape = TrackShape(
                        start = RouteCoordinate(c.getDouble(1), c.getDouble(2)),
                        end = RouteCoordinate(c.getDouble(3), c.getDouble(4)),
                        bounds = RouteBounds(west = c.getDouble(7), east = c.getDouble(8), north = c.getDouble(6), south = c.getDouble(5)),
                        meters = c.getDouble(9),
                    )
                    if (shape.meters <= 0) continue
                    val id = c.getLong(0)
                    shapes.put(id to startAt.getValue(id), shape)
                    out[id] = shape
                }
            }
        }
        return out
    }
}

/** Matched sessions for one session: [sessions] holds it too, oldest first, and is empty when there are none. */
data class MatchedState(val loaded: Boolean = false, val target: Session? = null, val sessions: List<Session> = emptyList()) {
    val efforts get() = sessions.map { MatchedEffort(it.id, it.startAt, it.durationSec, it.distanceM ?: 0.0) }
}

class MatchedViewModel(graph: AppGraph, id: Long) : ViewModel() {
    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<MatchedState> = graph.sessions.all
        .map { all -> all.map { it.session } }
        .distinctUntilChanged()
        .mapLatest { all ->
            val target = all.firstOrNull { it.id == id }
            if (target == null) MatchedState(loaded = true)
            else MatchedState(true, target, MatchedRoutes.matches(graph.db, target, all))
        }
        .catch { e -> if (e is CancellationException) throw e else emit(MatchedState(loaded = true)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MatchedState())
}
