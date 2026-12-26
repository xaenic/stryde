package com.dailyactive.ui.wellness

import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.dailyactive.domain.stepProgress
import com.dailyactive.platform.steps.StepsState
import com.dailyactive.platform.steps.rememberSteps
import com.dailyactive.platform.steps.stepPermission
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.ProgressRing
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.EnterEasing
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.ms
import com.dailyactive.ui.theme.pop
import java.text.NumberFormat

/** Home card: today's steps on a ring toward the step goal, or a way to turn counting on. */
@Composable
fun StepsCard(goal: Int, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val steps = rememberSteps()
    val haptics = rememberHaptics()
    var denied by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        steps.refreshPermission()
        denied = !granted
        haptics.toggle(granted)
    }

    DACard(modifier.fillMaxWidth()) {
        // Health Connect's total (watch + phone) wins over the phone's own sensor when it has one.
        val healthSteps = com.dailyactive.ui.health.rememberHealthSteps()
        if (healthSteps != null) Counting(com.dailyactive.domain.preferredSteps(healthSteps, null) ?: 0, goal, loaded = true)
        else when (val s = steps.state) {
            is StepsState.Counting -> Counting(s.steps, goal, steps.loaded)
            StepsState.NeedsPermission -> Row(verticalAlignment = Alignment.CenterVertically) {
                WalkBadge()
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.well_steps_eyebrow), style = Eyebrow)
                    Text(
                        if (denied) stringResource(R.string.well_steps_denied)
                        else stringResource(R.string.well_steps_intro),
                        style = MaterialTheme.typography.bodyMedium, color = DA.text2,
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        {
                            if (denied || stepPermission == null) {
                                context.startActivity(
                                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                                )
                            } else launcher.launch(stepPermission)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = DA.volt, contentColor = DA.voltInk),
                    ) { Text(if (denied) stringResource(R.string.well_open_settings) else stringResource(R.string.well_count_my_steps)) }
                }
            }
            StepsState.Unsupported -> Row(verticalAlignment = Alignment.CenterVertically) {
                WalkBadge()
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.well_steps_eyebrow), style = Eyebrow)
                    Text(stringResource(R.string.well_no_step_sensor), style = MaterialTheme.typography.bodyMedium, color = DA.muted)
                }
            }
        }
    }
}

@Composable
private fun Counting(steps: Int, goal: Int, loaded: Boolean) {
    val speed = LocalSpeed.current
    // The number counts up with the ring instead of jumping.
    val shown by animateIntAsState(steps, tween(speed.ms(900).coerceAtLeast(1), easing = EnterEasing), label = "steps")
    val format = NumberFormat.getIntegerInstance()
    val reached = steps >= goal
    HapticOnIncrease(if (reached) 1 else 0, armed = loaded)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.well_steps_today), style = Eyebrow)
            Text(format.format(shown), style = MaterialTheme.typography.displaySmall, color = if (reached) DA.volt else DA.text)
            Text(stringResource(R.string.well_of_goal, format.format(goal)), style = MaterialTheme.typography.labelLarge, color = DA.text2)
            Spacer(Modifier.height(4.dp))
            Text(
                if (reached) stringResource(R.string.well_steps_goal_reached)
                else stringResource(R.string.well_to_go, format.format(goal - steps)),
                style = MaterialTheme.typography.labelMedium, color = DA.muted,
            )
        }
        ProgressRing(stepProgress(steps, goal), size = 96.dp, stroke = 10.dp, color = DA.sky) {
            Icon(
                Icons.AutoMirrored.Rounded.DirectionsWalk, null,
                tint = if (reached) DA.volt else DA.sky,
                modifier = Modifier.size(30.dp).pop(reached, reached),
            )
        }
    }
}

@Composable
private fun WalkBadge() {
    ProgressRing(0f, size = 52.dp, stroke = 5.dp, color = DA.sky) {
        Icon(Icons.AutoMirrored.Rounded.DirectionsWalk, null, tint = DA.sky, modifier = Modifier.size(24.dp))
    }
}
