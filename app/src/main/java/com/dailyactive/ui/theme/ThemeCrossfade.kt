package com.dailyactive.ui.theme

import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Applies [target] to [ThemeState]. When the palette changes after the first frame, the old screen
 * is captured and faded out over the new one: a true crossfade that costs one image per frame,
 * instead of recomposing every `DA` reader on every frame of the transition.
 */
@Composable
internal fun ThemeCrossfade(target: Palette?, speed: Float, content: @Composable () -> Unit) {
    val layer = rememberGraphicsLayer()
    var snapshot by remember { mutableStateOf<ImageBitmap?>(null) }
    val fade = remember { Animatable(0f) }
    var shown by remember { mutableStateOf(false) }

    LaunchedEffect(target) {
        if (target == null || ThemeState.palette == target) return@LaunchedEffect
        // Only fade a change the user can see; the first value after launch applies at once.
        val old = if (shown && speed > 0f) {
            withTimeoutOrNull(250) { runCatching { layer.toImageBitmap() }.getOrNull() }
        } else null
        ThemeState.palette = target
        if (old != null) {
            snapshot = old
            fade.snapTo(1f)
            fade.animateTo(0f, tween(speed.ms(420).coerceAtLeast(1), easing = MoveEasing))
            snapshot = null
        }
    }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize().drawWithContent {
                layer.record { this@drawWithContent.drawContent() }
                drawLayer(layer)
                shown = true
            },
        ) { content() }
        snapshot?.let {
            Image(
                it, contentDescription = null, contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = fade.value },
            )
        }
    }
}

/**
 * Status and navigation bar icons follow the palette: dark icons on the light theme, light icons
 * otherwise. [forceDark] keeps light icons while a dark overlay (the splash) covers the screen.
 */
@Composable
fun SystemBarsFollowTheme(forceDark: Boolean = false) {
    val activity = LocalActivity.current as? ComponentActivity ?: return
    val light = DA.isLight && !forceDark
    val bg = DA.bg
    LaunchedEffect(light) {
        val transparent = android.graphics.Color.TRANSPARENT
        val style = if (light) SystemBarStyle.light(transparent, transparent) else SystemBarStyle.dark(transparent)
        activity.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }
    LaunchedEffect(bg) {
        // The window shows behind the keyboard and during activity transitions.
        activity.window.decorView.setBackgroundColor(bg.toArgb())
    }
}
