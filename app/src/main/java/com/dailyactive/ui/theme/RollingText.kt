package com.dailyactive.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign

/** Only the incoming label determines layout and accessibility, even during a roll. */
@Composable
fun RollingText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    value: Int = 0,
    centered: Boolean = false,
    maxLines: Int = Int.MAX_VALUE,
) {
    val duration = LocalSpeed.current.ms(210)
    val target = text to value
    var latest by remember { mutableStateOf(target) }
    val outgoing = remember(target, duration) { latest }
    val direction = if (value < outgoing.second) -1f else 1f
    val roll = remember(target, duration) {
        Animatable(if (duration == 0 || outgoing.first == text) 1f else 0f)
    }
    LaunchedEffect(roll) {
        latest = target
        if (roll.value < 1f) roll.animateTo(1f, tween(duration, easing = MoveEasing))
    }
    val rolling by remember(roll) { derivedStateOf { roll.value < 1f } }
    val align = if (centered) TextAlign.Center else null
    Box(modifier.clipToBounds()) {
        if (rolling) {
            Text(
                outgoing.first,
                Modifier.matchParentSize().clearAndSetSemantics {}.graphicsLayer {
                    translationY = -direction * roll.value * size.height
                },
                style = style, textAlign = align, maxLines = maxLines,
            )
        }
        Text(
            text,
            (if (centered) Modifier.fillMaxWidth() else Modifier).graphicsLayer {
                translationY = direction * (1f - roll.value) * size.height
            },
            style = style, textAlign = align, maxLines = maxLines,
        )
    }
}
