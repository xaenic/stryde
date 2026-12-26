package com.dailyactive.ui.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.domain.formatDuration
import com.dailyactive.ui.components.EmptyState
import com.dailyactive.ui.components.SectionHeader
import com.dailyactive.ui.home.BottomBarClearance
import com.dailyactive.ui.home.SessionRow
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideIn
import com.dailyactive.ui.theme.slideUp
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

@Composable
fun HistoryScreen(nav: Nav) {
    val state by overviewViewModel().state.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    val shown = state.sessions.filter { filter == null || it.session.typeId == filter }
    val byMonth = shown.groupBy { YearMonth.from(LocalDate.ofEpochDay(it.session.epochDay)) }

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = BottomBarClearance),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item("title") {
            Text("History", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.slideUp("history-title"))
        }
        item("filters") {
            val used = state.types.filter { t -> state.sessions.any { it.session.typeId == t.id } }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.slideIn("history-filters")) {
                item {
                    FilterChip(
                        filter == null, { filter = null }, { Text("All") },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = DA.volt, selectedLabelColor = DA.voltInk),
                    )
                }
                items(used, key = { it.id }) { t ->
                    FilterChip(
                        filter == t.id, { filter = if (filter == t.id) null else t.id }, { Text(t.name) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = DA.volt, selectedLabelColor = DA.voltInk),
                    )
                }
            }
        }
        if (state.loaded && shown.isEmpty()) {
            item("empty") {
                EmptyState(Icons.Rounded.History, "Nothing logged yet", "Tap + to log your first hike, jog or ride.")
            }
        }
        byMonth.forEach { (month, list) ->
            item("m-$month") {
                SectionHeader(
                    month.format(DateTimeFormatter.ofPattern("MMMM yyyy")),
                    modifier = Modifier.padding(top = 8.dp).slideUp("m-$month"),
                ) {
                    Text(
                        "${list.size} · ${formatDuration(list.sumOf { it.session.durationSec })}",
                        style = MaterialTheme.typography.labelMedium, color = DA.muted,
                    )
                }
            }
            items(list, key = { it.session.id }) {
                SessionRow(it, state.typesById[it.session.typeId], state.settings.useMiles, Modifier.scaleUp(it.session.id)) {
                    nav.editSession(it.session.id)
                }
            }
        }
    }
}
