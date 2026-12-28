package com.dailyactive.ui.settings

import com.dailyactive.ui.components.tabular
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.data.AppSettings
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.components.ActivityBadge
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.SectionHeader
import com.dailyactive.ui.goals.TypeGoalsGroup
import com.dailyactive.ui.goals.WeeklyPlanGroup
import com.dailyactive.ui.home.BottomBarClearance
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideUp
import com.dailyactive.ui.wellness.WellnessSettings
import com.dailyactive.ui.wellness.rememberHaptics
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(nav: Nav) {
    val graph = appGraph()
    val cloudConfig by graph.cloud.configuration.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(graph.cloud) { graph.cloud.refreshConfig() }
    val scope = rememberCoroutineScope()
    val state by overviewViewModel().state.collectAsStateWithLifecycle()
    val s = state.settings
    fun update(f: (AppSettings) -> AppSettings) = scope.launch { graph.settings.update(f) }
    val haptics = rememberHaptics()

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = BottomBarClearance),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.slideUp("settings-title")) }
        if (cloudConfig != null) item("cloud") { com.dailyactive.ui.social.CloudSettings(nav) }

        item {
            Group(stringResource(R.string.settings_you), Modifier.scaleUp("g-you")) {
                // Local copy while typing, so the DataStore round trip never moves the cursor.
                var name by remember(state.loaded) { mutableStateOf(s.name) }
                OutlinedTextField(
                    name, { v -> name = v; update { it.copy(name = v) } }, label = { Text(stringResource(R.string.settings_your_name)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.settings_distance_units), style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf(false to stringResource(R.string.settings_kilometres), true to stringResource(R.string.settings_miles)).forEachIndexed { i, (miles, label) ->
                        SegmentedButton(s.useMiles == miles, { haptics.tick(); update { it.copy(useMiles = miles) } }, SegmentedButtonDefaults.itemShape(i, 2)) { Text(label) }
                    }
                }
            }
        }

        item("appearance") { com.dailyactive.ui.appearance.AppearanceSettings(s, Modifier.scaleUp("g-appearance")) }
        item("home-layout") { com.dailyactive.ui.home.HomeLayoutSettingsEntry(Modifier.scaleUp("g-home-layout")) }
        item("map-style") { com.dailyactive.ui.map.MapStyleSettings(Modifier.scaleUp("g-map-style")) }

        item {
            Group(stringResource(R.string.settings_goals), Modifier.scaleUp("g-goals")) {
                Stepper(stringResource(R.string.settings_active_day), stringResource(R.string.settings_minutes_value, s.activeDayMinutes), { update { it.copy(activeDayMinutes = (it.activeDayMinutes - 5).coerceAtLeast(5)) } }) {
                    update { it.copy(activeDayMinutes = (it.activeDayMinutes + 5).coerceAtMost(240)) }
                }
                Stepper(stringResource(R.string.settings_active_days_per_week), "${s.weeklyGoalDays}", { update { it.copy(weeklyGoalDays = (it.weeklyGoalDays - 1).coerceAtLeast(1)) } }) {
                    update { it.copy(weeklyGoalDays = (it.weeklyGoalDays + 1).coerceAtMost(7)) }
                }
                Stepper(stringResource(R.string.settings_minutes_per_week), "${s.weeklyGoalMinutes}", { update { it.copy(weeklyGoalMinutes = (it.weeklyGoalMinutes - 15).coerceAtLeast(15)) } }) {
                    update { it.copy(weeklyGoalMinutes = (it.weeklyGoalMinutes + 15).coerceAtMost(2000)) }
                }
                Stepper(stringResource(R.string.settings_active_days, s.goalYear), "${s.yearGoalDays}", { update { it.copy(yearGoalDays = (it.yearGoalDays - 10).coerceAtLeast(10)) } }) {
                    update { it.copy(yearGoalDays = (it.yearGoalDays + 10).coerceAtMost(366)) }
                }
                Stepper(stringResource(R.string.settings_distance, s.goalYear), stringResource(R.string.settings_km, s.yearGoalKm), { update { it.copy(yearGoalKm = (it.yearGoalKm - 50).coerceAtLeast(50)) } }) {
                    update { it.copy(yearGoalKm = (it.yearGoalKm + 50).coerceAtMost(20000)) }
                }
            }
        }

        item { TypeGoalsGroup(Modifier.scaleUp("g-type-goals")) }
        item { WeeklyPlanGroup(Modifier.scaleUp("g-plan")) }

        item {
            Group(stringResource(R.string.settings_activities), Modifier.scaleUp("g-types")) {
                state.types.forEach { type ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        ActivityBadge(type, size = 36.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(type.name, style = MaterialTheme.typography.titleSmall)
                            if (!type.countsAsActive) Text(stringResource(R.string.settings_logged_not_counted_toward_streaks), style = MaterialTheme.typography.bodySmall, color = DA.muted)
                        }
                        Switch(
                            type.enabled, { on -> haptics.toggle(on); scope.launch { graph.types.save(type.copy(enabled = on)) } },
                            colors = com.dailyactive.ui.theme.daSwitchColors(),
                        )
                    }
                }
                TextButton({ nav.activityTypes() }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.settings_edit_activity_types), color = DA.volt) }
            }
        }

        item {
            Group(stringResource(R.string.settings_motion), Modifier.scaleUp("g-motion")) {
                Text(stringResource(R.string.settings_animation_speed), style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                val options = listOf(0f to stringResource(R.string.settings_off), 0.5f to stringResource(R.string.settings_fast), 1f to stringResource(R.string.settings_normal), 1.5f to stringResource(R.string.settings_relaxed))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    options.forEachIndexed { i, (v, label) ->
                        SegmentedButton(s.animationSpeed == v, { haptics.tick(); update { it.copy(animationSpeed = v) } }, SegmentedButtonDefaults.itemShape(i, options.size)) { Text(label) }
                    }
                }
            }
        }

        item("coaching") { com.dailyactive.coach.CoachSettingsCard(s.useMiles) }
        item("reminders") { RemindersSettings(s) }
        item("data") { DataSettings() }
        item("wellness") { WellnessSettings(s, nav, Modifier.scaleUp("g-wellness")) }
        item("recovery") { com.dailyactive.ui.recovery.RecoverySettings(nav, Modifier.scaleUp("g-recovery")) }
        item("watches") { com.dailyactive.zepp.WatchesSettings(Modifier.scaleUp("g-watches")) }
        item("safety") { com.dailyactive.ui.safety.SafetySettingsEntry(nav, Modifier.scaleUp("g-safety")) }
        item("background") { com.dailyactive.platform.background.BackgroundSettings(Modifier.scaleUp("g-background")) }
        item("health") { com.dailyactive.ui.health.HealthConnectSettings(nav, Modifier.scaleUp("g-health")) }
        item("garage") { com.dailyactive.ui.garage.GarageSettingsEntry(nav, Modifier.scaleUp("g-garage")) }
        item("about") { Group(stringResource(R.string.settings_about), Modifier.scaleUp("g-about")) { com.dailyactive.ui.update.AboutUpdatesContent() } }
    }
}

@Composable
fun Group(title: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    DACard(modifier.fillMaxWidth()) {
        SectionHeader(title)
        Spacer(Modifier.height(12.dp))
        content()
    }
}

@Composable
fun Stepper(label: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    val haptics = rememberHaptics()
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(end = 8.dp))
        FilledTonalIconButton({ haptics.tick(); onMinus() }) { Icon(Icons.Rounded.Remove, stringResource(R.string.action_less)) }
        Text(value, style = MaterialTheme.typography.titleSmall.tabular(), modifier = Modifier.width(72.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        FilledTonalIconButton({ haptics.tick(); onPlus() }) { Icon(Icons.Rounded.Add, stringResource(R.string.action_more)) }
    }
}
