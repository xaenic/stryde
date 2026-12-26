package com.dailyactive.ui.wellness

import com.dailyactive.ui.i18n.tr
import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Healing
import androidx.compose.material.icons.rounded.Hiking
import androidx.compose.material.icons.rounded.SportsMotorsports
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dailyactive.domain.Tip
import com.dailyactive.domain.TipKind
import com.dailyactive.domain.Tips
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.EnterEasing
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.MoveEasing
import com.dailyactive.ui.theme.ms
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.abs

/**
 * Home card with today's tip. Swipe it either way (or tap the arrow) for another: the card follows
 * the finger, flies out, and the next tip slides in from the other side. Only graphicsLayer moves.
 */
@Composable
fun TipCard(today: LocalDate, modifier: Modifier = Modifier) {
    val speed = LocalSpeed.current
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    var skip by rememberSaveable(today.toEpochDay()) { mutableIntStateOf(0) }
    val drag = remember { Animatable(0f) }
    var width by remember { mutableIntStateOf(1) }

    fun advance(direction: Int) = scope.launch {
        haptics.tick()
        val out = width * 1.1f * direction
        if (speed > 0f) drag.animateTo(-out, tween(speed.ms(200), easing = MoveEasing)) else drag.snapTo(0f)
        skip += 1
        if (speed > 0f) {
            drag.snapTo(out * 0.6f)
            drag.animateTo(0f, tween(speed.ms(380), easing = EnterEasing))
        }
    }

    val tip = Tips.forDate(today, skip)
    val dragState = rememberDraggableState { delta -> scope.launch { drag.snapTo(drag.value + delta) } }
    DACard(
        modifier
            .fillMaxWidth()
            .onSizeChanged { width = it.width.coerceAtLeast(1) }
            .semantics { customActions = listOf(CustomAccessibilityAction(appString(R.string.well_next_tip)) { advance(1); true }) }
            .draggable(
                dragState, Orientation.Horizontal,
                onDragStopped = { velocity ->
                    val far = abs(drag.value) > width * 0.28f || abs(velocity) > 1200f
                    if (far) {
                        // A swipe to the left means "next", a swipe right also shows another one.
                        advance(if (drag.value + velocity * 0.05f < 0) 1 else -1)
                    } else drag.animateTo(0f, tween(speed.ms(260).coerceAtLeast(1), easing = MoveEasing))
                },
            )
            .graphicsLayer {
                val t = drag.value
                translationX = t
                rotationZ = t / width * 4f
                alpha = 1f - (abs(t) / width).coerceIn(0f, 1f) * 0.7f
            },
    ) {
        TipContent(tip, onNext = { advance(1) })
    }
}

@Composable
private fun TipContent(tip: Tip, onNext: () -> Unit) {
    val accent = tip.kind.accent
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(tip.kind.icon, null, tint = accent, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(tr(tip.kind.label).uppercase() + stringResource(R.string.well_tip_of_the_day), style = Eyebrow, color = accent, modifier = Modifier.weight(1f))
        IconButton(onNext, modifier = Modifier.size(32.dp)) {
            Icon(Icons.AutoMirrored.Rounded.ArrowForward, stringResource(R.string.well_next_tip), tint = DA.muted, modifier = Modifier.size(18.dp))
        }
    }
    Spacer(Modifier.height(6.dp))
    Text(tr(tip.text), style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(6.dp))
    Text(stringResource(R.string.well_swipe_for_another), style = MaterialTheme.typography.labelSmall, color = DA.muted)
}

private val TipKind.accent: Color
    get() = when (this) {
        TipKind.Motivation -> DA.volt
        TipKind.Hiking -> DA.good
        TipKind.Jogging -> DA.volt
        TipKind.Riding -> DA.sunrise
        TipKind.Recovery -> DA.text2
        TipKind.Hydration -> DA.sky
    }

private val TipKind.icon
    get() = when (this) {
        TipKind.Motivation -> Icons.Rounded.AutoAwesome
        TipKind.Hiking -> Icons.Rounded.Hiking
        TipKind.Jogging -> Icons.AutoMirrored.Rounded.DirectionsRun
        TipKind.Riding -> Icons.Rounded.SportsMotorsports
        TipKind.Recovery -> Icons.Rounded.Healing
        TipKind.Hydration -> Icons.Rounded.WaterDrop
    }
