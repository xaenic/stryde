package com.dailyactive.ui.ghost

import androidx.sqlite.db.SimpleSQLiteQuery
import com.dailyactive.data.AppDatabase
import com.dailyactive.data.Session
import com.dailyactive.domain.GhostCandidate
import com.dailyactive.domain.GhostRoute
import com.dailyactive.domain.GhostSample
import com.dailyactive.domain.MATCH_END_RADIUS_M
import com.dailyactive.domain.RouteCoordinate
import com.dailyactive.domain.haversine
import com.dailyactive.domain.resampleRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** Most past sessions whose whole route is loaded to pick an opponent, newest first. */
private const val CANDIDATE_LIMIT = 40

/** Sessions the "Race a past activity" sheet lists. */
internal const val PICKER_LIMIT = 20

/** Loads past routes for racing: starts straight from SQL, whole tracks only for the few that need them. */
internal object GhostRoutes {
    /** Sessions of [typeId] with a recorded route and a time, newest first. */
    suspend fun raceable(db: AppDatabase, sessions: List<Session>, typeId: String, limit: Int = PICKER_LIMIT): List<Session> =
        withContext(Dispatchers.IO) {
            val sameType = sessions.filter { it.typeId == typeId && it.durationSec > 0 }
            if (sameType.isEmpty()) return@withContext emptyList()
            val withPoints = db.tracks().sessionIdsWithPoints().toHashSet()
            sameType.filter { it.id in withPoints }.sortedByDescending { it.startAt }.take(limit)
        }

    /**
     * Past sessions of [typeId] as candidates, their routes resampled. With [near], only those
     * that started within the matching radius of it are loaded.
     */
    suspend fun candidates(db: AppDatabase, sessions: List<Session>, typeId: String, near: RouteCoordinate?): List<GhostCandidate> =
        withContext(Dispatchers.IO) {
            val sameType = sessions.filter { it.typeId == typeId && it.durationSec > 0 }
            if (sameType.isEmpty()) return@withContext emptyList()
            val starts = starts(db, sameType.map { it.id })
            sameType.asSequence()
                .filter { it.id in starts }
                .filter { s ->
                    near == null || starts.getValue(s.id).let { haversine(near.lat, near.lon, it.lat, it.lon) <= MATCH_END_RADIUS_M }
                }
                .sortedByDescending { it.startAt }
                .take(CANDIDATE_LIMIT)
                .toList()
                .mapNotNull { s ->
                    val route = resampleRoute(points(db, s.id).map { RouteCoordinate(it.lat, it.lon) })
                    if (route.size < 2) null
                    else GhostCandidate(s.id, s.typeId, s.startAt, s.durationSec, s.distanceM ?: 0.0, starts.getValue(s.id), route)
                }
        }

    /** The ghost for [session], or null when it has no usable route. */
    suspend fun ghost(db: AppDatabase, session: Session): GhostRoute? = withContext(Dispatchers.IO) {
        GhostRoute.of(points(db, session.id).map { GhostSample(it.lat, it.lon, it.segmentSeconds) }, session.durationSec)
    }

    private suspend fun points(db: AppDatabase, id: Long) = db.tracks().observe(id).first()

    /** First recorded point of each session that has one. SQLite caps bound arguments, so in chunks. */
    private fun starts(db: AppDatabase, ids: List<Long>): Map<Long, RouteCoordinate> {
        val out = HashMap<Long, RouteCoordinate>()
        ids.chunked(400).forEach { chunk ->
            val marks = chunk.joinToString(",") { "?" }
            val sql = """
                SELECT t.sessionId, t.lat, t.lon FROM track_point t
                JOIN (SELECT MIN(id) AS firstId FROM track_point WHERE sessionId IN ($marks) GROUP BY sessionId) a
                ON t.id = a.firstId
            """.trimIndent()
            db.query(SimpleSQLiteQuery(sql, chunk.toTypedArray())).use { c ->
                while (c.moveToNext()) out[c.getLong(0)] = RouteCoordinate(c.getDouble(1), c.getDouble(2))
            }
        }
        return out
    }
}
