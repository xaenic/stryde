package com.dailyactive.ui.yearcalendar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.R
import com.dailyactive.domain.calendarFilterTypes
import com.dailyactive.domain.calendarYears
import com.dailyactive.domain.formatDuration
import com.dailyactive.domain.initialCalendarMonth
import com.dailyactive.domain.yearCalendar
import com.dailyactive.ui.components.SectionHeader
import com.dailyactive.ui.home.BottomBarClearance
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.slideIn
import com.dailyactive.ui.theme.slideUp
import java.time.LocalDate
import java.time.YearMonth

/**
 * History's Calendar mode: a year heatmap, the month picker and grid, filters and a year switcher.
 * [header] is History's title row (with the List / Calendar toggle), so both modes share it.
 */
@Composable
fun YearCalendarView(nav: Nav, header: @Composable () -> Unit) {
    val state by overviewViewModel().state.collectAsStateWithLifecycle()
    val settings = state.settings
    val today = state.today
    val sessions = remember(state.sessions) { state.sessions.map { it.session } }
    val years = remember(sessions, settings.goalYear, today) { calendarYears(sessions, settings.goalYear, today) }
    var pickedYear by rememberSaveable { mutableStateOf<Int?>(null) }
    val year = pickedYear?.takeIf { it in years } ?: settings.goalYear.takeIf { it in years } ?: today.year
    var typeFilter by rememberSaveable { mutableStateOf<String?>(null) }
    val filterTypes = remember(sessions) { calendarFilterTypes(sessions) }
    val filter = typeFilter?.takeIf { it in filterTypes }
    val calendar = remember(year, sessions, state.typesById, filter) { yearCalendar(year, sessions, state.typesById, filter) }
    var pickedMonth by rememberSaveable(year) { mutableStateOf<String?>(null) }
    val month = pickedMonth?.let { YearMonth.parse(it) } ?: initialCalendarMonth(calendar, today)
    var openDay by rememberSaveable(year) { mutableStateOf<Long?>(null) }
    val chipColors = FilterChipDefaults.filterChipColors(selectedContainerColor = DA.volt, selectedLabelColor = DA.voltInk)

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = BottomBarClearance),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item("title") { header() }
        if (!state.loaded) {
            item("loading") {
                Box(Modifier.fillMaxWidth().padding(top = 48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = DA.volt)
                }
            }
            return@LazyColumn
        }
        item("ycal-year") {
            val index = years.indexOf(year)
            Row(Modifier.fillMaxWidth().slideUp("ycal-year"), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ pickedYear = years[index - 1]; pickedMonth = null }, enabled = index > 0) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(R.string.ycal_previous_year))
                }
                androidx.compose.foundation.layout.Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(year.toString(), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.pop(year))
                    Text(
                        stringResource(R.string.ycal_year_summary, calendar.activeDayCount, formatDuration(calendar.activeMinutes * 60)),
                        style = MaterialTheme.typography.labelMedium, color = DA.text2,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                IconButton({ pickedYear = years[index + 1]; pickedMonth = null }, enabled = index in 0 until years.lastIndex) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, stringResource(R.string.ycal_next_year))
                }
            }
        }
        if (filterTypes.size > 1) {
            item("ycal-filters") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.slideIn("ycal-filters")) {
                    item("all") {
                        FilterChip(filter == null, { typeFilter = null }, { Text(stringResource(R.string.ycal_all_types)) },
                            colors = chipColors, modifier = Modifier.pop(filter == null, filter == null))
                    }
                    items(filterTypes, key = { it }) { id ->
                        FilterChip(
                            filter == id, { typeFilter = if (filter == id) null else id },
                            { Text(state.typesById[id]?.name ?: id) },
                            colors = chipColors, modifier = Modifier.pop(filter == id, filter == id),
                        )
                    }
                }
            }
        }
        item("ycal-heatmap") {
            YearHeatmapCard(calendar, today) { date ->
                pickedMonth = YearMonth.from(date).toString()
                openDay = date.toEpochDay()
            }
        }
        if (calendar.sessionCount == 0) {
            item("ycal-empty") {
                Text(
                    stringResource(R.string.ycal_empty_year, year), color = DA.text2, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.slideUp("ycal-empty-$year"),
                )
            }
        }
        item("ycal-months-heading") {
            SectionHeader(
                stringResource(R.string.ycal_months_title), stringResource(R.string.ycal_months_subtitle),
                Modifier.padding(top = 4.dp).slideUp("ycal-months-heading"),
            )
        }
        item("ycal-months") { MonthPicker(calendar, month) { pickedMonth = it.toString() } }
        item("ycal-grid") { MonthGrid(calendar, month, today) { openDay = it.toEpochDay() } }
        item("ycal-end") { Spacer(Modifier.height(4.dp)) }
    }

    openDay?.let { epochDay ->
        val date = LocalDate.ofEpochDay(epochDay)
        val daySessions = remember(sessions, epochDay, filter) {
            sessions.filter { it.epochDay == epochDay && (filter == null || it.typeId == filter) }
        }
        CalendarDaySheet(
            nav, date, calendar.day(date), daySessions, state.typesById, settings.useMiles, today,
        ) { openDay = null }
    }
}
