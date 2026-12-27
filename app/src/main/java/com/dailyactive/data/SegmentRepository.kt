package com.dailyactive.data

import android.content.Context
import android.database.sqlite.SQLiteException
import android.util.Log
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.dailyactive.domain.RouteSelection
import com.dailyactive.domain.TimedPoint
import com.dailyactive.domain.matchSegment
import com.dailyactive.domain.segmentBox
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

private val Context.segmentStore by preferencesDataStore("segments")

/** Highest session id already matched against every segment. Missing (0) for people who never ran it. */
private val MatchedUpTo = longPreferencesKey("matched_up_to_session")

fun TrackPoint.timed() = TimedPoint(lat, lon, time, connects = segmentMeters > 0, altitude = smoothedAltitude ?: altitude)

/**
 * Segments and their efforts. Matching is decoupled from recording: it watches which sessions
 * have track points, so a GPS recording, a GPX import or an undone delete all get matched the
 * same way, in the background, without TrackingService knowing segments exist.
 */
class SegmentRepository(private val context: Context, private val db: AppDatabase, private val scope: CoroutineScope) {
    private val dao = db.segments()
    private val mutex = Mutex()

    val all = dao.observeAll()
    val summaries = dao.observeSummaries().map { list -> list.associateBy { it.segmentId } }

    fun observe(id: Long) = dao.observe(id)
    fun efforts(segmentId: Long) = dao.observeEfforts(segmentId)
    fun boardsFor(sessionId: Long) = dao.observeBoardsFor(sessionId)

    /** Saves [selection] of [session]'s route and times every past session on it. Returns the new id. */
    suspend fun create(name: String, session: Session, selection: RouteSelection): Long {
        val box = segmentBox(selection.points)!!
        val id = dao.insert(
            Segment(
                name = name.trim(),
                typeId = session.typeId,
                distanceM = selection.distanceM,
                elevationGainM = selection.elevationGainM,
                elevationDeltaM = selection.elevationDeltaM,
                startLat = selection.start.lat,
                startLon = selection.start.lon,
                endLat = selection.end.lat,
                endLon = selection.end.lon,
                minLat = box.minLat,
                maxLat = box.maxLat,
                minLon = box.minLon,
                maxLon = box.maxLon,
                polylineJson = Json.encodeToString(selection.points),
                sourceSessionId = session.id,
                createdAt = System.currentTimeMillis(),
            ),
        )
        scope.launch { guarded { matchSegment(id) } }
        return id
    }

    suspend fun rename(id: Long, name: String) {
        if (name.isNotBlank()) dao.rename(id, name.trim())
    }

    suspend fun delete(id: Long) = dao.delete(id)

    /** Starts watching for sessions with a route. Call once, from Application.onCreate. */
    @OptIn(FlowPreview::class)
    fun install() {
        scope.launch {
            var known: Set<Long>? = null
            // Debounced: a recording writes staged points every few seconds, which re-runs this query.
            dao.observeTrackedSessionIds().debounce(1_500).collect { ids ->
                val matchedUpTo = context.segmentStore.data.first()[MatchedUpTo] ?: 0L
                val seen = known
                // After a restart, anything newer than the mark is new; while running, so is anything
                // that wasn't there a moment ago (an undone delete keeps its old id).
                val fresh = ids.filter { it > matchedUpTo || (seen != null && it !in seen) }
                known = ids.toHashSet()
                if (fresh.isNotEmpty()) guarded { matchSessions(fresh) }
                val newest = ids.maxOrNull() ?: return@collect
                if (newest > matchedUpTo) context.segmentStore.edit { it[MatchedUpTo] = newest }
            }
        }
    }

    private suspend fun guarded(block: suspend () -> Unit) {
        try {
            block()
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: SQLiteException) {
            // A session or segment deleted mid-match: its efforts went with it, nothing to save.
            Log.w(TAG, "Segment matching skipped", exception)
        }
    }

    /** Times every same-type session whose route box overlaps the segment. */
    suspend fun matchSegment(segmentId: Long) = withContext(Dispatchers.Default) {
        mutex.withLock {
            val segment = dao.get(segmentId) ?: return@withLock
            val line = segment.polyline()
            val area = segment.box.expanded(30.0)
            val efforts = dao.trackedBoxes()
                .filter { it.typeId == segment.typeId && it.box.intersects(area) }
                .flatMap { tracked -> effortsOn(segment, line, tracked.sessionId, dao.points(tracked.sessionId).map { it.timed() }) }
            if (dao.get(segmentId) != null) dao.replaceForSegment(segmentId, efforts)
        }
    }

    /** Times [sessionIds] on every segment of their type that their route box overlaps. */
    suspend fun matchSessions(sessionIds: List<Long>) = withContext(Dispatchers.Default) {
        mutex.withLock {
            val segments = dao.all()
            if (segments.isEmpty()) return@withLock
            val lines = HashMap<Long, List<com.dailyactive.domain.RouteCoordinate>>()
            val boxes = dao.trackedBoxes().associateBy { it.sessionId }
            for (sessionId in sessionIds) {
                val tracked = boxes[sessionId] ?: continue
                val candidates = segments.filter { it.typeId == tracked.typeId && it.box.expanded(30.0).intersects(tracked.box) }
                if (candidates.isEmpty()) {
                    dao.clearSession(sessionId)
                    continue
                }
                val track = dao.points(sessionId).map { it.timed() }
                val efforts = candidates.flatMap { segment ->
                    effortsOn(segment, lines.getOrPut(segment.id) { segment.polyline() }, sessionId, track)
                }
                dao.replaceForSession(sessionId, efforts)
            }
        }
    }

    private fun effortsOn(segment: Segment, line: List<com.dailyactive.domain.RouteCoordinate>, sessionId: Long, track: List<TimedPoint>) =
        matchSegment(line, track).map { SegmentEffort(segmentId = segment.id, sessionId = sessionId, startAt = it.startMs, elapsedSec = it.seconds) }

    private companion object {
        const val TAG = "Segments"
    }
}
