package com.dailyactive.ui.map

import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.view.MotionEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.clickable
import com.dailyactive.data.TrackPoint
import com.dailyactive.data.routeVertex
import com.dailyactive.domain.RouteBounds
import com.dailyactive.domain.RouteCoordinate
import com.dailyactive.domain.RouteVertex
import com.dailyactive.ui.theme.DA
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.TileSystem
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.Projection
import org.osmdroid.views.overlay.Overlay
import kotlin.math.abs

internal enum class TraceStyle { SPEED, GUIDE, HEAT }

internal data class MapTrace(
    val vertices: List<RouteVertex>,
    val style: TraceStyle,
    val speeds: List<Int> = emptyList(),
)

internal fun speedTrace(points: List<TrackPoint>): MapTrace {
    val maxSpeed = points.maxOfOrNull { it.leg.speed }?.coerceAtLeast(1.0) ?: 1.0
    return MapTrace(
        points.map(TrackPoint::routeVertex),
        TraceStyle.SPEED,
        points.map { lerp(DA.sky, DA.sunrise, (it.leg.speed / maxSpeed).toFloat()).toArgb() },
    )
}

@Composable
internal fun RasterMap(
    traces: List<MapTrace>,
    bounds: RouteBounds?,
    modifier: Modifier = Modifier,
    position: RouteCoordinate? = null,
    follow: Boolean = false,
    interactive: Boolean = true,
    fallback: (@Composable () -> Unit)? = null,
) {
    val context = LocalContext.current
    val urls = remember(context) { tileUrls(context.applicationContext) }
    val template by urls.collectAsStateWithLifecycle(initialValue = null as String?)
    Box(modifier.background(DA.surface2)) {
        val url = template
        if (url != null) key(url) {
            MapSurface(url, traces, bounds, position, follow, interactive, fallback)
        } else if (fallback != null) {
            fallback()
        }
    }
}

@Composable
private fun MapSurface(
    url: String,
    traces: List<MapTrace>,
    bounds: RouteBounds?,
    position: RouteCoordinate?,
    follow: Boolean,
    interactive: Boolean,
    fallback: (@Composable () -> Unit)?,
) {
    val uriHandler = LocalUriHandler.current
    var tilesVisible by remember { mutableStateOf(false) }
    var view by remember { mutableStateOf<RouteMapWidget?>(null) }
    val lifecycleView = view
    LifecycleResumeEffect(lifecycleView) {
        lifecycleView?.onResume()
        onPauseOrDispose { lifecycleView?.onPause() }
    }
    Box(Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = {
                RouteMapWidget(it, RasterSource(it.applicationContext, url), interactive) { tilesVisible = it }
                    .also { map -> view = map }
            },
            update = { it.render(traces, bounds, position, follow) },
        )
        if (!tilesVisible && fallback != null) {
            Box(Modifier.fillMaxSize().background(DA.surface2), contentAlignment = Alignment.Center) { fallback() }
        }
        if (tilesVisible) {
            Text(
                "© OpenStreetMap contributors",
                Modifier.align(Alignment.BottomEnd).background(DA.bg).clickable {
                    uriHandler.openUri("https://www.openstreetmap.org/copyright")
                }.padding(horizontal = 6.dp, vertical = 3.dp),
                style = MaterialTheme.typography.labelSmall, color = DA.text,
            )
        } else if (interactive) {
            Text(
                stringResource(R.string.map_map_tiles_unavailable),
                Modifier.align(Alignment.BottomEnd).background(DA.bg).padding(horizontal = 6.dp, vertical = 3.dp),
                style = MaterialTheme.typography.labelSmall, color = DA.text2,
            )
        }
    }
}

private class RouteMapWidget(
    context: Context,
    source: RasterSource,
    private val interactive: Boolean,
    onTilesVisible: (Boolean) -> Unit,
) : MapView(context, RouteTileProvider(context, source)) {
    private val density = resources.displayMetrics.density
    private val overlay = RouteOverlay(density)
    private var fitBounds: RouteBounds? = null
    private var liveCenter: RouteCoordinate? = null
    private var follow = false
    private var firstFollow = true
    private var drawnTiles = false

    init {
        contentDescription = appString(R.string.map_route_map)
        setVerticalMapRepetitionEnabled(false)
        setMultiTouchControls(interactive)
        if (!interactive) setUseDataConnection(false)
        minZoomLevel = 0.0
        maxZoomLevel = source.maximumZoomLevel.toDouble()
        zoomController.setVisibility(
            if (interactive) CustomZoomButtonsController.Visibility.SHOW_AND_FADEOUT
            else CustomZoomButtonsController.Visibility.NEVER,
        )
        overlayManager.tilesOverlay.apply {
            loadingBackgroundColor = DA.surface2.toArgb()
            loadingLineColor = DA.surface2.toArgb()
            val usage = tileStates
            usage.runAfters.add {
                val visible = usage.total > usage.notFound
                if (visible != drawnTiles) {
                    drawnTiles = visible
                    post { onTilesVisible(drawnTiles) }
                }
            }
        }
        overlays.add(overlay)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (!interactive) return false
        if (event.actionMasked == MotionEvent.ACTION_DOWN) parent?.requestDisallowInterceptTouchEvent(true)
        return super.dispatchTouchEvent(event)
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        positionCamera(refit = true)
    }

    fun render(traces: List<MapTrace>, bounds: RouteBounds?, position: RouteCoordinate?, follow: Boolean) {
        val refit = fitBounds != bounds
        val recenter = liveCenter != position || this.follow != follow
        fitBounds = bounds
        liveCenter = position
        this.follow = follow
        val redraw = overlay.traces !== traces || overlay.position != position
        overlay.traces = traces
        overlay.position = position
        if (refit || recenter) positionCamera(refit)
        if (redraw) invalidate()
    }

    private fun positionCamera(refit: Boolean) {
        if (width <= 0 || height <= 0) return
        val here = liveCenter
        if (follow && here != null) {
            if (firstFollow) controller.setZoom(16.0)
            firstFollow = false
            controller.setCenter(GeoPoint(here.lat, here.lon))
        } else if (refit) {
            val fit = fitBounds?.fit(width, height, (density * 32).toInt(), TileSystem.getTileSize(), 17.0)
            controller.setZoom(fit?.zoom ?: 2.0)
            fit?.center?.let { controller.setCenter(GeoPoint(it.lat, it.lon)) }
        }
    }
}

private class RouteOverlay(private val density: Float) : Overlay() {
    var traces: List<MapTrace> = emptyList()
    var position: RouteCoordinate? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    private val clip = Rect()
    private val additive = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.ADD)

    override fun draw(canvas: Canvas, projection: Projection) {
        canvas.getClipBounds(clip)
        clip.inset(-20, -20)
        val heat = traces.any { it.style == TraceStyle.HEAT }
        if (heat) {
            canvas.drawColor(DA.bg.copy(alpha = 0.48f).toArgb())
            canvas.saveLayer(null, null)
        }
        val world = TileSystem.MapSize(projection.zoomLevel).toFloat()
        for (trace in traces) {
            if (trace.style == TraceStyle.SPEED) drawSpeed(canvas, projection, trace, world)
            else drawPath(canvas, projection, trace, world)
        }
        if (heat) canvas.restore()
        position?.let {
            marker(canvas, projection, it, DA.bg.toArgb(), 9f)
            marker(canvas, projection, it, DA.sky.toArgb(), 6f)
        }
    }

    private fun drawSpeed(canvas: Canvas, projection: Projection, trace: MapTrace, world: Float) {
        val points = trace.vertices
        for (index in 1..points.lastIndex) {
            if (!points[index].connects) continue
            val a = points[index - 1].coordinate
            val b = points[index].coordinate
            val x = projection.getLongPixelXFromLongitude(a.lon, true).toFloat()
            val y = projection.getLongPixelYFromLatitude(a.lat).toFloat()
            val x2 = projection.getLongPixelXFromLongitude(b.lon, true).toFloat()
            val y2 = projection.getLongPixelYFromLatitude(b.lat).toFloat()
            if (abs(x2 - x) > world / 2 ||
                maxOf(x, x2) < clip.left || minOf(x, x2) > clip.right ||
                maxOf(y, y2) < clip.top || minOf(y, y2) > clip.bottom
            ) continue
            paint.color = DA.bg.toArgb()
            paint.strokeWidth = 7f * density
            canvas.drawLine(x, y, x2, y2, paint)
            paint.color = trace.speeds[index]
            paint.strokeWidth = 4.5f * density
            canvas.drawLine(x, y, x2, y2, paint)
        }
        points.firstOrNull()?.let { marker(canvas, projection, it.coordinate, DA.volt.toArgb(), 6f) }
        points.lastOrNull()?.takeIf { points.size > 1 }?.let {
            marker(canvas, projection, it.coordinate, DA.ivory.toArgb(), 5f)
            marker(canvas, projection, it.coordinate, DA.bg.toArgb(), 3f)
        }
    }

    private fun drawPath(canvas: Canvas, projection: Projection, trace: MapTrace, world: Float) {
        path.rewind()
        var lastX = Float.NaN
        for (vertex in trace.vertices) {
            val x = projection.getLongPixelXFromLongitude(vertex.coordinate.lon, true).toFloat()
            val y = projection.getLongPixelYFromLatitude(vertex.coordinate.lat).toFloat()
            if (vertex.connects && abs(x - lastX) <= world / 2) path.lineTo(x, y) else path.moveTo(x, y)
            lastX = x
        }
        paint.style = Paint.Style.STROKE
        if (trace.style == TraceStyle.HEAT) {
            paint.xfermode = additive
            paint.strokeWidth = 13f * density
            paint.color = DA.sunrise.copy(alpha = 0.10f).toArgb()
            canvas.drawPath(path, paint)
            paint.strokeWidth = 4f * density
            paint.color = DA.sunrise.copy(alpha = 0.32f).toArgb()
            canvas.drawPath(path, paint)
            paint.xfermode = null
        } else {
            paint.strokeWidth = 8f * density
            paint.color = DA.bg.toArgb()
            canvas.drawPath(path, paint)
            paint.strokeWidth = 4f * density
            paint.color = DA.volt.toArgb()
            canvas.drawPath(path, paint)
        }
        paint.style = Paint.Style.FILL
    }

    private fun marker(canvas: Canvas, projection: Projection, at: RouteCoordinate, color: Int, radius: Float) {
        paint.color = color
        canvas.drawCircle(
            projection.getLongPixelXFromLongitude(at.lon, true).toFloat(),
            projection.getLongPixelYFromLatitude(at.lat).toFloat(),
            radius * density,
            paint,
        )
    }
}
