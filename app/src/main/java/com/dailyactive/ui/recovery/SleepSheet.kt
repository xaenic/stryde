package com.dailyactive.ui.recovery

import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dailyactive.data.SleepEntry
import com.dailyactive.domain.formatSleep
import com.dailyactive.domain.nightTimes
import com.dailyactive.domain.sleepMinutes
import com.dailyactive.domain.validSleepSpan
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.wellness.rememberHaptics
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

val QualityLabels get() = listOf(appString(R.string.rec_poor), appString(R.string.rec_fair), "OK", appString(R.string.rec_good), appString(R.string.rec_great))

/**
 * Log (or edit, with [editing]) one night: which morning, bedtime, wake time and how it felt.
 * Bedtimes later than the wake time are taken as the evening before.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SleepSheet(onDismiss: () -> Unit, editing: SleepEntry? = null, lastBed: LocalTime? = null, lastWake: LocalTime? = null) {
    val graph = appGraph()
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now()
    fun local(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone)

    var wakeDay by rememberSaveable { mutableLongStateOf(editing?.wakeDay ?: today.toEpochDay()) }
    var bedMinute by rememberSaveable {
        mutableIntStateOf(editing?.let { local(it.bedAt).toLocalTime() }?.let { it.hour * 60 + it.minute } ?: lastBed?.let { it.hour * 60 + it.minute } ?: 23 * 60)
    }
    var wakeMinute by rememberSaveable {
        mutableIntStateOf(editing?.let { local(it.wakeAt).toLocalTime() }?.let { it.hour * 60 + it.minute } ?: lastWake?.let { it.hour * 60 + it.minute } ?: 7 * 60)
    }
    var quality by rememberSaveable { mutableIntStateOf(editing?.quality ?: 0) }
    var picking by rememberSaveable { mutableStateOf<String?>(null) }

    val bed = LocalTime.of(bedMinute / 60, bedMinute % 60)
    val wake = LocalTime.of(wakeMinute / 60, wakeMinute % 60)
    val (bedAt, wakeAt) = nightTimes(LocalDate.ofEpochDay(wakeDay), bed, wake, zone)
    val minutes = sleepMinutes(bedAt, wakeAt)
    val future = wakeAt > System.currentTimeMillis() + 5 * 60_000L
    val valid = validSleepSpan(bedAt, wakeAt) && !future

    fun save() {
        if (!valid) return
        scope.launch {
            graph.sleep.save(bedAt, wakeAt, quality.takeIf { it in 1..5 }, editing?.id ?: 0)
            haptics.confirm()
            sheet.hide()
            onDismiss()
        }
    }

    ModalBottomSheet(onDismiss, sheetState = sheet, containerColor = DA.surface) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).navigationBarsPadding()) {
            Text(stringResource(R.string.rec_sleep_eyebrow), style = Eyebrow)
            Text(if (editing == null) stringResource(R.string.rec_log_a_night) else stringResource(R.string.rec_edit_night), style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(14.dp))
            Text(stringResource(R.string.rec_woke_up_on), style = MaterialTheme.typography.labelLarge, color = DA.text2)
            Spacer(Modifier.height(6.dp))
            val days = (0L..6L).map { today.minusDays(it) }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(days, key = { it.toEpochDay() }) { day ->
                    FilterChip(
                        wakeDay == day.toEpochDay(), { wakeDay = day.toEpochDay(); haptics.tick() },
                        { Text(dayLabel(day, today)) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = DA.volt, selectedLabelColor = DA.voltInk),
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TimeTile(stringResource(R.string.rec_bedtime), clockLabel(bed), Icons.Rounded.Bedtime, DA.sky, Modifier.weight(1f)) { picking = "bed" }
                TimeTile(stringResource(R.string.rec_woke_up), clockLabel(wake), Icons.Rounded.WbSunny, DA.sunrise, Modifier.weight(1f)) { picking = "wake" }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                when {
                    future -> stringResource(R.string.rec_wake_in_future)
                    !validSleepSpan(bedAt, wakeAt) -> stringResource(R.string.rec_night_length)
                    else -> formatSleep(minutes)
                },
                style = if (valid) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.bodyMedium,
                color = if (valid) DA.text else DA.bad,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().pop(minutes),
            )
            Spacer(Modifier.height(14.dp))
            Text(stringResource(R.string.rec_how_did_you_sleep), style = MaterialTheme.typography.labelLarge, color = DA.text2)
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                QualityLabels.forEachIndexed { i, label ->
                    val value = i + 1
                    FilterChip(
                        quality == value, { quality = if (quality == value) 0 else value; haptics.tick() },
                        { Text(label, maxLines = 1) },
                        modifier = Modifier.weight(1f).pop(quality == value, quality == value),
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = DA.volt, selectedLabelColor = DA.voltInk),
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            Button(
                ::save, enabled = valid,
                colors = ButtonDefaults.buttonColors(containerColor = DA.volt, contentColor = DA.voltInk),
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text(stringResource(R.string.rec_save_sleep), style = MaterialTheme.typography.titleMedium) }
            Spacer(Modifier.height(16.dp))
        }
    }

    when (picking) {
        "bed" -> TimePickDialog(stringResource(R.string.rec_bedtime), bed, { picking = null }) { picking = null; bedMinute = it.hour * 60 + it.minute }
        "wake" -> TimePickDialog(stringResource(R.string.rec_wake_up_time), wake, { picking = null }) { picking = null; wakeMinute = it.hour * 60 + it.minute }
    }
}

private val DayFormat: DateTimeFormatter get() = com.dailyactive.ui.i18n.localDate("EEE d")

fun dayLabel(day: LocalDate, today: LocalDate): String = when (day) {
    today -> appString(R.string.tab_today)
    today.minusDays(1) -> appString(R.string.rec_yesterday)
    else -> day.format(DayFormat)
}

@Composable
private fun TimeTile(label: String, value: String, icon: ImageVector, tint: Color, modifier: Modifier, onClick: () -> Unit) {
    DACard(modifier, onClick = onClick, padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = DA.muted)
        }
        Text(value, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.pop(value))
    }
}
