package com.dailyactive.ui.theme

import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Applies [target] to [ThemeState]. When the palette changes after the first frame, the old screen
 * is captured and wiped away top to bottom over the new one (no fade, like every other transition):
 * it costs one image per frame instead of recomposing every `DA` reader on every frame.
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
            fade.animateTo(0f, tween(speed.ms(520).coerceAtLeast(1), easing = MoveEasing))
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
                // The old theme stays fully opaque below a line that sweeps down the screen.
                modifier = Modifier.fillMaxSize().drawWithContent {
                    clipRect(top = size.height * (1f - fade.value)) { this@drawWithContent.drawContent() }
                },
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
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    // Some phones (ColorOS, MIUI and others) reset the bar icon colour after the splash or when the
    // app comes back, so apply it again on every resume, not only when the theme changes.
    androidx.compose.runtime.DisposableEffect(light, owner) {
        val apply = {
            val transparent = android.graphics.Color.TRANSPARENT
            val style = if (light) SystemBarStyle.light(transparent, transparent) else SystemBarStyle.dark(transparent)
            activity.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
        }
        apply()
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) apply()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(bg) {
        // The window shows behind the keyboard and during activity transitions.
        activity.window.decorView.setBackgroundColor(bg.toArgb())
    }
}

/**
 * A soft fade under the status bar so content scrolling up behind the clock and icons never makes
 * them unreadable. It only draws, so it takes no touches and changes no layout.
 */
@Composable
fun StatusBarScrim(modifier: Modifier = Modifier) {
    val bg = DA.bg
    Spacer(
        modifier
            .fillMaxWidth()
            .windowInsetsTopHeight(WindowInsets.statusBars)
            .drawBehind {
                drawRect(Brush.verticalGradient(0f to bg.copy(alpha = 0.92f), 0.7f to bg.copy(alpha = 0.6f), 1f to bg.copy(alpha = 0f)))
            },
    )
}
