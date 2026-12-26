package com.dailyactive.ui.goals

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.data.GameState
import com.dailyactive.domain.MAX_BANKED_FREEZES
import com.dailyactive.domain.WeeklyPlan
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.EnterEasing
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.ms
import com.dailyactive.ui.theme.pop

/** Frozen streak days and banked freezes. Derived from the palette so it sits with sky. */
val IceBlue: Color get() = lerp(DA.sky, DA.ivory, 0.45f)

/** The gamification state (badges, level, challenges, goals, plan), shared app-wide. */
@Composable
fun gameState(): GameState {
    val state by appGraph().gamification.state.collectAsStateWithLifecycle()
    return state
}

/** The repeating weekly plan, for Home's week dots. */
@Composable
fun weeklyPlan(): WeeklyPlan = gameState().plan

/** Back arrow and a title, for the screens that slide up over the tabs. */
@Composable
fun BackTopBar(title: String, onBack: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back)) }
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
    }
}

/**
 * A ring that grows from 0 on first show, then eases to new values. Unlike ProgressRing it always
 * starts empty, so a list of rings fills in as it appears.
 */
@Composable
fun GrowRing(
    progress: Float,
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
    stroke: Dp = 7.dp,
    color: Color = DA.volt,
    track: Color = DA.surface3,
    content: @Composable () -> Unit = {},
) {
    val speed = LocalSpeed.current
    val target = progress.coerceIn(0f, 1f)
    val value = remember { Animatable(if (speed == 0f) target else 0f) }
    LaunchedEffect(target, speed) {
        if (speed == 0f) value.snapTo(target)
        else value.animateTo(target, tween(speed.ms(1000), delayMillis = speed.ms(120), easing = EnterEasing))
    }
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val w = stroke.toPx()
            val inset = w / 2
            val arc = Size(this.size.width - w, this.size.height - w)
            drawArc(track, -90f, 360f, false, Offset(inset, inset), arc, style = Stroke(w))
            val sweep = 360f * value.value
            if (sweep > 0f) drawArc(
                Brush.sweepGradient(listOf(color.copy(alpha = 0.7f), color, color)),
                -90f, sweep, false, Offset(inset, inset), arc, style = Stroke(w, cap = StrokeCap.Round),
            )
        }
        content()
    }
}

/** Snowflakes for the banked freezes: lit ones are banked, dim ones are empty slots. */
@Composable
fun FreezeBank(banked: Int, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        repeat(MAX_BANKED_FREEZES) { i ->
            val lit = i < banked
            Icon(
                Icons.Rounded.AcUnit, null,
                tint = if (lit) IceBlue else DA.surface3,
                modifier = Modifier.size(16.dp).pop(lit, lit),
            )
            Spacer(Modifier.width(2.dp))
        }
        Spacer(Modifier.width(4.dp))
        Text(
            if (banked == 0) stringResource(R.string.goals_no_freezes) else pluralStringResource(R.plurals.goals_freezes, banked, banked),
            style = MaterialTheme.typography.labelSmall, color = if (banked > 0) IceBlue else DA.muted,
        )
    }
}
