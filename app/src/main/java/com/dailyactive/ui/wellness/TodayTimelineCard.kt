package com.dailyactive.ui.wellness

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dailyactive.data.ActivityType
import com.dailyactive.data.Session
import com.dailyactive.domain.formatDistance
import com.dailyactive.domain.formatDuration
import com.dailyactive.domain.todaySummary
import com.dailyactive.ui.Overview
import com.dailyactive.ui.components.ActivityBadge
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.ProgressBar
import com.dailyactive.ui.components.SectionHeader
import com.dailyactive.ui.components.tint
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.EnterEasing
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.ms
import com.dailyactive.ui.theme.pop
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * "Today": the day's sessions on a vertical timeline (a line joins their badges, drawn on as the card
 * appears), then counted minutes filling toward the active-day threshold.
 */
@Composable
fun TodayTimelineCard(state: Overview, nav: Nav, modifier: Modifier = Modifier) {
    val summary = remember(state.sessions, state.typesById, state.today, state.settings.activeDayMinutes) {
        todaySummary(state.sessions.map { it.session }, state.typesById, state.today.toEpochDay(), state.settings.activeDayMinutes)
    }
    HapticOnIncrease(if (summary.reached) 1 else 0, armed = state.loaded)
    DACard(modifier.fillMaxWidth()) {
        SectionHeader(
            stringResource(R.string.tab_today),
            when {
                summary.sessions.isEmpty() -> stringResource(R.string.history_nothing_logged_yet)
                else -> pluralStringResource(R.plurals.stats_sessions_count, summary.sessions.size, summary.sessions.size)
            },
        ) {
            if (summary.reached) {
                Icon(Icons.Rounded.CheckCircle, stringResource(R.string.settings_active_day), tint = DA.volt, modifier = Modifier.size(26.dp).pop(summary.reached, summary.reached))
            }
        }
        Spacer(Modifier.height(12.dp))
        if (summary.sessions.isEmpty()) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(DA.surface2)
                    .clickable(onClickLabel = stringResource(R.string.log_title)) { nav.logSession() }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(DA.volt), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Add, null, tint = DA.voltInk)
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    pluralStringResource(R.plurals.well_active_minutes_threshold, summary.thresholdMinutes, summary.thresholdMinutes),
                    style = MaterialTheme.typography.bodyMedium, color = DA.text2,
                )
            }
        } else {
            Timeline(summary.sessions, state, nav)
        }
        Spacer(Modifier.height(14.dp))
        Row {
            Text(
                if (summary.reached) stringResource(R.string.well_active_day_reached) else stringResource(R.string.well_min_to_active_day, summary.remaining),
                style = MaterialTheme.typography.labelMedium, color = if (summary.reached) DA.volt else DA.muted,
                modifier = Modifier.weight(1f),
            )
            Text(stringResource(R.string.home_min, summary.countedMinutes, summary.thresholdMinutes), style = MaterialTheme.typography.labelMedium)
        }
        Spacer(Modifier.height(6.dp))
        ProgressBar(summary.fraction, color = if (summary.reached) DA.volt else DA.sunrise)
    }
}

private val TimeFormat: DateTimeFormatter get() = com.dailyactive.ui.i18n.localDate("HH:mm")

@Composable
private fun Timeline(sessions: List<Session>, state: Overview, nav: Nav) {
    val speed = LocalSpeed.current
    // The connecting line draws down from the first badge to the last.
    val draw = remember { Animatable(if (speed == 0f) 1f else 0f) }
    LaunchedEffect(sessions.size) {
        if (speed == 0f) draw.snapTo(1f) else draw.animateTo(1f, tween(speed.ms(700), easing = EnterEasing))
    }
    val badge = 40.dp
    Column(
        Modifier.fillMaxWidth().drawBehind {
            if (sessions.size < 2) return@drawBehind
            val x = badge.toPx() / 2
            val top = badge.toPx() / 2
            val bottom = size.height - badge.toPx() / 2
            val end = top + (bottom - top) * draw.value
            drawLine(
                Brush.verticalGradient(listOf(DA.volt.copy(alpha = 0.7f), DA.sky.copy(alpha = 0.5f)), top, bottom),
                Offset(x, top), Offset(x, end), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round,
            )
        },
    ) {
        sessions.forEachIndexed { i, s ->
            if (i > 0) Spacer(Modifier.height(10.dp))
            TimelineRow(s, state.typesById[s.typeId], state.settings.useMiles, badge) { nav.sessionDetail(s.id) }
        }
    }
}

@Composable
private fun TimelineRow(s: Session, type: ActivityType?, miles: Boolean, badge: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    val time = Instant.ofEpochMilli(s.startAt).atZone(ZoneId.systemDefault()).toLocalTime().format(TimeFormat)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // An opaque disc under the tinted badge so the timeline line doesn't show through it.
        Box(Modifier.size(badge).clip(CircleShape).background(DA.surface)) { ActivityBadge(type, size = badge) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(type?.name ?: stringResource(R.string.home_activity), style = MaterialTheme.typography.titleSmall)
            val extra = listOfNotNull(
                time,
                s.distanceM?.let { formatDistance(it, miles) },
                if (type?.countsAsActive == false) stringResource(R.string.types_not_counted) else null,
            )
            Text(extra.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = DA.muted)
        }
        Text(formatDuration(s.durationSec), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = type?.tint ?: DA.text)
    }
}
