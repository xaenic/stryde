package com.dailyactive.ui.timer

import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.domain.Stopwatch
import com.dailyactive.domain.formatClock
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.EnterEasing
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.Smooth
import com.dailyactive.ui.theme.ms
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideUp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

/** The persisted stopwatch (see TimerRepository); idle until the first value arrives. */
@Composable
fun rememberStopwatch(): Stopwatch {
    val watch by appGraph().timer.stopwatch.collectAsStateWithLifecycle(Stopwatch())
    return watch
}

/**
 * Wall-clock now, refreshed every frame while [ticking] (smooth ring), or once a second when
 * motion is off or [smooth] is false.
 */
@Composable
fun rememberNow(ticking: Boolean, smooth: Boolean = true): Long {
    val speed = LocalSpeed.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(ticking, smooth && speed > 0f) {
        now = System.currentTimeMillis()
        while (ticking) {
            if (smooth && speed > 0f) withFrameMillis { } else delay(1000 - now % 1000)
            now = System.currentTimeMillis()
        }
    }
    return now
}

@Composable
fun TimerScreen(nav: Nav) {
    val graph = appGraph()
    val scope = rememberCoroutineScope()
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    val watch = rememberStopwatch()
    val now = rememberNow(watch.running)
    val elapsed = watch.elapsedMs(now)
    val goalMs = overview.settings.activeDayMinutes.coerceAtLeast(1) * 60_000L
    var confirmReset by remember { mutableStateOf(false) }

    fun finish() {
        val t = System.currentTimeMillis()
        val startAt = watch.startedAt
        val seconds = watch.loggedSeconds(t)
        scope.launch {
            graph.timer.reset()
            nav.finishTimer(startAt, seconds)
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back)) }
            Text(stringResource(R.string.timer_timer), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            if (watch.active) TextButton({ confirmReset = true }) { Text(stringResource(R.string.action_discard), color = DA.muted) }
        }

        Column(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            val status = when {
                watch.paused -> "PAUSED"
                watch.running -> "RECORDING"
                else -> stringResource(R.string.timer_ready)
            }
            Text(status, style = Eyebrow.copy(color = if (watch.paused) DA.sunrise else DA.volt), modifier = Modifier.slideUp("timer-status"))
            Spacer(Modifier.height(20.dp))
            TimerRing(elapsed, goalMs, watch, Modifier.scaleUp("timer-ring")) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(formatClock(elapsed), style = MaterialTheme.typography.displayLarge)
                    val goalMin = overview.settings.activeDayMinutes
                    Text(
                        if (elapsed >= goalMs) stringResource(R.string.timer_goal_reached) else stringResource(R.string.timer_goal_hint, goalMin),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (elapsed >= goalMs) DA.volt else DA.muted,
                    )
                }
            }
            Spacer(Modifier.height(32.dp))
            Text(
                stringResource(R.string.timer_note),
                style = MaterialTheme.typography.bodySmall, color = DA.muted,
                modifier = Modifier.padding(horizontal = 24.dp).slideUp("timer-hint"),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }

        Row(
            Modifier.fillMaxWidth().padding(20.dp).slideUp("timer-controls"),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when {
                !watch.active -> BigButton(stringResource(R.string.action_start), Icons.Rounded.PlayArrow, primary = true, Modifier.weight(1f)) {
                    scope.launch { graph.timer.start() }
                }
                else -> {
                    if (watch.running) BigButton(stringResource(R.string.action_pause), Icons.Rounded.Pause, primary = false, Modifier.weight(1f)) {
                        scope.launch { graph.timer.pause() }
                    } else BigButton(stringResource(R.string.action_resume), Icons.Rounded.PlayArrow, primary = false, Modifier.weight(1f)) {
                        scope.launch { graph.timer.resume() }
                    }
                    BigButton(stringResource(R.string.timer_finish), Icons.Rounded.Flag, primary = true, Modifier.weight(1f)) { finish() }
                }
            }
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text(stringResource(R.string.timer_discard_this_timer)) },
            text = { Text(stringResource(R.string.timer_wont_be_logged, formatClock(elapsed))) },
            confirmButton = { TextButton({ confirmReset = false; scope.launch { graph.timer.reset() } }) { Text(stringResource(R.string.action_discard), color = DA.bad) } },
            dismissButton = { TextButton({ confirmReset = false }) { Text(stringResource(R.string.timer_keep_going)) } },
        )
    }
}

@Composable
private fun BigButton(label: String, icon: ImageVector, primary: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Button(
        onClick,
        colors = if (primary) ButtonDefaults.buttonColors(containerColor = DA.volt, contentColor = DA.voltInk)
        else ButtonDefaults.buttonColors(containerColor = DA.surface2, contentColor = DA.text),
        modifier = modifier.height(60.dp).pop(label),
    ) {
        Icon(icon, null)
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.titleMedium)
    }
}

/**
 * The big ring: fills toward the active-day goal, then laps again in sunrise. A dot orbits once a
 * minute so it visibly moves while recording. The arc grows in from zero on first show.
 */
@Composable
private fun TimerRing(elapsed: Long, goalMs: Long, watch: Stopwatch, modifier: Modifier, content: @Composable () -> Unit) {
    val speed = LocalSpeed.current
    val intro = remember { Animatable(if (speed == 0f) 1f else 0f) }
    LaunchedEffect(Unit) { intro.animateTo(1f, tween(speed.ms(1100), easing = EnterEasing)) }
    val breathe = if (speed > 0f && watch.running) {
        val transition = rememberInfiniteTransition("breathe")
        transition.animateFloat(0.35f, 1f, infiniteRepeatable(tween(speed.ms(1400), easing = Smooth), RepeatMode.Reverse), "breathe").value
    } else 0.6f

    val fraction = elapsed.toFloat() / goalMs
    val firstLap = fraction.coerceAtMost(1f) * intro.value
    val secondLap = ((fraction - 1f).coerceIn(0f, 1f)) * intro.value
    val secondAngle = (elapsed % 60_000) / 60_000f * 360f

    Box(modifier.size(290.dp).pop(watch.running), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(250.dp).graphicsLayer { alpha = breathe * 0.5f }.clip(CircleShape)
                .background(Brush.radialGradient(listOf(DA.volt.copy(alpha = 0.16f), DA.volt.copy(alpha = 0f)))),
        )
        Canvas(Modifier.size(290.dp)) {
            val w = 18.dp.toPx()
            val inset = w / 2
            val arc = Size(size.width - w, size.height - w)
            drawArc(DA.surface3, -90f, 360f, false, Offset(inset, inset), arc, style = Stroke(w))
            if (firstLap > 0f) drawArc(
                Brush.sweepGradient(listOf(DA.volt.copy(alpha = 0.6f), DA.volt, DA.volt)),
                -90f, 360f * firstLap, false, Offset(inset, inset), arc, style = Stroke(w, cap = StrokeCap.Round),
            )
            if (secondLap > 0f) drawArc(
                DA.sunrise, -90f, 360f * secondLap, false, Offset(inset, inset), arc, style = Stroke(w, cap = StrokeCap.Round),
            )
            if (watch.active) {
                val r = (size.width - w) / 2
                val a = Math.toRadians((secondAngle - 90f).toDouble())
                val c = Offset(size.width / 2 + r * cos(a).toFloat(), size.height / 2 + r * sin(a).toFloat())
                drawCircle(DA.bg, radius = w * 0.42f, center = c)
                drawCircle(if (watch.paused) DA.sunrise else DA.ivory, radius = w * 0.3f, center = c)
            }
        }
        content()
    }
}

/** Small Home pill while the stopwatch runs (or is paused); tapping it returns to the timer. */
@Composable
fun TimerPill(watch: Stopwatch, nav: Nav, modifier: Modifier = Modifier) {
    val speed = LocalSpeed.current
    val now = rememberNow(watch.running, smooth = false)
    val blink = if (speed > 0f && watch.running) {
        rememberInfiniteTransition("pill").animateFloat(0.3f, 1f, infiniteRepeatable(tween(speed.ms(900), easing = Smooth), RepeatMode.Reverse), "dot").value
    } else 1f
    DACard(modifier.fillMaxWidth().scaleUp("timer-pill"), onClick = { nav.timer() }, padding = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(10.dp).graphicsLayer { alpha = blink }.clip(CircleShape)
                    .background(if (watch.paused) DA.sunrise else DA.volt),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                if (watch.paused) stringResource(R.string.timer_timer_paused) else stringResource(R.string.timer_timer_running),
                style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f),
            )
            Text(formatClock(watch.elapsedMs(now)), style = MaterialTheme.typography.titleMedium, color = if (watch.paused) DA.sunrise else DA.volt)
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, stringResource(R.string.timer_open_timer), tint = DA.muted)
        }
    }
}
