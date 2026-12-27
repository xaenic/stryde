package com.dailyactive.ui.segments

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddRoad
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.dailyactive.AppGraph
import com.dailyactive.R
import com.dailyactive.data.Segment
import com.dailyactive.data.SegmentEffort
import com.dailyactive.domain.MIN_SEGMENT_METERS
import com.dailyactive.domain.effortRanks
import com.dailyactive.domain.medalFor
import com.dailyactive.ui.components.CardTone
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.SectionHeader
import com.dailyactive.ui.components.tabular
import com.dailyactive.ui.graphViewModel
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.nav.Routes
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideUp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn

internal data class SessionEffortRow(val effort: SegmentEffort, val segment: Segment, val rank: Int, val of: Int)

private class SessionSegmentsModel(graph: AppGraph, sessionId: Long) : ViewModel() {
    val rows = combine(graph.segments.boardsFor(sessionId), graph.segments.all) { boards, segments ->
        val byId = segments.associateBy { it.id }
        boards.groupBy { it.segmentId }.flatMap { (segmentId, efforts) ->
            val segment = byId[segmentId] ?: return@flatMap emptyList()
            val ranks = effortRanks(efforts.map { it.time })
            efforts.filter { it.sessionId == sessionId }.map { SessionEffortRow(it, segment, ranks.getValue(it.id), efforts.size) }
        }.sortedBy { it.effort.startAt }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
}

/**
 * The session's segment efforts, quietly, with their place on each leaderboard, then the one
 * entry point for making a new segment from this route. Shown only for sessions with a route.
 */
@Composable
fun SessionSegments(sessionId: Long, typeId: String, routeMeters: Double, miles: Boolean, nav: Nav, modifier: Modifier = Modifier) {
    val vm = graphViewModel(key = "session-segments-$sessionId") { SessionSegmentsModel(it, sessionId) }
    val rows by vm.rows.collectAsStateWithLifecycle()
    val canCreate = routeMeters >= MIN_SEGMENT_METERS
    if (rows.isEmpty() && !canCreate) return
    Column(modifier.fillMaxWidth().slideUp("session-segments"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (rows.isNotEmpty()) {
            SectionHeader(stringResource(R.string.segments_title))
            rows.forEach { row ->
                DACard(
                    Modifier.fillMaxWidth().scaleUp("session-effort-${row.effort.id}"),
                    onClick = { nav.to(Routes.Segment(row.segment.id)) }, padding = 12.dp, tone = CardTone.Quiet,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RankBadge(row.rank, medalFor(row.rank), size = 28.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(row.segment.name, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                            Text(
                                listOfNotNull(
                                    stringResource(R.string.segments_rank_of, row.rank, row.of),
                                    effortRate(typeId, row.segment.distanceM, row.effort.elapsedSec, miles),
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall.tabular(), color = DA.text2,
                            )
                        }
                        if (row.rank == 1) {
                            PrTag()
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(formatEffortTime(row.effort.elapsedSec), style = MaterialTheme.typography.titleMedium.tabular())
                    }
                }
            }
        }
        if (canCreate) {
            TextButton({ nav.to(Routes.CreateSegment(sessionId)) }) {
                Icon(Icons.Rounded.AddRoad, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.segments_create))
            }
        }
    }
}
