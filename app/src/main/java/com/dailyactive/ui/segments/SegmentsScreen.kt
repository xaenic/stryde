package com.dailyactive.ui.segments

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.dailyactive.AppGraph
import com.dailyactive.R
import com.dailyactive.data.Segment
import com.dailyactive.data.SegmentSummary
import com.dailyactive.domain.formatDistance
import com.dailyactive.domain.formatElevation
import com.dailyactive.ui.components.ActivityBadge
import com.dailyactive.ui.components.CardTone
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.EmptyState
import com.dailyactive.ui.components.tabular
import com.dailyactive.ui.graphViewModel
import com.dailyactive.ui.map.MapMessage
import com.dailyactive.ui.map.MapPage
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.nav.Routes
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideUp
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

private data class SegmentRow(val segment: Segment, val summary: SegmentSummary?)

private class SegmentsModel(graph: AppGraph) : ViewModel() {
    val rows = combine(graph.segments.all, graph.segments.summaries) { segments, summaries ->
        segments.map { SegmentRow(it, summaries[it.id]) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

@Composable
fun SegmentsScreen(nav: Nav) {
    val vm = graphViewModel { SegmentsModel(it) }
    val rows by vm.rows.collectAsStateWithLifecycle()
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    val miles = overview.settings.useMiles
    MapPage(nav, stringResource(R.string.segments_title)) {
        val list = rows
        when {
            list == null -> MapMessage(stringResource(R.string.map_loading_route))
            list.isEmpty() -> EmptyState(
                Icons.Rounded.Flag,
                stringResource(R.string.segments_empty_title),
                stringResource(R.string.segments_empty_body),
                Modifier.slideUp("segments-empty"),
            )
            else -> LazyColumn(
                Modifier.weight(1f),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(list, key = { it.segment.id }) { row ->
                    val segment = row.segment
                    DACard(
                        Modifier.fillMaxWidth().scaleUp("segment-row-${segment.id}"),
                        onClick = { nav.to(Routes.Segment(segment.id)) }, tone = CardTone.Quiet, padding = 14.dp,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ActivityBadge(overview.typesById[segment.typeId], size = 36.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(segment.name, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                                val facts = listOfNotNull(
                                    formatDistance(segment.distanceM, miles),
                                    segment.elevationGainM?.let { formatElevation(it, miles) },
                                    row.summary?.let { pluralStringResource(R.plurals.segments_effort_count, it.efforts, it.efforts) },
                                )
                                Text(facts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = DA.text2)
                            }
                            row.summary?.bestSec?.let {
                                Text(formatEffortTime(it), style = MaterialTheme.typography.titleMedium.tabular(), color = DA.volt)
                            }
                        }
                    }
                }
            }
        }
    }
}
