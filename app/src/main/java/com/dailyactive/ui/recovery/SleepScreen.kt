package com.dailyactive.ui.recovery

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dailyactive.data.SleepEntry
import com.dailyactive.domain.SleepDefaults
import com.dailyactive.domain.clockOf
import com.dailyactive.domain.consistencyLabel
import com.dailyactive.domain.formatSleep
import com.dailyactive.domain.sleepConsistency
import com.dailyactive.domain.sleepHistory
import com.dailyactive.domain.sleepMinutes
import com.dailyactive.domain.weeklyAverageSleep
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.EmptyState
import com.dailyactive.ui.components.SectionHeader
import com.dailyactive.ui.components.StatTile
import com.dailyactive.ui.components.TileRow
import com.dailyactive.ui.goals.BackTopBar
import com.dailyactive.ui.home.BottomBarClearance
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideUp
import com.dailyactive.ui.wellness.rememberHaptics
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private const val NIGHTS = 14

/** Sleep: two weeks of nights against the 7–9 h band, the weekly average, consistency and every entry. */
@Composable
fun SleepScreen(nav: Nav) {
    val today = LocalDate.now()
    val data = rememberSleep(today)
    val graph = appGraph()
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val snackbar = remember { SnackbarHostState() }
    var adding by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }

    fun delete(entry: SleepEntry) = scope.launch {
        graph.sleep.delete(entry.id)
        haptics.press()
        val result = snackbar.showSnackbar("Night deleted", actionLabel = "Undo", duration = SnackbarDuration.Short)
        if (result == SnackbarResult.ActionPerformed) graph.sleep.restore(entry)
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            BackTopBar("Sleep", onBack = { nav.back() })
            if (data != null && data.entries.isEmpty()) {
                HealthSleepCard(Modifier.padding(horizontal = 20.dp).scaleUp("sleep-health"))
                EmptyState(
                    Icons.Rounded.Bedtime, "No nights logged yet",
                    "Log when you went to bed and woke up. Regular, 7–9 hour nights do more for recovery than anything else.",
                    Modifier.scaleUp("sleep-empty"),
                )
            } else if (data != null) {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = BottomBarClearance),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item("health") { HealthSleepCard(Modifier.scaleUp("sleep-health")) }
                    item("chart") {
                        val history = sleepHistory(data.nights, today, NIGHTS)
                        DACard(Modifier.fillMaxWidth().scaleUp("sleep-chart")) {
                            SectionHeader("Last two weeks", data.lastNight?.let { "Last night ${formatSleep(it.minutes)}" })
                            Spacer(Modifier.height(12.dp))
                            DayBars(
                                history.map { it.first }, history.map { (it.second?.minutes ?: 0) / 60f },
                                description = "Hours of sleep per night for the last $NIGHTS nights",
                                band = SleepDefaults.TARGET_MIN_MINUTES / 60f..SleepDefaults.TARGET_MAX_MINUTES / 60f,
                                color = DA.sky, hit = DA.volt,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text("Shaded: the 7–9 h target", style = MaterialTheme.typography.labelSmall, color = DA.muted)
                        }
                    }
                    item("stats") {
                        val avg = weeklyAverageSleep(data.nights, today)
                        val consistency = sleepConsistency(data.nights, today)
                        TileRow {
                            StatTile(avg?.let(::formatSleep) ?: "–", "7-night average", Modifier.weight(1f).scaleUp("sleep-avg"), accent = DA.sky)
                            StatTile(
                                consistency?.let { "$it" } ?: "–",
                                consistency?.let { "Consistency · ${consistencyLabel(it)}" } ?: "Consistency (3+ nights)",
                                Modifier.weight(1f).scaleUp("sleep-consistency"), accent = DA.volt,
                            )
                        }
                    }
                    item("history-h") { SectionHeader("Nights", modifier = Modifier.slideUp("sleep-history-h")) }
                    items(data.entries, key = { it.id }) { entry ->
                        NightRow(entry, Modifier.scaleUp("night-${entry.id}"), onEdit = { editingId = entry.id }) { delete(entry) }
                    }
                }
            }
        }
        ExtendedFloatingActionButton(
            onClick = { adding = true },
            icon = { Icon(Icons.Rounded.Add, null) },
            text = { Text("Log sleep") },
            containerColor = DA.volt, contentColor = DA.voltInk,
            modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(20.dp),
        )
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 88.dp))
    }
    val last = data?.nights?.firstOrNull()
    if (adding) SleepSheet({ adding = false }, lastBed = last?.let { clockOf(it.bedMinute) }, lastWake = last?.let { clockOf(it.wakeMinute) })
    editingId?.let { id ->
        val entry = data?.entries?.firstOrNull { it.id == id }
        if (entry != null) SleepSheet({ editingId = null }, editing = entry)
        else if (data != null) androidx.compose.runtime.LaunchedEffect(id) { editingId = null }
    }
}

private val NightFormat: DateTimeFormatter get() = com.dailyactive.ui.i18n.localDate("EEE d MMM")
private val ClockFormat: DateTimeFormatter get() = com.dailyactive.ui.i18n.localDate("HH:mm")

@Composable
private fun NightRow(entry: SleepEntry, modifier: Modifier, onEdit: () -> Unit, onDelete: () -> Unit) {
    val zone = ZoneId.systemDefault()
    val bed = Instant.ofEpochMilli(entry.bedAt).atZone(zone)
    val wake = Instant.ofEpochMilli(entry.wakeAt).atZone(zone)
    DACard(modifier.fillMaxWidth(), onClick = onEdit, padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Bedtime, null, tint = DA.sky, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(formatSleep(sleepMinutes(entry.bedAt, entry.wakeAt)), style = MaterialTheme.typography.titleMedium)
                Text(
                    "${LocalDate.ofEpochDay(entry.wakeDay).format(NightFormat)} · ${bed.format(ClockFormat)}–${wake.format(ClockFormat)}" +
                        if (entry.source == "health") " · Health Connect" else "",
                    style = MaterialTheme.typography.bodySmall, color = DA.muted,
                )
            }
            entry.quality?.let { q ->
                Icon(Icons.Rounded.Star, null, tint = DA.sunrise, modifier = Modifier.size(16.dp))
                Text(QualityLabels[q - 1], style = MaterialTheme.typography.labelMedium, color = DA.text2)
            }
            IconButton(onDelete) { Icon(Icons.Rounded.DeleteOutline, "Delete night", tint = DA.muted) }
        }
    }
}
