package com.dailyactive.coach

import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.ms
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun StartCountdown(cancel: () -> Unit, start: () -> Unit) {
    val onStart by rememberUpdatedState(start)
    val tones = remember { CoachTones() }
    val scale = remember { Animatable(1f) }
    var number by remember { mutableIntStateOf(3) }
    val speed = LocalSpeed.current
    val motionMs by rememberUpdatedState(speed.ms(340))
    DisposableEffect(tones) { onDispose { tones.close() } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { cancel() }

    LaunchedEffect(Unit) {
        for (step in 3 downTo 1) {
            number = step
            tones.beep(last = step == 1)
            if (motionMs > 0) {
                scale.snapTo(0.66f)
                launch { scale.animateTo(1f, tween(motionMs)) }
            }
            delay(1000)
        }
        onStart()
    }

    Dialog(onDismissRequest = cancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxSize().background(DA.surface),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(R.string.coach_get_ready), style = MaterialTheme.typography.titleLarge)
            Text(
                number.toString(),
                Modifier.graphicsLayer {
                    scaleX = if (speed > 0) scale.value else 1f
                    scaleY = scaleX
                },
                color = DA.volt,
                style = MaterialTheme.typography.displayLarge,
            )
            TextButton(cancel) { Text(stringResource(R.string.action_cancel)) }
        }
    }
}
