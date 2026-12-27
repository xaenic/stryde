package com.dailyactive.ui.yearcalendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import com.dailyactive.R
import com.dailyactive.domain.YearCalendar
import com.dailyactive.domain.calendarMonthDays
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.scaleUp
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

/** Twelve month tiles, four per row; the selected one opens below as a [MonthGrid]. */
@Composable
internal fun MonthPicker(calendar: YearCalendar, selected: YearMonth, onMonth: (YearMonth) -> Unit) {
    val months = remember(calendar) { calendar.months }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        months.chunked(4).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { summary ->
                    val isSelected = summary.month == selected
                    val name = summary.month.month.getDisplayName(TextStyle.SHORT, Locale.getDefault())
                    val a11y = stringResource(
                        R.string.ycal_month_a11y,
                        summary.month.month.getDisplayName(TextStyle.FULL, Locale.getDefault()),
                        summary.activeDays, summary.sessions,
                    )
                    // Tile shade follows how much of the month was active.
                    val share = summary.activeDays / summary.month.lengthOfMonth().toFloat()
                    val level = when {
                        summary.activeDays == 0 -> 0
                        share >= 0.75f -> 4
                        share >= 0.5f -> 3
                        share >= 0.25f -> 2
                        else -> 1
                    }
                    Column(
                        Modifier.weight(1f).scaleUp("ycal-month-${summary.month}").pop(isSelected, isSelected)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (isSelected) DA.volt else DA.surface2)
                            .clickable(role = Role.Tab) { onMonth(summary.month) }
                            .semantics {
                                contentDescription = a11y
                                this.selected = isSelected
                            }
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            name, style = MaterialTheme.typography.titleSmall, maxLines = 1,
                            color = if (isSelected) DA.voltInk else DA.text,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(8.dp).clip(RoundedCornerShape(2.dp))
                                    .background(if (isSelected) DA.voltInk.copy(alpha = 0.25f + level * 0.15f) else heatFills[level]),
                            )
                            Text(
                                stringResource(R.string.ycal_month_active_days, summary.activeDays),
                                style = MaterialTheme.typography.labelSmall, maxLines = 1,
                                color = if (isSelected) DA.voltInk else DA.text2,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** One month as a Monday-first grid; each day is shaded like the heatmap and opens its sessions. */
@Composable
internal fun MonthGrid(calendar: YearCalendar, month: YearMonth, today: LocalDate, onDay: (LocalDate) -> Unit) {
    val cells = remember(month) { calendarMonthDays(month) }
    val fullDate = remember(Locale.getDefault()) { DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL) }
    DACard(Modifier.fillMaxWidth().scaleUp("ycal-grid-$month"), padding = 10.dp) {
        Text(
            month.format(com.dailyactive.ui.i18n.localDate("MMMM uuuu")),
            Modifier.padding(start = 6.dp, top = 4.dp, bottom = 6.dp),
            style = MaterialTheme.typography.titleMedium,
        )
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth()) {
                DayOfWeek.entries.forEach { weekday ->
                    Box(Modifier.weight(1f).padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                        Text(weekday.getDisplayName(TextStyle.SHORT, Locale.getDefault()), color = DA.text2, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            cells.chunked(7).forEach { week ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    week.forEach { date ->
                        val day = date?.let { calendar.day(it) }
                        if (date == null || day == null) {
                            Box(Modifier.weight(1f).aspectRatio(1f))
                        } else {
                            val isToday = date == today
                            val a11y = pluralStringResource(R.plurals.calendar_day_sessions, day.sessionCount, date.format(fullDate), day.sessionCount)
                            val shape = RoundedCornerShape(10.dp)
                            val fill = if (day.outlineOnly || day.level == 0) DA.surface2 else heatFill(day)
                            var cell = Modifier.weight(1f).aspectRatio(1f).testTag("ycal-day-${date.toEpochDay()}")
                                .clip(shape).background(fill)
                            if (day.outlineOnly) cell = cell.border(1.5.dp, outlineColor, shape)
                            if (isToday) cell = cell.border(1.5.dp, DA.text, shape)
                            Box(
                                cell.clickable(onClickLabel = stringResource(R.string.calendar_show_sessions)) { onDay(date) }
                                    .semantics { contentDescription = a11y },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    date.dayOfMonth.toString(), style = MaterialTheme.typography.labelLarge,
                                    color = when {
                                        day.level >= 3 && !day.outlineOnly -> DA.voltInk
                                        day.sessionCount > 0 || isToday -> DA.text
                                        else -> DA.text2
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
