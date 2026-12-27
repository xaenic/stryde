package com.dailyactive.ui.routes

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.R
import com.dailyactive.domain.MapStyle
import com.dailyactive.domain.RouteBounds
import com.dailyactive.domain.RouteCoordinate
import com.dailyactive.domain.ScreenPoint
import com.dailyactive.domain.darkTileMatrix
import com.dailyactive.domain.isLoop
import com.dailyactive.domain.legAt
import com.dailyactive.domain.waypointAt
import com.dailyactive.ui.map.OSM_ATTRIBUTION
import com.dailyactive.ui.map.RasterSource
import com.dailyactive.ui.map.RouteTileProvider
import com.dailyactive.ui.map.TOPO_ATTRIBUTION
import com.dailyactive.ui.map.mapStyles
import com.dailyactive.ui.map.tileUrls
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.ms
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.TileSystem
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.Projection
import org.osmdroid.views.overlay.Overlay
import kotlin.math.abs
import kotlin.math.hypot

/** What the map asks the builder to do; the builder owns the waypoints and the undo history. */
internal interface PlannerEdits {
    fun add(point: RouteCoordinate)
    fun insert(index: Int, point: RouteCoordinate)
    fun delete(index: Int)
    fun dragStart()
    fun drag(index: Int, point: RouteCoordinate)
    fun dragEnd()
    fun cameraMoved(camera: PlannerCamera)
}

/** A one-off camera move. A new [id] moves the map again, even to the same place. */
internal data class PlannerFocus(val id: Int, val center: RouteCoordinate? = null, val zoom: Double? = null, val bounds: RouteBounds? = null)

@Composable
internal fun PlannerMap(
    points: List<RouteCoordinate>,
    focus: PlannerFocus?,
    me: RouteCoordinate?,
    edits: PlannerEdits,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val urls = remember(context) { tileUrls(context.applicationContext) }
    val template by urls.collectAsStateWithLifecycle(initialValue = null as String?)
    val styles = remember(context) { mapStyles(context.applicationContext) }
    val style by styles.collectAsStateWithLifecycle(initialValue = null as MapStyle?)
    val current by rememberUpdatedState(edits)
    val glideMs = LocalSpeed.current.ms(450).toLong()
    Box(modifier.background(DA.surface2)) {
        val url = template
        val look = style
        if (url != null && look != null) key(url, look) {
            var tiles by remember { mutableStateOf(false) }
            var view by remember { mutableStateOf<PlannerMapWidget?>(null) }
            val widget = view
            LifecycleResumeEffect(widget) {
                widget?.onResume()
                onPauseOrDispose {
                    widget?.let { current.cameraMoved(it.camera()) }
                    widget?.onPause()
                }
            }
            val dark = DA.bg.toArgb() and 0xFFFFFF
            val light = DA.text2.toArgb() and 0xFFFFFF
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = {
                    PlannerMapWidget(it, RasterSource(it.applicationContext, url, look), { current }) { visible -> tiles = visible }.also { map ->
                        if (look == MapStyle.DARK) map.tint(darkTileMatrix(dark, light))
                        view = map
                    }
                },
                update = { it.render(points, me, focus, glideMs) },
            )
            Text(
                when {
                    !tiles -> stringResource(R.string.map_map_tiles_unavailable)
                    look == MapStyle.TOPO -> TOPO_ATTRIBUTION
                    else -> OSM_ATTRIBUTION
                },
                Modifier.align(Alignment.BottomEnd).background(DA.bg.copy(alpha = 0.8f)).padding(horizontal = 6.dp, vertical = 3.dp),
                style = MaterialTheme.typography.labelSmall, color = if (tiles) DA.text else DA.text2,
            )
        }
    }
}

@SuppressLint("ViewConstructor")
private class PlannerMapWidget(
    context: Context,
    source: RasterSource,
    private val edits: () -> PlannerEdits,
    onTilesVisible: (Boolean) -> Unit,
) : MapView(context, RouteTileProvider(context, source)) {
    private val density = resources.displayMetrics.density
    private val overlay = PlannerOverlay()
    private var drawnTiles = false
    private var appliedFocus: Int? = null
    private var pendingFocus: PlannerFocus? = null
    private var glideMs = 0L

    init {
        contentDescription = context.getString(R.string.routes_map_description)
        setVerticalMapRepetitionEnabled(false)
        setMultiTouchControls(true)
        minZoomLevel = 2.0
        maxZoomLevel = source.maximumZoomLevel.toDouble()
        zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
        controller.setZoom(2.0)
        overlayManager.tilesOverlay.apply {
            loadingBackgroundColor = android.graphics.Color.TRANSPARENT
            loadingLineColor = android.graphics.Color.TRANSPARENT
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

    fun tint(matrix: FloatArray) {
        overlayManager.tilesOverlay.setColorFilter(ColorMatrixColorFilter(matrix))
    }

    fun camera() = PlannerCamera(RouteCoordinate(mapCenter.latitude, mapCenter.longitude), zoomLevelDouble)

    fun render(points: List<RouteCoordinate>, me: RouteCoordinate?, focus: PlannerFocus?, glideMs: Long) {
        this.glideMs = glideMs
        if (overlay.points !== points || overlay.me != me) {
            overlay.points = points
            overlay.me = me
            invalidate()
        }
        if (focus != null && focus.id != appliedFocus) {
            appliedFocus = focus.id
            pendingFocus = focus
            applyFocus(glide = true)
        }
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        applyFocus(glide = false)
    }

    private fun applyFocus(glide: Boolean) {
        val focus = pendingFocus ?: return
        if (width <= 0 || height <= 0) return
        pendingFocus = null
        val fit = focus.bounds?.fit(width, height, (density * 48).toInt(), TileSystem.getTileSize(), 17.0)
        val center = fit?.center ?: focus.center ?: return
        val zoom = (fit?.zoom ?: focus.zoom ?: zoomLevelDouble).coerceIn(minZoomLevel, maxZoomLevel)
        val point = GeoPoint(center.lat, center.lon)
        if (glide && glideMs > 0 && fit == null) {
            controller.animateTo(point, zoom, glideMs)
        } else {
            controller.setZoom(zoom)
            controller.setCenter(point)
        }
    }

    private fun screen(points: List<RouteCoordinate>): List<ScreenPoint> {
        val projection = projection
        return points.map {
            val pixel = projection.toPixels(GeoPoint(it.lat, it.lon), null)
            ScreenPoint(pixel.x.toDouble(), pixel.y.toDouble())
        }
    }

    private fun at(event: MotionEvent): RouteCoordinate? {
        val geo = projection.fromPixels(event.x.toInt(), event.y.toInt())
        return RouteCoordinate(geo.latitude, wrap(geo.longitude)).takeIf { it.usable }
    }

    private fun wrap(lon: Double) = ((lon + 180) % 360 + 360) % 360 - 180

    /**
     * Draws the plan, and turns touches into edits: a press on a waypoint drags it, a tap or a
     * long press on one removes it, and a tap anywhere else adds a point (or splits the leg under
     * the finger). Pans and pinches still reach the map.
     */
    private inner class PlannerOverlay : Overlay() {
        var points: List<RouteCoordinate> = emptyList()
        var me: RouteCoordinate? = null
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val path = Path()
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private val longPressMs = ViewConfiguration.getLongPressTimeout().toLong()
        private var pressed: Int? = null
        private var moved = false
        private var downX = 0f
        private var downY = 0f
        private val longPress = Runnable {
            val index = pressed ?: return@Runnable
            if (moved) return@Runnable
            pressed = null
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            edits().delete(index)
        }

        override fun draw(canvas: Canvas, projection: Projection) {
            val world = TileSystem.MapSize(projection.zoomLevel).toFloat()
            path.rewind()
            var lastX = Float.NaN
            val xs = FloatArray(points.size)
            val ys = FloatArray(points.size)
            points.forEachIndexed { index, point ->
                val x = projection.getLongPixelXFromLongitude(point.lon, true).toFloat()
                val y = projection.getLongPixelYFromLatitude(point.lat).toFloat()
                xs[index] = x
                ys[index] = y
                if (index > 0 && abs(x - lastX) <= world / 2) path.lineTo(x, y) else path.moveTo(x, y)
                lastX = x
            }
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 8f * density
            paint.color = DA.bg.toArgb()
            canvas.drawPath(path, paint)
            paint.strokeWidth = 5f * density
            paint.color = DA.volt.toArgb()
            canvas.drawPath(path, paint)
            paint.style = Paint.Style.FILL
            val loop = points.isLoop()
            val last = if (loop) points.lastIndex - 1 else points.lastIndex
            for (index in 0..last) {
                val lifted = index == pressed && moved
                val radius = if (lifted) 11f else 7.5f
                val fill = when {
                    index == 0 -> DA.good
                    index == last && last > 0 && !loop -> DA.sunrise
                    else -> DA.ivory
                }
                dot(canvas, xs[index], ys[index], DA.bg.toArgb(), radius + 2f)
                dot(canvas, xs[index], ys[index], fill.toArgb(), radius)
            }
            me?.let {
                val x = projection.getLongPixelXFromLongitude(it.lon, true).toFloat()
                val y = projection.getLongPixelYFromLatitude(it.lat).toFloat()
                dot(canvas, x, y, DA.sky.copy(alpha = 0.18f).toArgb(), 20f)
                dot(canvas, x, y, DA.ivory.toArgb(), 9f)
                dot(canvas, x, y, DA.sky.toArgb(), 7f)
            }
        }

        private fun dot(canvas: Canvas, x: Float, y: Float, color: Int, radius: Float) {
            paint.color = color
            canvas.drawCircle(x, y, radius * density, paint)
        }

        override fun onTouchEvent(event: MotionEvent, mapView: MapView): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    val hit = waypointAt(screen(points), ScreenPoint(event.x.toDouble(), event.y.toDouble()), 22.0 * density)
                        ?: return false
                    pressed = hit
                    moved = false
                    downX = event.x
                    downY = event.y
                    postDelayed(longPress, longPressMs)
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val index = pressed ?: return false
                    if (!moved && hypot(event.x - downX, event.y - downY) > slop) {
                        moved = true
                        removeCallbacks(longPress)
                        edits().dragStart()
                    }
                    if (moved) at(event)?.let { edits().drag(index, it) }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    removeCallbacks(longPress)
                    val index = pressed ?: return false
                    pressed = null
                    if (moved) {
                        moved = false
                        edits().dragEnd()
                        invalidate()
                    } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                        edits().delete(index)
                    }
                    return true
                }
            }
            // A second finger during a waypoint press is ignored; the press keeps the gesture.
            return pressed != null
        }

        override fun onSingleTapUp(e: MotionEvent, mapView: MapView): Boolean = tap(e)

        // Two quick taps are two points, not a zoom: pinch zooms instead.
        override fun onDoubleTap(e: MotionEvent, mapView: MapView): Boolean = tap(e)

        private fun tap(event: MotionEvent): Boolean {
            val point = at(event) ?: return true
            val leg = legAt(screen(points), ScreenPoint(event.x.toDouble(), event.y.toDouble()), 14.0 * density)
            if (leg != null) edits().insert(leg, point) else edits().add(point)
            return true
        }

        fun cancel() {
            removeCallbacks(longPress)
            pressed = null
        }
    }

    override fun onDetachedFromWindow() {
        overlay.cancel()
        super.onDetachedFromWindow()
    }
}
