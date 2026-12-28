package com.dailyactive.ui.ghost

import android.content.Context
import com.dailyactive.DailyActiveApp
import com.dailyactive.data.Session
import com.dailyactive.domain.GhostReading
import com.dailyactive.domain.GhostResult
import com.dailyactive.domain.GhostStatus
import com.dailyactive.domain.GhostTracker
import com.dailyactive.domain.RouteCoordinate
import com.dailyactive.domain.fastestOnTrail
import com.dailyactive.domain.nearbyOpponent
import com.dailyactive.platform.tracking.Tracking
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Job

/** Who you're racing: a past session and what's shown about it. */
data class GhostOpponent(val sessionId: Long, val typeId: String, val durationSec: Int, val startAt: Long)

internal fun Session.asOpponent() = GhostOpponent(id, typeId, durationSec, startAt)

/** What the start screen asked for. [Auto] races your best on a followed trail, or offers one nearby. */
sealed interface GhostChoice {
    data object Auto : GhostChoice
    data object None : GhostChoice
    data class Race(val opponent: GhostOpponent) : GhostChoice
}

/** The race on screen: the opponent, the latest comparison and the opponent's route for the map. */
data class GhostLive(val opponent: GhostOpponent, val reading: GhostReading, val route: List<RouteCoordinate>)

/**
 * The tiny observer that races a recording against a past session. It watches [Tracking.live]
 * from the app scope (so it keeps going with the screen off) and does its work at most once a
 * second; TrackingService itself is untouched. The opponent's session id lives in memory and, for
 * a restart mid-recording, in [GhostStore].
 */
object GhostRace {
    private var owner: DailyActiveApp? = null
    private var job: Job? = null
    private val picked = MutableStateFlow<GhostChoice>(GhostChoice.Auto)
    private val offered = MutableStateFlow<GhostOpponent?>(null)
    private val answer = MutableStateFlow<Boolean?>(null)
    private val current = MutableStateFlow<GhostLive?>(null)

    /** Set on the start screen; consumed by the next recording that starts from it. */
    val choice = picked.asStateFlow()

    /** A past route that starts here, offered once the first fix arrives and nothing was chosen. */
    val offer = offered.asStateFlow()

    /** The race in progress, or null when there isn't one. */
    val live = current.asStateFlow()

    /** True once the start screen has armed the next recording with [choice]. */
    @Volatile private var armed: GhostChoice? = null

    fun choose(choice: GhostChoice) { picked.value = choice }

    /** Called right before the start screen starts a recording, so that recording uses [choice]. */
    fun arm(context: Context) {
        armed = picked.value
        start(context)
    }

    fun acceptOffer() { answer.value = true }
    fun declineOffer() {
        answer.value = false
        offered.value = null
    }

    /** Starts the observer once per app instance. Safe to call from the UI and from the coach. */
    @Synchronized
    fun start(context: Context) {
        val app = context.applicationContext as? DailyActiveApp ?: return
        if (owner === app && job?.isActive == true) return
        job?.cancel()
        owner = app
        val graph = app.graph
        val store = GhostStore(app)
        job = graph.scope.launch {
            var finishedBefore: Long? = Tracking.justFinished.value
            var wasRecording = false
            Tracking.live.map { it != null }.distinctUntilChanged().collectLatest { recording ->
                if (recording) {
                    wasRecording = true
                    finishedBefore = Tracking.justFinished.value
                    race(app, store)
                } else {
                    val last = current.value
                    current.value = null
                    offered.value = null
                    answer.value = null
                    // Not at launch: a recording Android interrupted resumes after this and needs its race.
                    if (!wasRecording) return@collectLatest
                    wasRecording = false
                    picked.value = GhostChoice.Auto
                    store.endRace()
                    if (last == null) return@collectLatest
                    val reading = last.reading
                    val delta = reading.deltaSec ?: return@collectLatest
                    val saved = withTimeoutOrNull(15_000) {
                        Tracking.justFinished.first { it != null && it != finishedBefore }
                    } ?: return@collectLatest
                    store.addResult(
                        GhostResult(saved, last.opponent.sessionId, delta, reading.status == GhostStatus.FINISHED, reading.alongM),
                    )
                }
            }
        }
    }

    private suspend fun race(app: DailyActiveApp, store: GhostStore) {
        val graph = app.graph
        val track = Tracking.live.value ?: return
        val fresh = armed
        armed = null
        val stored = if (fresh == null) store.race()?.takeIf { it.typeId == track.typeId } else null
        val sessions = graph.sessions.all.first().map { it.session }
        val choice = fresh ?: stored?.let { s -> sessions.firstOrNull { it.id == s.opponentId }?.let { GhostChoice.Race(it.asOpponent()) } }
            ?: GhostChoice.Auto
        var opponent: Session? = when (choice) {
            GhostChoice.None -> return
            is GhostChoice.Race -> sessions.firstOrNull { it.id == choice.opponent.sessionId && it.typeId == track.typeId }
            GhostChoice.Auto -> track.trailId?.let { trailId ->
                val trail = graph.db.trails().observe(trailId).first() ?: return@let null
                val line = runCatching { trail.route() }.getOrNull().orEmpty().map { it.coordinate }
                val near = line.firstOrNull() ?: return@let null
                fastestOnTrail(line, track.typeId, GhostRoutes.candidates(graph.db, sessions, track.typeId, near))
                    ?.let { best -> sessions.firstOrNull { it.id == best.sessionId } }
            }
        }
        if (opponent == null && choice == GhostChoice.Auto) {
            val here = Tracking.live.mapNotNull { it?.position }.first()
            val found = nearbyOpponent(here, track.typeId, GhostRoutes.candidates(graph.db, sessions, track.typeId, here))
                ?.let { best -> sessions.firstOrNull { it.id == best.sessionId } } ?: return
            answer.value = null
            offered.value = found.asOpponent()
            val accepted = answer.filterNotNull().first()
            offered.value = null
            if (!accepted) return
            opponent = found
        }
        if (opponent == null) return
        val ghost = GhostRoutes.ghost(graph.db, opponent) ?: return
        val them = opponent.asOpponent()
        val route = ghost.points.map { it.coordinate }
        if (stored?.opponentId != opponent.id) store.startRace(opponent.id, opponent.typeId)
        val tracker = GhostTracker(ghost)
        stored?.takeIf { it.opponentId == opponent.id }?.lockOffsetSec?.let(tracker::restore)
        var savedLock = tracker.lockOffsetSec != null
        current.value = GhostLive(them, GhostReading(GhostStatus.WAITING), route)
        Tracking.live.filterNotNull().conflate().collect { t ->
            val reading = tracker.update(
                t.position, t.stats.meters, t.stats.elapsedMs / 1000.0,
                paused = t.paused || t.stats.autoPaused || t.saving,
            )
            current.value = GhostLive(them, reading, route)
            if (!savedLock) tracker.lockOffsetSec?.let { savedLock = true; store.locked(it) }
            // Battery: one comparison a second is all the pill and the ghost dot need.
            delay(1_000)
        }
    }
}
