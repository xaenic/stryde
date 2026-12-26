package com.dailyactive.ui.session

import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import coil3.compose.AsyncImage
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.EnterEasing
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.MoveEasing
import com.dailyactive.ui.theme.ms
import kotlinx.coroutines.launch
import java.io.File

/**
 * Open/closed state of the full-screen viewer, plus where each thumbnail sits on screen so the
 * viewer can grow out of the one that was tapped (and shrink back into it).
 */
@Stable
class PhotoViewerState {
    internal data class Opened(val paths: List<String>, val index: Int, val origin: Rect?)

    internal var opened by mutableStateOf<Opened?>(null)
    internal val origins = mutableStateMapOf<String, Rect>()

    val isOpen get() = opened != null

    fun show(paths: List<String>, index: Int) {
        if (paths.isEmpty()) return
        val i = index.coerceIn(paths.indices)
        opened = Opened(paths, i, origins[paths[i]])
    }
}

@Composable
fun rememberPhotoViewer() = remember { PhotoViewerState() }

/** Put on a thumbnail of [path] so the viewer knows where to animate from. */
fun Modifier.photoOrigin(state: PhotoViewerState, path: String) =
    onGloballyPositioned { state.origins[path] = it.boundsInRoot() }

/** Full-screen pager over the photos; place it last in a screen-filling Box. */
@Composable
fun PhotoViewer(state: PhotoViewerState) {
    val opened = state.opened ?: return
    val speed = LocalSpeed.current
    val scope = rememberCoroutineScope()
    val progress = remember(opened) { Animatable(if (speed == 0f) 1f else 0f) }
    val pager = rememberPagerState(initialPage = opened.index) { opened.paths.size }
    var zoomed by remember(opened) { mutableStateOf(false) }
    var chrome by remember(opened) { mutableStateOf(true) }
    var bounds by remember { mutableStateOf(Rect.Zero) }
    var closing by remember(opened) { mutableStateOf(false) }

    LaunchedEffect(opened) { progress.animateTo(1f, tween(speed.ms(380), easing = EnterEasing)) }

    fun close() {
        if (closing) return
        closing = true
        scope.launch {
            if (speed > 0f) progress.animateTo(0f, tween(speed.ms(260), easing = MoveEasing))
            state.opened = null
        }
    }
    BackHandler { close() }

    Box(Modifier.fillMaxSize().onGloballyPositioned { bounds = it.boundsInRoot() }) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = progress.value }.background(DA.bg))
        HorizontalPager(
            pager,
            userScrollEnabled = !zoomed && !closing,
            key = { opened.paths[it] },
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            // Only the page that was tapped flies from its thumbnail; others just fade and settle.
            val origin = opened.origin.takeIf { page == opened.index && pager.currentPage == opened.index }
            ZoomableImage(
                opened.paths[page],
                onZoomed = { if (page == pager.currentPage) zoomed = it },
                onTap = { chrome = !chrome },
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    val t = progress.value
                    if (origin != null && bounds.width > 0f) {
                        val s = lerp(origin.width / bounds.width, 1f, t)
                        scaleX = s
                        scaleY = s
                        translationX = (1f - t) * (origin.center.x - bounds.center.x)
                        translationY = (1f - t) * (origin.center.y - bounds.center.y)
                        alpha = (t * 3f).coerceAtMost(1f)
                    } else {
                        val s = lerp(0.9f, 1f, t)
                        scaleX = s
                        scaleY = s
                        alpha = t
                    }
                },
            )
        }
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(8.dp)
                .graphicsLayer { alpha = if (chrome) progress.value else 0f },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                { close() },
                colors = IconButtonDefaults.iconButtonColors(containerColor = DA.surface2.copy(alpha = 0.7f)),
                modifier = Modifier.clip(CircleShape),
            ) { Icon(Icons.Rounded.Close, stringResource(R.string.session_close_photos)) }
            Box(Modifier.weight(1f))
            if (opened.paths.size > 1) {
                Text(
                    "${pager.currentPage + 1} / ${opened.paths.size}",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.clip(CircleShape).background(DA.surface2.copy(alpha = 0.7f))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
    }
}

private const val MAX_ZOOM = 5f
private const val DOUBLE_TAP_ZOOM = 2.5f

/** Pinch and double-tap zoom. At 1x single-finger drags are left alone so the pager can swipe. */
@Composable
private fun ZoomableImage(path: String, onZoomed: (Boolean) -> Unit, onTap: () -> Unit, modifier: Modifier) {
    val speed = LocalSpeed.current
    val scope = rememberCoroutineScope()
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val isZoomed = scale > 1.01f
    LaunchedEffect(isZoomed) { onZoomed(isZoomed) }

    fun clamp(o: Offset, s: Float): Offset {
        val maxX = size.width * (s - 1f) / 2f
        val maxY = size.height * (s - 1f) / 2f
        return Offset(o.x.coerceIn(-maxX, maxX), o.y.coerceIn(-maxY, maxY))
    }

    fun animateTo(targetScale: Float, targetOffset: Offset) {
        val s0 = scale
        val o0 = offset
        if (speed == 0f) {
            scale = targetScale
            offset = targetOffset
            return
        }
        scope.launch {
            animate(0f, 1f, animationSpec = tween(speed.ms(300), easing = MoveEasing)) { v, _ ->
                scale = lerp(s0, targetScale, v)
                offset = lerp(o0, targetOffset, v)
            }
        }
    }

    Box(
        modifier
            .onSizeChanged { size = it }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = { tap ->
                        if (scale > 1.01f) animateTo(1f, Offset.Zero)
                        else {
                            // Keep the tapped point under the finger: offset = (p - centre)(1 - s).
                            val center = Offset(size.width / 2f, size.height / 2f)
                            animateTo(DOUBLE_TAP_ZOOM, clamp((tap - center) * (1f - DOUBLE_TAP_ZOOM), DOUBLE_TAP_ZOOM))
                        }
                    },
                )
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        if (fingers > 1 || scale > 1.01f) {
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            val centroid = event.calculateCentroid(useCurrent = true)
                            val newScale = (scale * zoom).coerceIn(0.8f, MAX_ZOOM)
                            val z = newScale / scale
                            val center = Offset(size.width / 2f, size.height / 2f)
                            val anchored = if (centroid.isSpecified) (centroid - center) * (1f - z) else Offset.Zero
                            scale = newScale
                            offset = clamp(offset * z + anchored + pan, newScale.coerceAtLeast(1f))
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                    if (scale < 1f) animateTo(1f, Offset.Zero)
                }
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
    ) {
        AsyncImage(File(path), contentDescription = stringResource(R.string.log_photo), contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
    }
}
