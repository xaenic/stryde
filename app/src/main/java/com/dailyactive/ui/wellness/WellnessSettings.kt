package com.dailyactive.ui.wellness

import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dailyactive.data.AppSettings
import com.dailyactive.domain.OnboardingGoals
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.nav.Routes
import com.dailyactive.ui.settings.Group
import com.dailyactive.ui.settings.Stepper
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.pop
import kotlinx.coroutines.launch
import java.text.NumberFormat

/** Settings → Wellness: step goal, body weight, haptics, and replaying the welcome tour. */
@Composable
fun WellnessSettings(settings: AppSettings, nav: Nav, modifier: Modifier = Modifier) {
    val graph = appGraph()
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    fun update(f: (AppSettings) -> AppSettings) = scope.launch { graph.settings.update(f) }
    val goal = OnboardingGoals.stepGoal

    Group(stringResource(R.string.well_wellness), modifier) {
        Stepper(
            stringResource(R.string.well_daily_step_goal), NumberFormat.getIntegerInstance().format(settings.stepGoal),
            { update { it.copy(stepGoal = goal.minus(it.stepGoal)) } },
        ) { update { it.copy(stepGoal = goal.plus(it.stepGoal)) } }
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.well_haptics), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.well_haptics_body), style = MaterialTheme.typography.bodySmall, color = DA.muted)
            }
            Switch(
                settings.hapticsEnabled,
                { on ->
                    // Play the "on" buzz even though the setting is still off at this moment.
                    if (on) haptics.forceToggle(true)
                    update { it.copy(hapticsEnabled = on) }
                },
                colors = SwitchDefaults.colors(checkedTrackColor = DA.volt, checkedThumbColor = DA.voltInk),
                modifier = Modifier.pop(settings.hapticsEnabled),
            )
        }
        TextButton({ nav.to(Routes.Weight) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.well_body_weight_log), color = DA.volt) }
        TextButton(
            { update { it.copy(onboardingDone = false) } },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.well_show_tour), color = DA.text2) }
    }
}
