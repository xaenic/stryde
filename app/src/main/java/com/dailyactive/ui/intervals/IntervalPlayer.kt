package com.dailyactive.ui.intervals

import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.dailyactive.coach.IntervalPlayback
import com.dailyactive.coach.IntervalPlaybackControl
import com.dailyactive.coach.IntervalService
import com.dailyactive.domain.PhaseKind
import com.dailyactive.platform.tracking.trackingClock
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.MoveEasing
import com.dailyactive.ui.theme.ms
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.scaleUp

@Composable
internal fun IntervalPlayer(nav: Nav, state: IntervalPlayback) {
    val context = LocalContext.current
    val phase = state.phase
    var confirmEnd by rememberSaveable { mutableStateOf(false) }
    fun command(action: String) = IntervalPlaybackControl.command(context, action)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(state.plan.name, style = MaterialTheme.typography.headlineMedium)
        if (phase != null) {
            val (label, tint) = when (phase.kind) {
                PhaseKind.WARMUP -> stringResource(R.string.intv_warm_up) to DA.sunrise
                PhaseKind.WORK -> stringResource(R.string.intv_work) to DA.volt
                PhaseKind.REST -> stringResource(R.string.intv_rest) to DA.sky
                PhaseKind.COOLDOWN -> stringResource(R.string.intv_cool_down) to DA.good
            }
            val speed = LocalSpeed.current
            val target = state.remainingMs.toFloat() / phase.millis
            val fill by animateFloatAsState(
                target,
                animationSpec = if (speed == 0f || state.paused) snap() else tween(speed.ms(135), easing = MoveEasing),
                label = stringResource(R.string.intv_phase_progress),
            )
            Box(Modifier.size(252.dp).scaleUp("interval-ring"), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize().padding(9.dp)) {
                    val stroke = Stroke(10.dp.toPx(), cap = StrokeCap.Round)
                    drawArc(DA.surface3, -90f, 360f, false, style = stroke)
                    if (fill > 0f) drawArc(tint, -90f, 360f * fill, false, style = stroke)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(label, Modifier.pop(state.phaseIndex), style = Eyebrow, color = tint)
                    Text(trackingClock(state.secondsLeft * 1000), style = MaterialTheme.typography.displayMedium)
                    if (phase.round > 0) Text(stringResource(R.string.intv_round_of, phase.round, state.plan.rounds), color = DA.text2)
                    if (state.paused) Text(stringResource(R.string.intv_paused), color = DA.sunrise)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button({ command(IntervalService.TOGGLE) }, Modifier.pop(state.paused)) {
                    Text(if (state.paused) stringResource(R.string.action_resume) else stringResource(R.string.action_pause))
                }
                OutlinedButton({ command(IntervalService.SKIP) }) { Text(stringResource(R.string.intv_skip_phase)) }
            }
            TextButton({ confirmEnd = true }) { Text(stringResource(R.string.intv_end_workout), color = DA.bad) }
        } else {
            val id = state.savedId
            when {
                id != null -> {
                    Text(stringResource(R.string.intv_workout_saved), color = DA.good)
                    Button({ IntervalPlaybackControl.publish(null); nav.sessionDetail(id) }) { Text(stringResource(R.string.intv_view_session)) }
                    TextButton({ IntervalPlaybackControl.publish(null) }) { Text(stringResource(R.string.intv_new_workout)) }
                }
                state.saving -> Text(stringResource(R.string.intv_saving_workout), color = DA.text2)
                else -> {
                    state.error?.let { Text(it, color = DA.bad) }
                    Button({ command(IntervalService.RETRY) }) { Text(stringResource(R.string.intv_retry_save)) }
                }
            }
        }
    }

    if (confirmEnd && phase != null) AlertDialog(
        onDismissRequest = { confirmEnd = false },
        title = { Text(stringResource(R.string.intv_end_this_workout)) },
        text = { Text(stringResource(R.string.intv_end_body)) },
        confirmButton = { TextButton({ confirmEnd = false; command(IntervalService.END) }) { Text(stringResource(R.string.intv_end_workout)) } },
        dismissButton = { TextButton({ confirmEnd = false }) { Text(stringResource(R.string.timer_keep_going)) } },
    )
}
