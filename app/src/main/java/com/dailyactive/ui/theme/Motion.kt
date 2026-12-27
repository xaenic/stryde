package com.dailyactive.ui.theme

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.semantics.Role
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.dailyactive.domain.entranceDelay
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos

/*
 * Stryde's motion, in one place (same rules as miru-android).
 *
 *  - Only graphicsLayer properties animate (alpha, scale, translation): no layout work per frame.
 *  - Nothing fades in or out: screens, sheets and cards move into place. Alpha only animates when
 *    it is the content itself (a pulsing dot, a blinking cursor).
 *  - Things decelerate into place: 220–420 ms, short distances, no overshoot on entrances.
 *  - Things that appear together are staggered a little; things scrolled back into view don't replay.
 *  - Everything follows Settings → Animations (LocalSpeed multiplies durations; 0 = off) and the
 *    phone's "Remove animations".
 */

/** Duration multiplier (0 = off). */
val LocalSpeed = compositionLocalOf { 1f }
fun Float.ms(duration: Int) = (this * duration).toInt()

/** Emphasized decelerate: quick start, long soft landing. Used for everything that enters. */
val EnterEasing: Easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)

/** Standard ease for things that move between two resting states. */
val MoveEasing: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

/** Cosine ease in-out. */
val Smooth = Easing { (0.5 - cos(PI * it) / 2).toFloat() }

/** Overshoot (tension 1.4 by default), only for small playful beats. */
fun overshoot(tension: Float = 1.4f) = Easing { fraction ->
    val x = fraction - 1f
    x * x * ((tension + 1f) * x + tension) + 1f
}

/** False when the phone's "Remove animations" is on (animator duration scale 0). */
@Composable
fun systemMotionEnabled(): Boolean {
    val resolver = LocalContext.current.contentResolver
    val key = Settings.Global.ANIMATOR_DURATION_SCALE
    fun enabled() = Settings.Global.getFloat(resolver, key, 1f) > 0f
    var value by remember { mutableStateOf(enabled()) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { value = enabled() }
        }
        resolver.registerContentObserver(Settings.Global.getUriFor(key), false, observer)
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return value
}

// ---- entrances ---------------------------------------------------------------------------------

/** Staggers entrances that start in the same moment (a screen's first frame, a page of results). */
private object Stagger {
    private var batchStart = 0L
    private var count = 0

    fun nextIndex(): Int {
        val now = SystemClock.uptimeMillis()
        if (now - batchStart > 100) {
            batchStart = now
            count = 0
        }
        return count++
    }
}

/** 0→1 progress for an entrance, remembered per [id] so lazy items scrolled back don't replay. */
@Composable
private fun entrance(
    id: Any,
    duration: Int,
    step: Int,
    index: Int? = null,
    easing: Easing = EnterEasing,
): Animatable<Float, AnimationVector1D>? {
    val speed = LocalSpeed.current
    var seen by rememberSaveable(id.toString()) { mutableStateOf(false) }
    if (speed == 0f) return null
    val progress = remember(id) { Animatable(if (seen) 1f else 0f) }
    LaunchedEffect(progress) {
        if (progress.value >= 1f) return@LaunchedEffect
        val wait = entranceDelay(index ?: Stagger.nextIndex(), step)
        seen = true
        if (wait > 0) delay(speed.ms(wait).toLong())
        progress.animateTo(1f, tween(speed.ms(duration), easing = easing))
    }
    return progress
}

// Entrances never fade: a half-transparent card reads as disabled or loading. They start fully
// opaque, a short way off their resting place, and only move.

/** Cards, tiles, chips and rows: rise 10 dp and settle from 96% size; staggered. */
@Composable
fun Modifier.scaleUp(id: Any = Unit, index: Int? = null): Modifier {
    val progress = entrance(id, duration = 340, step = if (index == null) 35 else 25, index = index) ?: return this
    return graphicsLayer {
        val t = progress.value
        val s = 0.96f + 0.04f * t
        scaleX = s
        scaleY = s
        translationY = (1f - t) * 10.dp.toPx()
    }
}

/** Tiny markers can overshoot a little without moving neighbouring labels. */
@Composable
fun Modifier.popIn(id: Any, index: Int): Modifier {
    val progress = entrance(id, duration = 300, step = 35, index = index, easing = overshoot()) ?: return this
    return graphicsLayer {
        val scale = 0.72f + 0.28f * progress.value
        scaleX = scale
        scaleY = scale
    }
}

/** Sections and headers: rise 14 dp. */
@Composable
fun Modifier.slideUp(id: Any = Unit): Modifier {
    val progress = entrance(id, duration = 420, step = 60) ?: return this
    return graphicsLayer {
        translationY = (1f - progress.value) * 14.dp.toPx()
    }
}

/** Horizontal rows: drift 20 dp from the right. */
@Composable
fun Modifier.slideIn(id: Any = Unit): Modifier {
    val progress = entrance(id, duration = 420, step = 60) ?: return this
    return graphicsLayer {
        translationX = (1f - progress.value) * 20.dp.toPx()
    }
}

// ---- feedback -----------------------------------------------------------------------------------

/** 0→1→0 blip when [trigger] changes (not on first show). */
@Composable
fun pulse(trigger: Any, active: Boolean = true): State<Float> {
    val speed = LocalSpeed.current
    val amount = remember { Animatable(0f) }
    var previous by remember { mutableStateOf(trigger) }
    LaunchedEffect(trigger, speed) {
        val changed = previous != trigger
        previous = trigger
        if (changed && active && speed > 0f) {
            amount.animateTo(1f, tween(speed.ms(110), easing = EnterEasing))
            amount.animateTo(0f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMediumLow))
        } else amount.snapTo(0f)
    }
    return amount.asState()
}

/** A quick bounce to 115% and a soft spring back when [trigger] changes. */
@Composable
fun Modifier.pop(trigger: Any, active: Boolean = true): Modifier {
    val amount by pulse(trigger, active)
    return graphicsLayer {
        val s = 1f + amount * 0.15f
        scaleX = s
        scaleY = s
    }
}

/**
 * Pressed state for anything tappable: shrinks to [pressed] while held and springs back on release,
 * instead of a ripple that fades. Pair it with `clickable(interaction, indication = null)`.
 */
@Composable
fun Modifier.pressScale(interaction: InteractionSource, pressed: Float = 0.96f): Modifier {
    val speed = LocalSpeed.current
    if (speed == 0f) return this
    val isPressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (isPressed) pressed else 1f,
        if (isPressed) tween(speed.ms(90).coerceAtLeast(1), easing = MoveEasing)
        else spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
        label = "press",
    )
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/** A tap target that scales while pressed, with no ripple. */
@Composable
fun Modifier.pressClickable(
    onClickLabel: String? = null,
    enabled: Boolean = true,
    pressed: Float = 0.96f,
    onClick: () -> Unit,
): Modifier {
    val interaction = remember { MutableInteractionSource() }
    return pressScale(interaction, pressed)
        .clickable(interaction, indication = null, enabled = enabled, onClickLabel = onClickLabel, role = Role.Button, onClick = onClick)
}
