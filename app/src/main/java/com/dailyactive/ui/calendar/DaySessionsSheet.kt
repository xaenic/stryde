package com.dailyactive.ui.calendar

import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dailyactive.data.ActivityType
import com.dailyactive.data.Session
import com.dailyactive.domain.formatDistance
import com.dailyactive.domain.formatDuration
import com.dailyactive.ui.components.ActivityBadge
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.scaleUp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DaySessionsSheet(
    nav: Nav,
    day: LocalDate,
    sessions: List<Session>,
    types: Map<String, ActivityType>,
    miles: Boolean,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = DA.surface) {
        Text(
            day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)),
            Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            style = MaterialTheme.typography.titleLarge,
        )
        if (sessions.isEmpty()) {
            Text(stringResource(R.string.calendar_no_sessions_logged), Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 28.dp), color = DA.text2)
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(sessions.sortedByDescending { it.startAt }, key = { it.id }) { session ->
                    val type = types[session.typeId]
                    val startTime = Instant.ofEpochMilli(session.startAt).atZone(ZoneId.systemDefault())
                        .format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
                    val distance = session.distanceM?.let { formatDistance(it, miles) }
                    DACard(
                        Modifier.fillMaxWidth().scaleUp(session.id),
                        onClick = {
                            onDismiss()
                            nav.editSession(session.id)
                        },
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            ActivityBadge(type)
                            Column(Modifier.weight(1f)) {
                                Text(type?.name ?: session.typeId, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    listOfNotNull(startTime, formatDuration(session.durationSec), distance).joinToString("  ·  "),
                                    style = MaterialTheme.typography.bodySmall, color = DA.text2,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
