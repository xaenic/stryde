package com.dailyactive.ui.recovery

import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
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
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.data.HydrationSettings
import com.dailyactive.data.WaterEntry
import com.dailyactive.domain.HydrationDefaults
import com.dailyactive.domain.clampWaterGoal
import com.dailyactive.domain.daysOnTarget
import com.dailyactive.domain.formatWater
import com.dailyactive.domain.hydrationProgress
import com.dailyactive.domain.waterHistory
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.EmptyState
import com.dailyactive.ui.components.SectionHeader
import com.dailyactive.ui.components.StatTile
import com.dailyactive.ui.components.TileRow
import com.dailyactive.ui.goals.BackTopBar
import com.dailyactive.ui.home.BottomBarClearance
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.settings.Stepper
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideIn
import com.dailyactive.ui.theme.slideUp
import com.dailyactive.ui.wellness.rememberHaptics
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val Intervals = listOf(60 to "1 h", 90 to "1.5 h", 120 to "2 h", 180 to "3 h")
private const val HISTORY_DAYS = 14

/** Water: today's bottle and drinks, two weeks of history, the goal and reminders. */
@Composable
fun HydrationScreen(nav: Nav) {
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    val data = rememberHydration(overview)
    val graph = appGraph()
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val snackbar = remember { SnackbarHostState() }
    var custom by rememberSaveable { mutableStateOf(false) }

    fun add(ml: Int) {
        haptics.confirm()
        scope.launch { graph.hydration.add(ml) }
    }

    fun delete(entry: WaterEntry) = scope.launch {
        graph.hydration.delete(entry.id)
        haptics.press()
        val result = snackbar.showSnackbar(appString(R.string.rec_drink_removed), actionLabel = appString(R.string.action_undo), duration = SnackbarDuration.Short)
        if (result == SnackbarResult.ActionPerformed) graph.hydration.restore(entry)
    }

    fun update(f: (HydrationSettings) -> HydrationSettings) = scope.launch { graph.hydration.update(f) }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            BackTopBar(stringResource(R.string.rec_water), onBack = { nav.back() })
            if (data == null) return@Column
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = BottomBarClearance),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item("hero") { Hero(data, Modifier.scaleUp("water-hero"), onAdd = ::add, onCustom = { custom = true }) }
                item("history") { History(data, Modifier.scaleUp("water-history")) }
                item("today-h") { SectionHeader(stringResource(R.string.rec_todays_drinks), modifier = Modifier.slideUp("water-today-h")) }
                if (data.todayEntries.isEmpty()) {
                    item("today-empty") {
                        EmptyState(
                            Icons.Rounded.WaterDrop, stringResource(R.string.rec_nothing_yet_today),
                            stringResource(R.string.rec_drinks_empty_body),
                            Modifier.scaleUp("water-empty"),
                        )
                    }
                } else {
                    items(data.todayEntries, key = { it.id }) { entry ->
                        DrinkRow(entry, Modifier.scaleUp("drink-${entry.id}")) { delete(entry) }
                    }
                }
                item("goal") { GoalSettings(data, ::update, Modifier.scaleUp("water-goal")) }
                item("reminders") { ReminderSettings(data.settings, ::update, Modifier.scaleUp("water-reminders")) }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 24.dp))
    }
    if (custom && data != null) WaterAmountSheet(data.settings.glassMl, onDismiss = { custom = false }) { ml ->
        custom = false
        add(ml)
    }
}

@Composable
private fun Hero(data: HydrationData, modifier: Modifier, onAdd: (Int) -> Unit, onCustom: () -> Unit) {
    val reached = data.todayMl >= data.goalMl
    DACard(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            WaterBottle(
                hydrationProgress(data.todayMl, data.goalMl), Modifier.size(width = 96.dp, height = 160.dp), reached,
                description = stringResource(R.string.rec_bottle_a11y, formatWater(data.todayMl), formatWater(data.goalMl)),
            )
            Spacer(Modifier.width(20.dp))
            Column(Modifier.weight(1f)) {
                SectionHeader(stringResource(R.string.tab_today), formatWater(data.todayMl))
                Text(stringResource(R.string.well_of_goal, formatWater(data.goalMl)), style = MaterialTheme.typography.labelLarge, color = DA.text2)
                Spacer(Modifier.height(4.dp))
                Text(
                    "${(hydrationProgress(data.todayMl, data.goalMl) * 100).toInt()}%",
                    style = MaterialTheme.typography.headlineSmall, color = if (reached) DA.volt else DA.sky,
                    modifier = Modifier.pop(reached, reached),
                )
                if (data.activeBonus) {
                    Text(
                        stringResource(R.string.rec_extra_added, formatWater(data.settings.activeExtraMl)),
                        style = MaterialTheme.typography.labelMedium, color = DA.muted,
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth().slideIn("water-adds"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(data.settings.glassMl, data.settings.bottleMl).forEach { ml ->
                FilterChip(
                    false, { onAdd(ml) }, { Text("+${formatWater(ml)}") },
                    leadingIcon = { Icon(Icons.Rounded.WaterDrop, null, Modifier.size(16.dp), tint = DA.sky) },
                )
            }
            FilterChip(false, onCustom, { Text(stringResource(R.string.rec_custom)) })
        }
    }
}

@Composable
private fun History(data: HydrationData, modifier: Modifier) {
    val history = waterHistory(data.byDay, data.today, HISTORY_DAYS)
    val logged = history.filter { it.second > 0 }
    DACard(modifier.fillMaxWidth()) {
        SectionHeader(stringResource(R.string.rec_last_two_weeks), if (logged.isEmpty()) stringResource(R.string.rec_no_water_yet) else null)
        Spacer(Modifier.height(12.dp))
        DayBars(
            history.map { it.first }, history.map { it.second.toFloat() },
            description = stringResource(R.string.rec_water_chart_a11y, HISTORY_DAYS),
            goal = { i -> data.goalOn(history[i].first).toFloat() },
        )
        Spacer(Modifier.height(12.dp))
        TileRow {
            StatTile(
                "${daysOnTarget(history) { data.goalOn(it) }}/$HISTORY_DAYS", stringResource(R.string.rec_days_on_target),
                Modifier.weight(1f), accent = DA.volt,
            )
            StatTile(
                if (logged.isEmpty()) "–" else formatWater(logged.sumOf { it.second } / logged.size), stringResource(R.string.rec_average_logged_day),
                Modifier.weight(1f), accent = DA.sky,
            )
        }
    }
}

private val TimeFormat: DateTimeFormatter get() = com.dailyactive.ui.i18n.localDate("HH:mm")

@Composable
private fun DrinkRow(entry: WaterEntry, modifier: Modifier, onDelete: () -> Unit) {
    DACard(modifier.fillMaxWidth(), padding = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.WaterDrop, null, tint = DA.sky, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Text(formatWater(entry.ml), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text(
                Instant.ofEpochMilli(entry.at).atZone(ZoneId.systemDefault()).format(TimeFormat),
                style = MaterialTheme.typography.bodySmall, color = DA.muted,
            )
            IconButton(onDelete) { Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.rec_remove_drink), tint = DA.muted) }
        }
    }
}

@Composable
private fun GoalSettings(data: HydrationData, update: (((HydrationSettings) -> HydrationSettings)) -> Unit, modifier: Modifier) {
    val s = data.settings
    val base = if (s.goalOverrideMl > 0) clampWaterGoal(s.goalOverrideMl) else data.suggestedMl
    DACard(modifier.fillMaxWidth()) {
        SectionHeader(stringResource(R.string.rec_goal))
        Text(
            when {
                s.goalOverrideMl > 0 -> stringResource(R.string.rec_goal_custom_note, formatWater(data.suggestedMl))
                data.usesWeight -> stringResource(R.string.rec_goal_weight_note)
                else -> stringResource(R.string.rec_goal_default_note)
            },
            style = MaterialTheme.typography.bodySmall, color = DA.muted,
        )
        Spacer(Modifier.height(6.dp))
        Stepper(stringResource(R.string.rec_daily_goal), formatWater(base), { update { it.copy(goalOverrideMl = clampWaterGoal(base - 250)) } }) {
            update { it.copy(goalOverrideMl = clampWaterGoal(base + 250)) }
        }
        if (s.goalOverrideMl > 0) {
            TextButton({ update { it.copy(goalOverrideMl = 0) } }) { Text(stringResource(R.string.rec_use_the_suggested_goal), color = DA.volt) }
        }
        Stepper(
            stringResource(R.string.rec_extra_on_active_days), if (s.activeExtraMl == 0) stringResource(R.string.settings_off) else "+${formatWater(s.activeExtraMl)}",
            { update { it.copy(activeExtraMl = (it.activeExtraMl - 250).coerceAtLeast(0)) } },
        ) { update { it.copy(activeExtraMl = (it.activeExtraMl + 250).coerceAtMost(1500)) } }
        Stepper(stringResource(R.string.rec_glass), formatWater(s.glassMl), { update { it.copy(glassMl = (it.glassMl - 50).coerceAtLeast(100)) } }) {
            update { it.copy(glassMl = (it.glassMl + 50).coerceAtMost(600)) }
        }
        Stepper(stringResource(R.string.rec_bottle), formatWater(s.bottleMl), { update { it.copy(bottleMl = (it.bottleMl - 50).coerceAtLeast(250)) } }) {
            update { it.copy(bottleMl = (it.bottleMl + 50).coerceAtMost(HydrationDefaults.MAX_GOAL_ML / 2)) }
        }
    }
}

@Composable
private fun ReminderSettings(s: HydrationSettings, update: (((HydrationSettings) -> HydrationSettings)) -> Unit, modifier: Modifier) {
    val gate = rememberNotificationGate()
    val haptics = rememberHaptics()
    var picking by rememberSaveable { mutableStateOf<String?>(null) }
    val start = LocalTime.of(s.startMinute / 60, s.startMinute % 60)
    val end = LocalTime.of(s.endMinute / 60, s.endMinute % 60)

    DACard(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                SectionHeader(stringResource(R.string.rec_reminders))
                Text(
                    stringResource(R.string.rec_reminders_body),
                    style = MaterialTheme.typography.bodySmall, color = DA.muted,
                )
            }
            Switch(
                s.remindersEnabled,
                { on ->
                    haptics.toggle(on)
                    if (!on) update { it.copy(remindersEnabled = false) }
                    else gate.request { update { it.copy(remindersEnabled = true) } }
                },
                colors = SwitchDefaults.colors(checkedTrackColor = DA.volt, checkedThumbColor = DA.voltInk),
                modifier = Modifier.pop(s.remindersEnabled),
            )
        }
        if (s.remindersEnabled && !gate.allowed) {
            Text(stringResource(R.string.rec_notifications_off), style = MaterialTheme.typography.bodySmall, color = DA.bad)
            TextButton(gate.openSettings) { Text(stringResource(R.string.rec_open_notification_settings), color = DA.volt) }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.rec_waking_hours), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            TextButton({ picking = "start" }) { Text(clockLabel(start), color = DA.volt) }
            Text("–", color = DA.muted)
            TextButton({ picking = "end" }) { Text(clockLabel(end), color = DA.volt) }
        }
        Text(stringResource(R.string.rec_every), style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Intervals.forEach { (minutes, label) ->
                FilterChip(
                    s.intervalMinutes == minutes, { haptics.tick(); update { it.copy(intervalMinutes = minutes) } }, { Text(label) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = DA.volt, selectedLabelColor = DA.voltInk),
                )
            }
        }
    }

    when (picking) {
        "start" -> TimePickDialog(stringResource(R.string.rec_reminders_start), start, { picking = null }) { t ->
            picking = null
            val m = t.hour * 60 + t.minute
            update { it.copy(startMinute = m, endMinute = if (it.endMinute <= m) (m + 60).coerceAtMost(23 * 60 + 59) else it.endMinute) }
        }
        "end" -> TimePickDialog(stringResource(R.string.rec_reminders_end), end, { picking = null }) { t ->
            picking = null
            val m = t.hour * 60 + t.minute
            update { it.copy(endMinute = m, startMinute = if (it.startMinute >= m) (m - 60).coerceAtLeast(0) else it.startMinute) }
        }
    }
}
