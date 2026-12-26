package com.dailyactive.wear.ui

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext

/*
 * The phone's motion rules (app/.../ui/theme/Motion.kt), cut down for the watch: graphicsLayer only,
 * durations through LocalSpeed.current.ms(n), and speed 0 (system "Remove animations") means no motion.
 */

val LocalSpeed = compositionLocalOf { 1f }

fun Float.ms(duration: Int) = (this * duration).toInt()

val EnterEasing: Easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
val MoveEasing: Easing = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)

fun overshoot(tension: Float = 1.4f) = Easing { t ->
    val x = t - 1f
    x * x * ((tension + 1) * x + tension) + 1f
}

/** The system animator scale, live: 0 when the user turned animations off. */
@Composable
fun systemSpeed(): Float {
    val resolver = LocalContext.current.contentResolver
    fun read() = Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f).coerceIn(0f, 2f)
    var speed by remember { mutableFloatStateOf(read()) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { speed = read() }
        }
        resolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return speed
}

/** Entrances already played this process, so scrolling back doesn't replay them. */
private val played = mutableSetOf<Any>()

/** Cards and rows: fade and grow in once per [id]. */
@Composable
fun Modifier.scaleUp(id: Any): Modifier {
    val speed = LocalSpeed.current
    val skip = speed == 0f || id in played
    val progress = remember(id) { Animatable(if (skip) 1f else 0f) }
    LaunchedEffect(id) {
        played += id
        if (progress.value < 1f) progress.animateTo(1f, tween(speed.ms(420), easing = EnterEasing))
    }
    return graphicsLayer {
        val p = progress.value
        alpha = p
        scaleX = 0.92f + 0.08f * p
        scaleY = 0.92f + 0.08f * p
    }
}

/** A small bounce whenever [trigger] changes, for feedback. */
@Composable
fun Modifier.pop(trigger: Any?): Modifier {
    val speed = LocalSpeed.current
    val scale = remember { Animatable(1f) }
    var first by remember { androidx.compose.runtime.mutableStateOf(true) }
    LaunchedEffect(trigger) {
        if (first) { first = false; return@LaunchedEffect }
        if (speed == 0f) return@LaunchedEffect
        scale.snapTo(0.9f)
        scale.animateTo(1f, tween(speed.ms(320), easing = overshoot()))
    }
    return graphicsLayer { scaleX = scale.value; scaleY = scale.value }
}
