package com.dailyactive.ui.map

import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dailyactive.data.TrackDao
import com.dailyactive.data.routeVertex
import com.dailyactive.domain.thumbnailPath
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.theme.DA
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

private typealias Outline = List<List<Pair<Float, Float>>>

/**
 * Route outlines for feed rows, kept in memory so scrolling never re-reads points. An empty
 * outline means "no GPS route"; it isn't cached for recent sessions because the recorder attaches
 * a route just after it saves the session.
 */
private object RouteThumbnails {
    private val cache = LruCache<Long, Outline>(300)
    private const val RECENT_MS = 6 * 60 * 60 * 1000L

    fun cached(sessionId: Long): Outline? = cache.get(sessionId)

    suspend fun load(dao: TrackDao, sessionId: Long, startAt: Long): Outline {
        cache.get(sessionId)?.let { return it }
        val outline = withContext(Dispatchers.Default) {
            thumbnailPath(dao.observe(sessionId).first().map { it.routeVertex() }, maxPoints = 90)
        }
        if (outline.isNotEmpty() || System.currentTimeMillis() - startAt > RECENT_MS) cache.put(sessionId, outline)
        return outline
    }
}

/** A small Strava-style route preview for a session row; draws nothing when there's no route. */
@Composable
fun RouteThumbnail(sessionId: Long, startAt: Long, modifier: Modifier = Modifier, size: Dp = 52.dp) {
    val dao = appGraph().db.tracks()
    var outline by remember(sessionId) { mutableStateOf(RouteThumbnails.cached(sessionId)) }
    LaunchedEffect(dao, sessionId) {
        if (outline == null) outline = RouteThumbnails.load(dao, sessionId, startAt)
    }
    val shape = outline?.takeIf { it.isNotEmpty() } ?: return
    val bg = DA.bg
    val volt = DA.volt
    val start = DA.good
    Box(modifier.size(size).clip(RoundedCornerShape(12.dp)).background(DA.surface2)) {
        Canvas(Modifier.fillMaxSize()) {
            val inset = 7.dp.toPx()
            val side = minOf(this.size.width, this.size.height) - inset * 2
            if (side <= 0) return@Canvas
            fun at(p: Pair<Float, Float>) = Offset(inset + p.first * side, inset + p.second * side)
            val path = Path()
            shape.forEach { section ->
                path.moveTo(at(section.first()).x, at(section.first()).y)
                section.drop(1).forEach { at(it).let { o -> path.lineTo(o.x, o.y) } }
            }
            drawPath(path, bg, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(path, volt, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawCircle(start, 2.5.dp.toPx(), at(shape.first().first()))
        }
    }
}
