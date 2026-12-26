package com.dailyactive.ui.review

import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.ui.graphViewModel
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.MoveEasing
import com.dailyactive.ui.theme.ms
import com.dailyactive.ui.theme.pop
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.abs

/** How long a slide stays before the story moves on. Not scaled by motion speed: it's reading time. */
private const val SLIDE_MS = 7_000L

/** Held this long, a press pauses the story instead of counting as a tap. */
private const val HOLD_MS = 220L

/**
 * The Year in Review story: full-screen slides with progress bars on top. Tap the right side for
 * the next slide and the left third for the previous one, hold to pause, swipe down to close.
 */
@Composable
fun YearReviewScreen(nav: Nav, year: Int) {
    val vm = graphViewModel("review-$year") { ReviewViewModel(it, year) }
    val data by vm.state.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxSize().background(DA.bg)) {
        val loaded = data
        if (loaded == null) {
            CircularProgressIndicator(color = DA.volt, modifier = Modifier.align(Alignment.Center))
        } else {
            val slides = reviewSlides(loaded, nav)
            StoryPlayer(slides, year, onClose = { nav.back() })
        }
    }
}

@Composable
private fun StoryPlayer(slides: List<ReviewSlide>, year: Int, onClose: () -> Unit) {
    val speed = LocalSpeed.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val slop = LocalViewConfiguration.current.touchSlop
    // The slide list is a snapshot (ReviewViewModel), so a saved index stays valid; clamp anyway.
    var index by rememberSaveable { mutableIntStateOf(0) }
    if (index > slides.lastIndex) index = slides.lastIndex
    var elapsed by remember(index) { mutableLongStateOf(0L) }
    var held by remember { mutableStateOf(false) }
    var capturing by remember { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }
    val drag = remember { Animatable(0f) }
    val layer = rememberGraphicsLayer()
    val closeAt = with(density) { 120.dp.toPx() }
    val last = index == slides.lastIndex

    fun next() { if (index < slides.lastIndex) index++ else elapsed = SLIDE_MS }
    fun previous() { if (index > 0) index-- else elapsed = 0L }

    // The story clock: advances while nothing holds it, and moves on at the end of each slide.
    LaunchedEffect(index, held, capturing) {
        if (held || capturing) return@LaunchedEffect
        var before = withFrameMillis { it }
        while (elapsed < SLIDE_MS) {
            withFrameMillis { now ->
                elapsed = (elapsed + (now - before)).coerceAtMost(SLIDE_MS)
                before = now
            }
        }
        if (!last) index++
    }

    val slide = slides[index]
    Box(
        Modifier.fillMaxSize()
            .graphicsLayer {
                val pulled = drag.value / size.height.coerceAtLeast(1f)
                translationY = drag.value
                scaleX = 1f - pulled * 0.12f
                scaleY = 1f - pulled * 0.12f
                alpha = 1f - pulled * 0.6f
            }
            .background(DA.bg),
    ) {
        // Behind the chrome, so the close and share buttons get their own taps and nothing else.
        Box(
            Modifier.fillMaxSize()
                .semantics {
                    onClick(appString(R.string.review_next_slide)) { next(); true }
                    customActions = listOf(
                        CustomAccessibilityAction(appString(R.string.review_previous_slide)) { previous(); true },
                        CustomAccessibilityAction(appString(R.string.action_close)) { onClose(); true },
                    )
                }
                .pointerInput(slides.size) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        var dragging = false
                        // Released before HOLD_MS without pulling down: a tap. Null: still pressed (a hold).
                        val tapped = withTimeoutOrNull(HOLD_MS) {
                            var result: Boolean? = null
                            while (result == null) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                                val moved = change?.let { it.position - down.position }
                                result = when {
                                    change == null -> false
                                    !change.pressed -> true
                                    moved != null && moved.y > slop && abs(moved.y) > abs(moved.x) -> { dragging = true; false }
                                    else -> null
                                }
                            }
                            result
                        }
                        if (tapped == true) {
                            if (down.position.x < size.width / 3f) previous() else next()
                            return@awaitEachGesture
                        }
                        held = true
                        var pulled = 0f
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            val dy = change.position.y - down.position.y
                            if (!dragging && dy > slop) dragging = true
                            if (dragging) {
                                pulled = dy.coerceAtLeast(0f)
                                scope.launch { drag.snapTo(pulled) }
                                change.consume()
                            }
                        }
                        held = false
                        if (dragging && pulled > closeAt) onClose()
                        else if (dragging) scope.launch { drag.animateTo(0f, tween(speed.ms(220).coerceAtLeast(1), easing = MoveEasing)) }
                    }
                },
        )
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            StoryProgress(slides.size, index, (elapsed.toFloat() / SLIDE_MS).coerceIn(0f, 1f), Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.review_header, year), style = Eyebrow, modifier = Modifier.weight(1f))
                if (held) Text(stringResource(R.string.intv_paused), style = MaterialTheme.typography.labelMedium, color = DA.text2, modifier = Modifier.padding(end = 8.dp))
                IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, stringResource(R.string.review_close_review), tint = DA.text) }
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                // A 9:16 frame: exactly what the shared 1080×1920 image shows.
                Box(
                    Modifier.aspectRatio(9f / 16f, matchHeightConstraintsFirst = true)
                        .clip(RoundedCornerShape(24.dp))
                        .drawWithContent {
                            layer.record { this@drawWithContent.drawContent() }
                            drawLayer(layer)
                        },
                ) {
                    val time = if (capturing) SlideTime(SLIDE_MS, speed, frozen = true) else SlideTime(elapsed, speed)
                    SlideFrame(slide, time, year)
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${index + 1} / ${slides.size}", style = MaterialTheme.typography.labelMedium, color = DA.muted)
                if (slide.shareable) {
                    Button(
                        enabled = !sharing,
                        onClick = {
                            sharing = true
                            scope.launch {
                                try {
                                    capturing = true
                                    // Two frames: one to recompose the finished frame, one to draw it.
                                    withFrameNanos { }
                                    withFrameNanos { }
                                    val image = layer.toImageBitmap()
                                    capturing = false
                                    shareSlideImage(context, image, "stryde-$year-${slide.key}.png")
                                } catch (error: CancellationException) {
                                    throw error
                                } catch (_: Exception) {
                                    Toast.makeText(context, appString(R.string.review_couldnt_share), Toast.LENGTH_SHORT).show()
                                } finally {
                                    capturing = false
                                    sharing = false
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = if (last) DA.volt else DA.surface2, contentColor = if (last) DA.voltInk else DA.text),
                        modifier = Modifier.pop(last, last),
                    ) {
                        Icon(Icons.Rounded.Share, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (last) stringResource(R.string.review_share_my_year) else stringResource(R.string.action_share))
                    }
                }
            }
        }
    }
}

/** One segment per slide: past ones full, the current one filling, upcoming ones empty. */
@Composable
private fun StoryProgress(count: Int, index: Int, progress: Float, modifier: Modifier = Modifier) {
    if (count <= 1) {
        Spacer(modifier.height(3.dp))
        return
    }
    Canvas(modifier.fillMaxWidth().height(3.dp)) {
        val gap = 4.dp.toPx()
        val w = (size.width - gap * (count - 1)) / count
        val r = CornerRadius(size.height / 2)
        for (i in 0 until count) {
            val x = i * (w + gap)
            drawRoundRect(DA.text.copy(alpha = 0.22f), topLeft = androidx.compose.ui.geometry.Offset(x, 0f), size = Size(w, size.height), cornerRadius = r)
            val fill = when {
                i < index -> 1f
                i == index -> progress
                else -> 0f
            }
            if (fill > 0f) drawRoundRect(DA.text, topLeft = androidx.compose.ui.geometry.Offset(x, 0f), size = Size(w * fill, size.height), cornerRadius = r)
        }
    }
}
