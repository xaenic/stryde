package com.dailyactive.ui.wellness

import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.dailyactive.domain.headerCollapse
import com.dailyactive.ui.theme.DA
import java.time.LocalTime

/*
 * Home's large-title header. The greeting (the list's first item) shrinks toward the top-left and
 * fades as it scrolls away, and a compact bar with the same greeting fades in over the top of the
 * list. Both read the scroll position in the layer/draw phase only: scrolling never recomposes.
 */

private val CollapseRange = 72.dp
private val BarHeight = 52.dp

/** "Good morning, Sam". */
fun homeGreeting(name: String, hour: Int = LocalTime.now().hour): String {
    val hello = when (hour) { in 4..11 -> appString(R.string.home_good_morning); in 12..17 -> appString(R.string.home_good_afternoon); else -> appString(R.string.home_good_evening) }
    return hello + (name.trim().takeIf { it.isNotEmpty() }?.let { ", $it" } ?: "")
}

/** For the large greeting: scales down to 80% from its top-left corner and fades as the list scrolls. */
@Composable
fun Modifier.collapsingTitle(list: LazyListState): Modifier {
    val range = with(LocalDensity.current) { CollapseRange.toPx() }
    return graphicsLayer {
        val c = headerCollapse(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset, range)
        transformOrigin = TransformOrigin(0f, 0f)
        val s = 1f - 0.2f * c
        scaleX = s
        scaleY = s
        alpha = (1f - c * 1.4f).coerceIn(0f, 1f)
        // Drift down a touch against the scroll, so it feels like it's sinking into the bar.
        translationY = c * 10.dp.toPx()
    }
}

/**
 * For the list itself (before its status-bar padding): draws the compact top bar over the content
 * once the large title has mostly scrolled away. Drawn, not laid out, so it costs nothing to scroll.
 */
@Composable
fun Modifier.compactTitleBar(list: LazyListState, title: String): Modifier {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.titleMedium.copy(color = DA.text)
    val density = LocalDensity.current
    val statusTop = WindowInsets.statusBars.getTop(density)
    val range = with(density) { CollapseRange.toPx() }
    return drawWithContent {
        drawContent()
        val c = headerCollapse(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset, range)
        val show = ((c - 0.45f) / 0.55f).coerceIn(0f, 1f)
        if (show <= 0f) return@drawWithContent
        val barBottom = statusTop + BarHeight.toPx()
        drawRect(DA.bg.copy(alpha = 0.94f * show), size = Size(size.width, barBottom))
        drawRect(DA.line.copy(alpha = DA.line.alpha * show), Offset(0f, barBottom - 1.dp.toPx()), Size(size.width, 1.dp.toPx()))
        val padding = 20.dp.toPx()
        val layout = measurer.measure(
            title, style, overflow = TextOverflow.Ellipsis, maxLines = 1,
            constraints = Constraints(maxWidth = (size.width - padding * 2).toInt().coerceAtLeast(0)),
        )
        val y = statusTop + (BarHeight.toPx() - layout.size.height) / 2f + (1f - show) * 8.dp.toPx()
        drawText(layout, topLeft = Offset(padding, y), alpha = show)
    }
}
