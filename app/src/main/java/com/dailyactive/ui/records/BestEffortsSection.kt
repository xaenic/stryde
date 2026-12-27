package com.dailyactive.ui.records

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.dailyactive.AppGraph
import com.dailyactive.R
import com.dailyactive.data.Session
import com.dailyactive.data.TrackPoint
import com.dailyactive.domain.EffortDistance
import com.dailyactive.domain.Medal
import com.dailyactive.domain.PrKind
import com.dailyactive.domain.RankedEffort
import com.dailyactive.domain.TrackEfforts
import com.dailyactive.domain.bestEffortsApply
import com.dailyactive.domain.distanceUnit
import com.dailyactive.domain.formatClock
import com.dailyactive.domain.rankBestEfforts
import com.dailyactive.domain.trackEfforts
import com.dailyactive.ui.achievements.MedalStyles
import com.dailyactive.ui.achievements.Medallion
import com.dailyactive.ui.components.CardTone
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.SectionHeader
import com.dailyactive.ui.components.tabular
import com.dailyactive.ui.graphViewModel
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideUp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.roundToLong

/**
 * Earlier sessions' track efforts, kept for the process so opening one session after another
 * reads each older track once. Keyed by what the efforts depend on.
 */
private object TrackEffortsCache {
    private data class Key(val updatedAt: Long, val startAt: Long)

    private val cache = HashMap<Long, Pair<Key, TrackEfforts>>()
    private val mutex = Mutex()

    suspend fun get(session: Session, read: suspend () -> List<TrackPoint>): TrackEfforts {
        val key = Key(session.updatedAt, session.startAt)
        mutex.withLock { cache[session.id]?.takeIf { it.first == key }?.let { return it.second } }
        val efforts = trackEfforts(session.id, session.startAt, read().map { it.leg })
        mutex.withLock { cache[session.id] = key to efforts }
        return efforts
    }
}

/** One session's ranked best efforts. Null while loading; empty when it has none (no GPS, a ride, too short). */
@OptIn(ExperimentalCoroutinesApi::class)
class BestEffortsViewModel(private val graph: AppGraph, private val sessionId: Long) : ViewModel() {
    private data class Input(val session: Session, val countsAsActive: Boolean, val tracksDistance: Boolean, val points: List<TrackPoint>)

    val efforts: StateFlow<List<RankedEffort>?> = combine(
        graph.sessions.observe(sessionId),
        graph.types.all,
        graph.db.tracks().observe(sessionId),
    ) { item, types, points ->
        item?.session?.let { s ->
            val type = types.firstOrNull { it.id == s.typeId }
            Input(s, type?.countsAsActive ?: true, type?.tracksDistance ?: true, points)
        }
    }.distinctUntilChanged()
        .mapLatest { input -> input?.let { compute(it) } ?: emptyList() }
        .flowOn(Dispatchers.IO)
        .catch { e -> if (e is CancellationException) throw e else emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private suspend fun compute(input: Input): List<RankedEffort> {
        val s = input.session
        if (!bestEffortsApply(s.typeId, input.countsAsActive, input.tracksDistance)) return emptyList()
        val current = trackEfforts(s.id, s.startAt, input.points.map { it.leg })
        if (current.seconds.isEmpty()) return emptyList()
        val tracks = graph.db.tracks()
        val withPoints = tracks.sessionIdsWithPoints().toHashSet()
        val earlier = graph.sessions.all.first().map { it.session }.filter {
            it.id != s.id && it.typeId == s.typeId && it.id in withPoints && it.startAt <= s.startAt &&
                // Too short for even the shortest effort: no need to read its track.
                (it.distanceM ?: Double.MAX_VALUE) >= EffortDistance.M400.meters * 0.9
        }
        val others = earlier.map { other -> TrackEffortsCache.get(other) { tracks.observe(other.id).first() } }
        return rankBestEfforts(current, others)
    }
}

@Composable
private fun bestEfforts(sessionId: Long): List<RankedEffort>? {
    val vm = graphViewModel(key = "best-efforts-$sessionId") { BestEffortsViewModel(it, sessionId) }
    val efforts by vm.efforts.collectAsStateWithLifecycle()
    return efforts
}

/**
 * Record kinds the Best efforts section already shows as a PR, so the "New PR" card doesn't
 * repeat them. Null while loading.
 */
@Composable
fun bestEffortPrKinds(sessionId: Long): Set<PrKind>? = bestEfforts(sessionId)?.let { list ->
    remember(list) { list.filter { it.medal == Medal.Gold }.mapNotNull { it.distance.record }.toSet() }
}

fun EffortDistance.labelRes(): Int = when (this) {
    EffortDistance.M400 -> R.string.effort_400m
    EffortDistance.K1 -> R.string.effort_1k
    EffortDistance.Mile -> R.string.effort_mile
    EffortDistance.K5 -> R.string.effort_5k
    EffortDistance.K10 -> R.string.effort_10k
    EffortDistance.Half -> R.string.effort_half
    EffortDistance.Marathon -> R.string.effort_marathon
}

/**
 * Session detail's quiet "Best efforts": the fastest 400 m to marathon inside this GPS session,
 * each ranked against the type's earlier GPS sessions. Shows nothing while loading or without any.
 */
@Composable
fun BestEffortsSection(sessionId: Long, miles: Boolean, modifier: Modifier = Modifier) {
    val efforts = bestEfforts(sessionId)
    if (efforts.isNullOrEmpty()) return
    Column(modifier.fillMaxWidth().slideUp("detail-best-efforts-$sessionId")) {
        SectionHeader(stringResource(R.string.best_efforts_title))
        Text(stringResource(R.string.best_efforts_body), style = MaterialTheme.typography.labelSmall, color = DA.muted)
        Spacer(Modifier.height(8.dp))
        DACard(Modifier.fillMaxWidth().scaleUp("detail-best-efforts-card-$sessionId"), tone = CardTone.Quiet, padding = 12.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                efforts.forEach { EffortRow(it, miles, sessionId) }
            }
        }
    }
}

@Composable
private fun EffortRow(effort: RankedEffort, miles: Boolean, sessionId: Long) {
    Row(Modifier.fillMaxWidth().height(36.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(effort.distance.labelRes()), style = MaterialTheme.typography.bodyMedium, color = DA.text2, modifier = Modifier.weight(1f))
        Text(
            formatClock((effort.seconds * 1000).roundToLong()),
            style = MaterialTheme.typography.titleSmall.tabular(), fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.width(12.dp))
        Text(
            "${formatClock((effort.pace(miles) * 1000).roundToLong())} /${distanceUnit(miles)}",
            style = MaterialTheme.typography.bodySmall.tabular(), color = DA.muted,
            textAlign = TextAlign.End, modifier = Modifier.width(76.dp),
        )
        Spacer(Modifier.width(10.dp))
        Box(Modifier.width(36.dp), contentAlignment = Alignment.Center) { MedalMark(effort, sessionId) }
    }
}

@Composable
private fun MedalMark(effort: RankedEffort, sessionId: Long) {
    val medal = effort.medal
    if (medal == null) {
        // Past the podium, a quiet rank; a first effort at a distance has nothing to rank against.
        if (effort.of >= 2) Text(stringResource(R.string.best_efforts_rank, effort.rank), style = MaterialTheme.typography.labelSmall.tabular(), color = DA.muted)
        return
    }
    val (style, label, description) = when (medal) {
        Medal.Gold -> Triple(MedalStyles.gold, stringResource(R.string.best_efforts_pr), stringResource(R.string.best_efforts_gold))
        Medal.Silver -> Triple(MedalStyles.silver, "2", stringResource(R.string.best_efforts_silver))
        Medal.Bronze -> Triple(MedalStyles.bronze, "3", stringResource(R.string.best_efforts_bronze))
    }
    // A PR pops once as it lands, the beat the records card gives its medal.
    var landed by remember(sessionId, effort.distance) { mutableStateOf(false) }
    LaunchedEffect(sessionId, effort.distance) { landed = true }
    Medallion(
        icon = null, style = style, size = 32.dp, contentDescription = description,
        modifier = if (medal == Medal.Gold) Modifier.pop(landed) else Modifier,
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold), color = style.light)
    }
}
