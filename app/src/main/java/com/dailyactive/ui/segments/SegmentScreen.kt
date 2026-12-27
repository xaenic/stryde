package com.dailyactive.ui.segments

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.dailyactive.AppGraph
import com.dailyactive.R
import com.dailyactive.data.Segment
import com.dailyactive.data.SegmentEffort
import com.dailyactive.domain.RouteCoordinate
import com.dailyactive.domain.averageGrade
import com.dailyactive.domain.effortTrend
import com.dailyactive.domain.formatDistance
import com.dailyactive.domain.formatElevation
import com.dailyactive.domain.formatGrade
import com.dailyactive.domain.medalFor
import com.dailyactive.domain.rankEfforts
import com.dailyactive.ui.components.CardTone
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.EmptyState
import com.dailyactive.ui.components.SectionHeader
import com.dailyactive.ui.components.StatTile
import com.dailyactive.ui.components.TileRow
import com.dailyactive.ui.components.tabular
import com.dailyactive.ui.graphViewModel
import com.dailyactive.ui.i18n.localDate
import com.dailyactive.ui.map.MapMessage
import com.dailyactive.ui.map.MapPage
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.session.TemplateNameDialog
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideUp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

internal data class RankedEffort(val effort: SegmentEffort, val rank: Int)

private data class Board(
    val segment: Segment,
    val line: List<RouteCoordinate>,
    /** Fastest first. */
    val ranked: List<RankedEffort>,
    val trend: List<Float>,
    /** Where the best effort sits in [trend], which runs oldest to newest. */
    val bestIndex: Int?,
)

private data class BoardState(val loaded: Boolean = false, val board: Board? = null)

private class SegmentModel(private val graph: AppGraph, private val id: Long) : ViewModel() {
    val state: StateFlow<BoardState> = combine(graph.segments.observe(id), graph.segments.efforts(id)) { segment, efforts ->
        if (segment == null) return@combine BoardState(loaded = true)
        val ranked = rankEfforts(efforts.map { it.time })
        val byId = efforts.associateBy { it.id }
        val oldestFirst = efforts.sortedBy { it.startAt }
        BoardState(
            true,
            Board(
                segment, segment.polyline(),
                ranked.mapIndexed { index, time -> RankedEffort(byId.getValue(time.id), index + 1) },
                effortTrend(efforts.map { it.time }),
                ranked.firstOrNull()?.let { best -> oldestFirst.indexOfFirst { it.id == best.id } },
            ),
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BoardState())

    fun rename(name: String) = viewModelScope.launch { graph.segments.rename(id, name) }
    fun delete() = viewModelScope.launch { graph.segments.delete(id) }
}

@Composable
fun SegmentScreen(nav: Nav, id: Long) {
    val vm = graphViewModel(key = "segment-$id") { SegmentModel(it, id) }
    val state by vm.state.collectAsStateWithLifecycle()
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    val miles = overview.settings.useMiles
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    val board = state.board

    // Deleted here or from elsewhere: nothing left to show.
    LaunchedEffect(state.loaded, board == null) {
        if (state.loaded && board == null && !leaving) {
            leaving = true
            nav.back()
        }
    }

    MapPage(nav, board?.segment?.name ?: stringResource(R.string.segments_title), action = {
        if (board != null) {
            IconButton({ renaming = true }) { Icon(Icons.Rounded.Edit, stringResource(R.string.segments_rename)) }
            IconButton({ deleting = true }) { Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.segments_delete)) }
        }
    }) {
        if (board == null) {
            MapMessage(stringResource(R.string.map_loading_route))
            return@MapPage
        }
        val segment = board.segment
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item("map") {
                SegmentMap(
                    board.line,
                    Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(16.dp)).scaleUp("segment-map"),
                    interactive = false,
                )
            }
            item("facts") {
                TileRow {
                    StatTile(formatDistance(segment.distanceM, miles), stringResource(R.string.segments_distance), Modifier.weight(1f).scaleUp("segment-distance"), DA.volt)
                    StatTile(
                        segment.elevationGainM?.let { formatElevation(it, miles) } ?: "–",
                        stringResource(R.string.segments_elevation), Modifier.weight(1f).scaleUp("segment-climb"), DA.good,
                    )
                    StatTile(
                        averageGrade(segment.elevationDeltaM, segment.distanceM)?.let(::formatGrade) ?: "–",
                        stringResource(R.string.segments_grade), Modifier.weight(1f).scaleUp("segment-grade"), DA.sky,
                    )
                }
            }
            val best = board.ranked.firstOrNull()
            if (best == null) {
                item("empty") {
                    EmptyState(
                        Icons.Rounded.Timer,
                        stringResource(R.string.segments_no_efforts_title),
                        stringResource(R.string.segments_no_efforts_body),
                        Modifier.slideUp("segment-empty"),
                    )
                }
            } else {
                item("best") {
                    DACard(Modifier.fillMaxWidth().scaleUp("segment-best"), tone = CardTone.Hero, onClick = { nav.sessionDetail(best.effort.sessionId) }) {
                        Text(stringResource(R.string.segments_best), style = Eyebrow)
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                formatEffortTime(best.effort.elapsedSec),
                                style = MaterialTheme.typography.displaySmall.tabular(), color = DA.volt,
                                modifier = Modifier.weight(1f),
                            )
                            RankBadge(1, medalFor(1), size = 36.dp)
                        }
                        Text(
                            listOfNotNull(effortDate(best.effort.startAt), effortRate(segment.typeId, segment.distanceM, best.effort.elapsedSec, miles))
                                .joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium, color = DA.text2,
                        )
                    }
                }
                if (board.trend.size >= 2) item("trend") {
                    DACard(Modifier.fillMaxWidth().scaleUp("segment-trend"), tone = CardTone.Quiet) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(stringResource(R.string.segments_trend), style = Eyebrow, modifier = Modifier.weight(1f))
                            Text(stringResource(R.string.segments_trend_hint), style = MaterialTheme.typography.labelSmall, color = DA.muted)
                        }
                        Spacer(Modifier.height(8.dp))
                        EffortTrendChart(board.trend, board.bestIndex, Modifier.fillMaxWidth().height(88.dp))
                    }
                }
                item("efforts-header") {
                    SectionHeader(
                        stringResource(R.string.segments_your_efforts),
                        modifier = Modifier.padding(top = 4.dp).slideUp("segment-efforts"),
                    )
                }
                items(board.ranked, key = { it.effort.id }) { ranked ->
                    EffortRow(ranked, segment, miles, Modifier.scaleUp("segment-effort-${ranked.effort.id}")) {
                        nav.sessionDetail(ranked.effort.sessionId)
                    }
                }
            }
        }
    }

    if (renaming && board != null) {
        TemplateNameDialog(
            initial = board.segment.name,
            title = stringResource(R.string.segments_rename),
            body = null,
            onDismiss = { renaming = false },
            onSave = { renaming = false; vm.rename(it) },
        )
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(stringResource(R.string.segments_delete)) },
            text = { Text(stringResource(R.string.segments_delete_body)) },
            dismissButton = { TextButton({ deleting = false }) { Text(stringResource(R.string.action_cancel)) } },
            confirmButton = {
                TextButton({
                    deleting = false
                    leaving = true
                    vm.delete()
                    nav.back()
                }) { Text(stringResource(R.string.action_delete), color = DA.bad) }
            },
        )
    }
}

internal fun effortDate(startAt: Long): String =
    Instant.ofEpochMilli(startAt).atZone(ZoneId.systemDefault()).format(localDate("EEE d MMM yyyy"))

@Composable
private fun EffortRow(ranked: RankedEffort, segment: Segment, miles: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val effort = ranked.effort
    DACard(modifier.fillMaxWidth(), onClick = onClick, padding = 12.dp, tone = CardTone.Quiet) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RankBadge(ranked.rank, medalFor(ranked.rank))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(effortDate(effort.startAt), style = MaterialTheme.typography.titleSmall)
                effortRate(segment.typeId, segment.distanceM, effort.elapsedSec, miles)?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall.tabular(), color = DA.text2)
                }
            }
            if (ranked.rank == 1) {
                PrTag()
                Spacer(Modifier.width(8.dp))
            }
            Text(formatEffortTime(effort.elapsedSec), style = MaterialTheme.typography.titleMedium.tabular())
        }
    }
}
