package com.dailyactive.ui.yearcalendar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dailyactive.R
import com.dailyactive.data.ActivityType
import com.dailyactive.data.Session
import com.dailyactive.domain.CalendarDay
import com.dailyactive.domain.formatDistance
import com.dailyactive.domain.formatDuration
import com.dailyactive.ui.components.ActivityBadge
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.nav.Routes
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideUp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** One day's sessions, each linking to its detail, plus "Log activity" for that date. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CalendarDaySheet(
    nav: Nav,
    date: LocalDate,
    day: CalendarDay?,
    sessions: List<Session>,
    types: Map<String, ActivityType>,
    miles: Boolean,
    today: LocalDate,
    onDismiss: () -> Unit,
) {
    val sorted = remember(sessions) { sessions.sortedBy { it.startAt } }
    val timeFormat = remember { DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT) }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = DA.surface) {
        LazyColumn(
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item("title") {
                Column(Modifier.slideUp("ycal-sheet-title-$date"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)), style = MaterialTheme.typography.titleLarge)
                    if (day != null && day.activeSessions > 0) {
                        Text(
                            pluralStringResource(R.plurals.ycal_day_summary, day.sessionCount, formatDuration(day.activeSeconds), day.sessionCount),
                            style = MaterialTheme.typography.labelLarge, color = DA.volt,
                        )
                    }
                    if (day?.outlineOnly == true) {
                        Text(stringResource(R.string.ycal_day_outline_only), style = MaterialTheme.typography.bodySmall, color = DA.text2)
                    }
                }
            }
            if (sorted.isEmpty()) {
                item("empty") {
                    Text(stringResource(R.string.calendar_no_sessions_logged), Modifier.padding(vertical = 8.dp), color = DA.text2)
                }
            }
            items(sorted, key = { it.id }) { session ->
                val type = types[session.typeId]
                val start = Instant.ofEpochMilli(session.startAt).atZone(ZoneId.systemDefault()).format(timeFormat)
                val distance = session.distanceM?.takeIf { it > 0 }?.let { formatDistance(it, miles) }
                DACard(
                    Modifier.fillMaxWidth().scaleUp("ycal-sheet-${session.id}"),
                    onClick = {
                        onDismiss()
                        nav.sessionDetail(session.id)
                    },
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        ActivityBadge(type)
                        Column(Modifier.weight(1f)) {
                            Text(type?.name ?: session.typeId, style = MaterialTheme.typography.titleMedium)
                            Text(
                                listOfNotNull(start, formatDuration(session.durationSec), distance).joinToString("  ·  "),
                                style = MaterialTheme.typography.bodySmall, color = DA.text2,
                            )
                        }
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = DA.muted)
                    }
                }
            }
            item("log") {
                if (date.isAfter(today)) {
                    Text(stringResource(R.string.ycal_future_day), Modifier.padding(top = 8.dp), color = DA.text2,
                        style = MaterialTheme.typography.bodyMedium)
                } else {
                    Button(
                        onClick = {
                            onDismiss()
                            nav.to(Routes.LogOnDate(date.toEpochDay()))
                        },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp).scaleUp("ycal-sheet-log-$date"),
                        colors = ButtonDefaults.buttonColors(containerColor = DA.volt, contentColor = DA.voltInk),
                    ) {
                        Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                        Text(stringResource(R.string.ycal_log_for_day), Modifier.padding(start = 6.dp))
                    }
                }
            }
        }
    }
}
