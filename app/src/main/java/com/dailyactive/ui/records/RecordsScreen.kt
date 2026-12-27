package com.dailyactive.ui.records

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.dailyactive.AppGraph
import com.dailyactive.R
import com.dailyactive.data.ActivityType
import com.dailyactive.domain.PersonalRecord
import com.dailyactive.domain.RecordBook
import com.dailyactive.domain.PrKind
import com.dailyactive.domain.visibleRecordKinds
import com.dailyactive.ui.components.ActivityBadge
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.EmptyState
import com.dailyactive.ui.components.SectionHeader
import com.dailyactive.ui.components.tint
import com.dailyactive.ui.goals.BackTopBar
import com.dailyactive.ui.graphViewModel
import com.dailyactive.ui.home.BottomBarClearance
import com.dailyactive.ui.i18n.localDate
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideUp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate

/** The all-time record book, recomputed whenever sessions or types change. Null while loading. */
class RecordsViewModel(graph: AppGraph) : ViewModel() {
    val book: StateFlow<RecordBook?> = combine(graph.sessions.all, graph.types.all) { sessions, types ->
        sessions.map { it.session } to types.associateBy { it.id }
    }.map { (sessions, types) -> graph.records.book(sessions, types) }
        .catch { e -> if (e is CancellationException) throw e else emit(RecordBook()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

@Composable
fun recordBook(): RecordBook? {
    val vm = graphViewModel(key = "records") { RecordsViewModel(it) }
    val book by vm.book.collectAsStateWithLifecycle()
    return book
}

/** One activity type's records, in display order. */
private data class TypeRecords(val typeId: String, val type: ActivityType?, val sessions: Int, val records: List<PersonalRecord>)

private fun groups(book: RecordBook, types: Map<String, ActivityType>, kinds: Set<PrKind>): List<TypeRecords> =
    book.byType.mapNotNull { (typeId, records) ->
        val shown = records.values.filter { it.kind in kinds }.sortedBy { it.kind.ordinal }
        if (shown.isEmpty()) null else TypeRecords(typeId, types[typeId], book.sessionCounts[typeId] ?: 0, shown)
    }.sortedWith(compareBy({ it.type == null }, { it.type?.sortOrder ?: 0 }, { it.type?.name ?: it.typeId }))

@Composable
fun RecordsScreen(nav: Nav) {
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    val book = recordBook()
    val miles = overview.settings.useMiles

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        BackTopBar(stringResource(R.string.records_title), onBack = { nav.back() })
        when {
            book == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = DA.volt)
            }
            book.isEmpty -> EmptyState(
                Icons.Rounded.EmojiEvents, stringResource(R.string.records_empty_title), stringResource(R.string.records_empty_body),
                Modifier.padding(top = 64.dp).slideUp("records-empty"),
            )
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = BottomBarClearance),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item("intro") {
                    Text(
                        stringResource(R.string.records_intro), style = MaterialTheme.typography.bodyMedium, color = DA.text2,
                        modifier = Modifier.slideUp("records-intro"),
                    )
                }
                for (group in groups(book, overview.typesById, visibleRecordKinds(miles))) {
                    item("h-${group.typeId}") {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 10.dp).slideUp("records-h-${group.typeId}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            ActivityBadge(group.type, size = 32.dp)
                            SectionHeader(
                                group.type?.name ?: group.typeId, modifier = Modifier.weight(1f),
                                trailing = {
                                    Text(
                                        pluralStringResource(R.plurals.records_session_count, group.sessions, group.sessions),
                                        style = MaterialTheme.typography.labelMedium, color = DA.muted,
                                    )
                                },
                            )
                        }
                    }
                    items(group.records, key = { "r-${it.typeId}-${it.kind.name}" }) { record ->
                        RecordRow(
                            record, miles, group.type?.tint ?: DA.volt,
                            Modifier.scaleUp("record-${record.typeId}-${record.kind.name}"),
                        ) { nav.sessionDetail(record.sessionId) }
                    }
                }
            }
        }
    }
}

private fun PrKind.icon(): ImageVector = when (this) {
    PrKind.LongestDistance -> Icons.Rounded.Route
    PrKind.LongestDuration -> Icons.Rounded.Schedule
    PrKind.MostElevation -> Icons.Rounded.Landscape
    else -> Icons.Rounded.Timer
}

@Composable
private fun RecordRow(record: PersonalRecord, miles: Boolean, tint: Color, modifier: Modifier, onClick: () -> Unit) {
    val date = LocalDate.ofEpochDay(record.epochDay).format(localDate("d MMM yyyy"))
    val detail = buildList {
        add(date)
        recordPace(record, miles)?.let { add(it) }
        if (record.kind.isBestEffort && !record.fromTrack) add(stringResource(R.string.records_estimated))
    }.joinToString("  ·  ")
    val label = stringResource(record.kind.labelRes())
    val value = recordValue(record, miles)
    DACard(modifier.fillMaxWidth(), onClick = onClick, padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(38.dp).background(tint.copy(alpha = 0.14f), CircleShape), contentAlignment = Alignment.Center) {
                Icon(record.kind.icon(), contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(label, style = MaterialTheme.typography.titleSmall)
                Text(detail, style = MaterialTheme.typography.labelSmall, color = DA.text2)
            }
            Text(value, style = MaterialTheme.typography.titleMedium, color = DA.volt)
        }
    }
}
