package com.dailyactive.ui.history

import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.domain.DateRange
import com.dailyactive.domain.SessionQuery
import com.dailyactive.domain.filterSessions
import com.dailyactive.domain.formatDuration
import com.dailyactive.domain.tagsByUse
import com.dailyactive.ui.components.EmptyState
import com.dailyactive.ui.components.SectionHeader
import com.dailyactive.ui.home.BottomBarClearance
import com.dailyactive.ui.home.SessionRow
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideIn
import com.dailyactive.ui.theme.slideUp
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private const val SEARCH_DEBOUNCE_MS = 300L

/** Saveable form of [DateRange] ("all", "week", "month", "year", "custom"). */
private fun rangeOf(kind: String, from: Long, to: Long): DateRange = when (kind) {
    "week" -> DateRange.ThisWeek
    "month" -> DateRange.ThisMonth
    "year" -> DateRange.ThisYear
    "custom" -> DateRange.Custom(LocalDate.ofEpochDay(from), LocalDate.ofEpochDay(to))
    else -> DateRange.All
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(nav: Nav) {
    var calendarMode by rememberSaveable { mutableStateOf(false) }
    // The list below publishes what it shows, so the header's CSV export can offer just those.
    var exportable by remember { mutableStateOf<List<com.dailyactive.data.Session>?>(null) }
    val header: @Composable () -> Unit = {
        androidx.compose.foundation.layout.Row(
            Modifier.fillMaxWidth().slideUp("history-title"),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.history_title), Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            com.dailyactive.ui.gpx.HistoryDataMenu(nav, if (calendarMode) null else exportable, Modifier.padding(start = 4.dp))
            com.dailyactive.ui.yearcalendar.HistoryModeToggle(calendarMode, { calendarMode = it }, Modifier.padding(start = 8.dp))
        }
    }
    if (calendarMode) {
        com.dailyactive.ui.yearcalendar.YearCalendarView(nav, header)
        return
    }
    val state by overviewViewModel().state.collectAsStateWithLifecycle()
    val focus = LocalFocusManager.current
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    var text by rememberSaveable { mutableStateOf("") }
    var rangeKind by rememberSaveable { mutableStateOf("all") }
    var customFrom by rememberSaveable { mutableLongStateOf(0L) }
    var customTo by rememberSaveable { mutableLongStateOf(0L) }
    var pickRange by remember { mutableStateOf(false) }

    // Filter after typing pauses, so a long history doesn't re-filter on every keystroke.
    var searched by remember { mutableStateOf(text) }
    LaunchedEffect(text) {
        if (text.isNotBlank()) delay(SEARCH_DEBOUNCE_MS)
        searched = text
    }

    val range = rangeOf(rangeKind, customFrom, customTo)
    val query = SessionQuery(text = searched, typeId = filter, tag = tag, range = range)
    val shown = remember(state.sessions, query, state.today) { state.sessions.filterSessions(query, state.today) { it.session } }
    androidx.compose.runtime.SideEffect { exportable = if (query.isEmpty) null else shown.map { it.session } }
    val byMonth = shown.groupBy { YearMonth.from(LocalDate.ofEpochDay(it.session.epochDay)) }
    val allTags = remember(state.sessions) { tagsByUse(state.sessions.map { it.session.tags }) }
    val chipColors = FilterChipDefaults.filterChipColors(selectedContainerColor = DA.volt, selectedLabelColor = DA.voltInk, selectedLeadingIconColor = DA.voltInk)

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = BottomBarClearance),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item("title") { header() }
        item("search") {
            OutlinedTextField(
                text, { text = it },
                placeholder = { Text(stringResource(R.string.history_search_notes_places_tags)) },
                leadingIcon = { Icon(Icons.Rounded.Search, null, tint = DA.muted) },
                trailingIcon = {
                    if (text.isNotEmpty()) IconButton({ text = "" }) { Icon(Icons.Rounded.Close, stringResource(R.string.history_clear_search)) }
                },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = DA.surface, focusedContainerColor = DA.surface, unfocusedBorderColor = DA.line),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                modifier = Modifier.fillMaxWidth().slideUp("history-search"),
            )
        }
        item("ranges") {
            val options = listOf("all" to stringResource(R.string.history_all_time), "week" to stringResource(R.string.home_this_week), "month" to stringResource(R.string.history_this_month), "year" to stringResource(R.string.history_this_year))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.slideIn("history-ranges")) {
                items(options, key = { it.first }) { (kind, label) ->
                    FilterChip(rangeKind == kind, { rangeKind = kind }, { Text(label) }, colors = chipColors, modifier = Modifier.pop(rangeKind == kind, rangeKind == kind))
                }
                item("custom") {
                    val custom = range as? DateRange.Custom
                    val fmt = com.dailyactive.ui.i18n.localDate("d MMM")
                    FilterChip(
                        custom != null, { pickRange = true },
                        { Text(custom?.let { "${it.from.format(fmt)} – ${it.to.format(fmt)}" } ?: "Custom…") },
                        leadingIcon = { Icon(Icons.Rounded.DateRange, null, Modifier.padding(0.dp)) },
                        colors = chipColors, modifier = Modifier.pop(custom != null, custom != null),
                    )
                }
            }
        }
        item("filters") {
            val used = state.types.filter { t -> state.sessions.any { it.session.typeId == t.id } }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.slideIn("history-filters")) {
                item {
                    FilterChip(filter == null, { filter = null }, { Text(stringResource(R.string.history_all)) }, colors = chipColors)
                }
                items(used, key = { it.id }) { t ->
                    FilterChip(
                        filter == t.id, { filter = if (filter == t.id) null else t.id }, { Text(t.name) },
                        colors = chipColors, modifier = Modifier.pop(filter == t.id, filter == t.id),
                    )
                }
            }
        }
        if (allTags.isNotEmpty()) {
            item("tags") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.slideIn("history-tags")) {
                    items(allTags, key = { it }) { t ->
                        FilterChip(
                            tag == t, { tag = if (tag == t) null else t }, { Text("#$t") },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = DA.sky, selectedLabelColor = DA.bg),
                            modifier = Modifier.pop(tag == t, tag == t),
                        )
                    }
                }
            }
        }
        if (!query.isEmpty && shown.isNotEmpty()) {
            item("summary") {
                Text(
                    "${shown.size} ${if (shown.size == 1) "session" else "sessions"} · ${formatDuration(shown.sumOf { it.session.durationSec })}",
                    style = MaterialTheme.typography.labelLarge, color = DA.text2, modifier = Modifier.slideUp("history-summary"),
                )
            }
        }
        if (state.loaded && shown.isEmpty()) {
            item("empty") {
                if (state.sessions.isEmpty()) {
                    EmptyState(Icons.Rounded.History, stringResource(R.string.history_nothing_logged_yet), stringResource(R.string.history_empty_body))
                } else {
                    Column(Modifier.fillMaxWidth().scaleUp("history-nomatch")) {
                        EmptyState(Icons.Rounded.SearchOff, stringResource(R.string.history_no_matches), stringResource(R.string.history_no_matches_body))
                        TextButton(
                            {
                                text = ""; filter = null; tag = null; rangeKind = "all"
                            },
                            modifier = Modifier.align(androidx.compose.ui.Alignment.CenterHorizontally),
                        ) { Text(stringResource(R.string.history_clear_filters), color = DA.volt) }
                    }
                }
            }
        }
        byMonth.forEach { (month, list) ->
            item("m-$month") {
                SectionHeader(
                    month.format(com.dailyactive.ui.i18n.localDate("MMMM yyyy")),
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
                    nav.sessionDetail(it.session.id)
                }
            }
        }
        item("end") { Spacer(Modifier.height(4.dp)) }
    }

    if (pickRange) {
        val custom = range as? DateRange.Custom
        val picker = rememberDateRangePickerState(
            initialSelectedStartDateMillis = custom?.from?.atStartOfDay()?.toInstant(ZoneOffset.UTC)?.toEpochMilli(),
            initialSelectedEndDateMillis = custom?.to?.atStartOfDay()?.toInstant(ZoneOffset.UTC)?.toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { pickRange = false },
            confirmButton = {
                TextButton(
                    {
                        val start = picker.selectedStartDateMillis
                        if (start != null) {
                            val end = picker.selectedEndDateMillis ?: start
                            fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay()
                            customFrom = day(start)
                            customTo = day(end)
                            rangeKind = "custom"
                        }
                        pickRange = false
                    },
                    enabled = picker.selectedStartDateMillis != null,
                ) { Text(stringResource(R.string.action_apply)) }
            },
            dismissButton = { TextButton({ pickRange = false }) { Text(stringResource(R.string.action_cancel)) } },
        ) {
            DateRangePicker(picker, title = { Text(stringResource(R.string.history_date_range), Modifier.padding(start = 24.dp, top = 16.dp)) }, modifier = Modifier.weight(1f))
        }
    }
}
