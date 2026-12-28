package com.dailyactive.ui.map

import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.ui.graphics.Color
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
import com.dailyactive.domain.MapStyle
import com.dailyactive.domain.RouteBounds
import com.dailyactive.domain.RouteCoordinate
import com.dailyactive.domain.RouteProfile
import com.dailyactive.domain.RouteVertex
import com.dailyactive.domain.TrackSample
import com.dailyactive.domain.darkTileMatrix
import com.dailyactive.domain.gradientStop
import com.dailyactive.domain.paceColouring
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

/** SPEED colours each leg from [MapTrace.speeds]; LINE is a plain volt route (live recording, trail cards); GUIDE a trail to follow. */
internal enum class TraceStyle { SPEED, GUIDE, HEAT, LINE }

internal data class MapTrace(
    val vertices: List<RouteVertex>,
    val style: TraceStyle,
    val speeds: List<Int> = emptyList(),
)

internal enum class MarkerKind { START, FINISH, SPLIT, GHOST }

internal data class MapMarker(val coordinate: RouteCoordinate, val kind: MarkerKind, val label: String = "")

internal fun TrackPoint.sample() = TrackSample(lat, lon, segmentMeters, segmentSeconds, smoothedAltitude ?: altitude)

/** The pace gradient, slow to fast, shared by the map, the legend and the charts. */
internal fun paceColors(): List<Color> = listOf(DA.sky, DA.volt, DA.sunrise)

internal fun paceColor(fraction: Float, stops: List<Color> = paceColors()): Color {
    val (index, mix) = gradientStop(fraction, stops.size)
    return lerp(stops[index], stops[index + 1], mix)
}

/** A route coloured slow to fast by smoothed pace, like Strava's pace map. */
internal fun speedTrace(points: List<TrackPoint>): MapTrace = paceTrace(RouteProfile(points.map { it.sample() }))

internal fun paceTrace(profile: RouteProfile): MapTrace {
    val colouring = paceColouring(profile.speeds)
    val stops = paceColors()
    return MapTrace(
        profile.samples.map { RouteVertex(it.coordinate, it.connects) },
        TraceStyle.SPEED,
        colouring.fractions.map { paceColor(it, stops).toArgb() },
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
    heading: Double? = null,
    markers: List<MapMarker> = emptyList(),
    highlight: RouteCoordinate? = null,
    network: Boolean = interactive,
    zoomButtons: Boolean = interactive,
    style: MapStyle? = null,
    onUserMove: (() -> Unit)? = null,
    chrome: PaddingValues = PaddingValues(0.dp),
    look: PositionLook? = null,
    pins: List<com.dailyactive.ui.pins.MapPin> = emptyList(),
    onPinTap: ((com.dailyactive.ui.pins.MapPin) -> Unit)? = null,
) {
    val context = LocalContext.current
    val urls = remember(context) { tileUrls(context.applicationContext) }
    val template by urls.collectAsStateWithLifecycle(initialValue = null as String?)
    val styles = remember(context) { mapStyles(context.applicationContext) }
    val saved by styles.collectAsStateWithLifecycle(initialValue = null as MapStyle?)
    Box(modifier.background(DA.surface2)) {
        val url = template
        val mapLook = style ?: saved
        if (url != null && mapLook != null) key(url, mapLook) {
            MapSurface(
                url, mapLook, MapState(traces, bounds, position, follow, heading, markers, highlight, look, pins),
                interactive, network, zoomButtons, fallback, onUserMove, chrome, onPinTap,
            )
        } else if (fallback != null) {
            fallback()
        }
    }
}

private data class MapState(
    val traces: List<MapTrace>,
    val bounds: RouteBounds?,
    val position: RouteCoordinate?,
    val follow: Boolean,
    val heading: Double?,
    val markers: List<MapMarker>,
    val highlight: RouteCoordinate?,
    val look: PositionLook?,
    val pins: List<com.dailyactive.ui.pins.MapPin> = emptyList(),
)

@Composable
private fun MapSurface(
    url: String,
    style: MapStyle,
    state: MapState,
    interactive: Boolean,
    network: Boolean,
    zoomButtons: Boolean,
    fallback: (@Composable () -> Unit)?,
    onUserMove: (() -> Unit)?,
    chrome: PaddingValues,
    onPinTap: ((com.dailyactive.ui.pins.MapPin) -> Unit)? = null,
) {
    val uriHandler = LocalUriHandler.current
    val pinTapped by rememberUpdatedState(onPinTap)
    var tilesVisible by remember { mutableStateOf(false) }
    var view by remember { mutableStateOf<RouteMapWidget?>(null) }
    val moved by rememberUpdatedState(onUserMove)
    val glideMs = LocalSpeed.current.ms(450).toLong()
    val lifecycleView = view
    LifecycleResumeEffect(lifecycleView) {
        lifecycleView?.onResume()
        onPauseOrDispose { lifecycleView?.onPause() }
    }
    val dark = DA.bg.toArgb() and 0xFFFFFF
    val light = DA.text2.toArgb() and 0xFFFFFF
    Box(Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = {
                val source = RasterSource(it.applicationContext, url, style)
                RouteMapWidget(it, source, interactive, network, zoomButtons, { moved?.invoke() }, { visible -> tilesVisible = visible }) { pin ->
                    pinTapped?.let { tap -> tap(pin); true } ?: false
                }
                    .also { map ->
                        if (style == MapStyle.DARK) map.tint(darkTileMatrix(dark, light))
                        view = map
                    }
            },
            update = { it.render(state, glideMs) },
        )
        if (!tilesVisible && fallback != null) {
            Box(Modifier.fillMaxSize().background(DA.surface2), contentAlignment = Alignment.Center) { fallback() }
        }
        val notice = Modifier.align(Alignment.BottomEnd).padding(chrome).background(DA.bg.copy(alpha = 0.8f))
        if (tilesVisible) {
            Text(
                if (style == MapStyle.TOPO) TOPO_ATTRIBUTION else OSM_ATTRIBUTION,
                notice.clickable {
                    uriHandler.openUri(if (style == MapStyle.TOPO) "https://opentopomap.org/about" else "https://www.openstreetmap.org/copyright")
                }.padding(horizontal = 6.dp, vertical = 3.dp),
                style = MaterialTheme.typography.labelSmall, color = DA.text,
            )
        } else if (interactive) {
            Text(
                stringResource(R.string.map_map_tiles_unavailable),
                notice.padding(horizontal = 6.dp, vertical = 3.dp),
                style = MaterialTheme.typography.labelSmall, color = DA.text2,
            )
        }
    }
}

private class RouteMapWidget(
    context: Context,
    source: RasterSource,
    private val interactive: Boolean,
    network: Boolean,
    zoomButtons: Boolean,
    private val onUserMove: () -> Unit,
    onTilesVisible: (Boolean) -> Unit,
    onPinTap: (com.dailyactive.ui.pins.MapPin) -> Boolean = { false },
) : MapView(context, RouteTileProvider(context, source)) {
    private val density = resources.displayMetrics.density
    private val overlay = RouteOverlay(density, onPinTap)
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var panReported = false
    private var fitBounds: RouteBounds? = null
    private var liveCenter: RouteCoordinate? = null
    private var follow = false
    private var firstFollow = true
    private var drawnTiles = false
    private var glideMs = 0L

    init {
        contentDescription = appString(R.string.map_route_map)
        setVerticalMapRepetitionEnabled(false)
        setMultiTouchControls(interactive)
        if (!network) setUseDataConnection(false)
        minZoomLevel = 0.0
        maxZoomLevel = source.maximumZoomLevel.toDouble()
        zoomController.setVisibility(
            if (zoomButtons) CustomZoomButtonsController.Visibility.SHOW_AND_FADEOUT
            else CustomZoomButtonsController.Visibility.NEVER,
        )
        overlayManager.tilesOverlay.apply {
            // Transparent, so the dark page shows until a tile lands. A coloured loading tile went
            // through the Dark style's tint like a real tile, which turned it white.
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

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (!interactive) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                downX = event.x
                downY = event.y
                panReported = false
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                // Pinching to zoom keeps following; only a deliberate drag stops it.
                panReported = true
            }
            MotionEvent.ACTION_MOVE -> if (!panReported && event.pointerCount == 1 &&
                hypot(event.x - downX, event.y - downY) > slop
            ) {
                panReported = true
                onUserMove()
            }
        }
        return super.dispatchTouchEvent(event)
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        positionCamera(refit = true, glide = false)
    }

    fun render(state: MapState, glideMs: Long) {
        this.glideMs = glideMs
        val refit = fitBounds != state.bounds
        val recenter = liveCenter != state.position || follow != state.follow
        fitBounds = state.bounds
        liveCenter = state.position
        follow = state.follow
        val redraw = overlay.traces !== state.traces || overlay.position != state.position ||
            overlay.heading != state.heading || overlay.markers !== state.markers || overlay.highlight != state.highlight ||
            overlay.look !== state.look || overlay.pinLayer.pins !== state.pins
        overlay.traces = state.traces
        overlay.position = state.position
        overlay.heading = state.heading
        overlay.markers = state.markers
        overlay.highlight = state.highlight
        overlay.look = state.look
        overlay.pinLayer.pins = state.pins
        if (refit || recenter) positionCamera(refit, glide = true)
        if (redraw) invalidate()
    }

    private fun positionCamera(refit: Boolean, glide: Boolean) {
        if (width <= 0 || height <= 0) return
        val here = liveCenter
        if (follow && here != null) {
            val point = GeoPoint(here.lat, here.lon)
            if (firstFollow) {
                controller.setZoom(16.0)
                controller.setCenter(point)
            } else if (glide && glideMs > 0) {
                controller.animateTo(point, null, glideMs)
            } else {
                controller.setCenter(point)
            }
            firstFollow = false
        } else if (refit) {
            val fit = fitBounds?.fit(width, height, (density * 32).toInt(), TileSystem.getTileSize(), 17.0)
            controller.setZoom(fit?.zoom ?: 2.0)
            fit?.center?.let { controller.setCenter(GeoPoint(it.lat, it.lon)) }
        }
    }
}

private class RouteOverlay(
    private val density: Float,
    private val onPinTap: (com.dailyactive.ui.pins.MapPin) -> Boolean = { false },
) : Overlay() {
    val pinLayer = com.dailyactive.ui.pins.PinLayer(density)
    var traces: List<MapTrace> = emptyList()
    var position: RouteCoordinate? = null
    var heading: Double? = null
    var markers: List<MapMarker> = emptyList()
    var highlight: RouteCoordinate? = null
    var look: PositionLook? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val path = Path()
    private val arrow = Path()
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
        markers.forEach { drawMarker(canvas, projection, it) }
        highlight?.let {
            dot(canvas, projection, it, DA.bg.toArgb(), 10f)
            dot(canvas, projection, it, DA.ivory.toArgb(), 8f)
            dot(canvas, projection, it, DA.bg.toArgb(), 4f)
        }
        // Under "you are here", so a pin just dropped doesn't hide the arrow.
        pinLayer.draw(canvas, projection)
        position?.let { drawPosition(canvas, projection, it, heading) }
    }

    override fun onSingleTapConfirmed(e: MotionEvent, mapView: MapView): Boolean {
        val pin = pinLayer.hit(e.x, e.y, mapView.projection) ?: return false
        return onPinTap(pin)
    }

    private fun drawPosition(canvas: Canvas, projection: Projection, at: RouteCoordinate, heading: Double?) {
        val x = projection.getLongPixelXFromLongitude(at.lon, true).toFloat()
        val y = projection.getLongPixelYFromLatitude(at.lat).toFloat()
        look?.let { return drawActivityPosition(canvas, projection, x, y, heading, it) }
        paint.style = Paint.Style.FILL
        paint.color = DA.sky.copy(alpha = 0.18f).toArgb()
        canvas.drawCircle(x, y, 22f * density, paint)
        paint.color = DA.ivory.toArgb()
        canvas.drawCircle(x, y, 11f * density, paint)
        paint.color = DA.sky.toArgb()
        canvas.drawCircle(x, y, 8.5f * density, paint)
        if (heading == null) return
        // A chevron pointing along the direction of travel; the map stays north-up.
        val rotation = heading.toFloat() - projection.orientation
        canvas.save()
        canvas.rotate(rotation, x, y)
        arrow.rewind()
        arrow.moveTo(x, y - 6f * density)
        arrow.lineTo(x + 4.5f * density, y + 4f * density)
        arrow.lineTo(x, y + 1.5f * density)
        arrow.lineTo(x - 4.5f * density, y + 4f * density)
        arrow.close()
        paint.color = DA.ivory.toArgb()
        canvas.drawPath(arrow, paint)
        canvas.restore()
    }

    /** The activity's icon on a disc in its colour, with a pointer on the rim along the heading. */
    private fun drawActivityPosition(canvas: Canvas, projection: Projection, x: Float, y: Float, heading: Double?, look: PositionLook) {
        paint.style = Paint.Style.FILL
        paint.color = look.tint and 0x00FFFFFF or (0x2E shl 24)
        canvas.drawCircle(x, y, 26f * density, paint)
        if (heading != null) {
            canvas.save()
            canvas.rotate(heading.toFloat() - projection.orientation, x, y)
            arrow.rewind()
            arrow.moveTo(x, y - 24f * density)
            arrow.lineTo(x + 7f * density, y - 13f * density)
            arrow.lineTo(x - 7f * density, y - 13f * density)
            arrow.close()
            paint.color = DA.bg.toArgb()
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3f * density
            canvas.drawPath(arrow, paint)
            paint.style = Paint.Style.FILL
            paint.color = look.tint
            canvas.drawPath(arrow, paint)
            canvas.restore()
        }
        paint.color = DA.bg.toArgb()
        canvas.drawCircle(x, y, 16f * density, paint)
        paint.color = look.tint
        canvas.drawCircle(x, y, 14f * density, paint)
        val half = look.icon.width / 2f
        canvas.drawBitmap(look.icon, x - half, y - look.icon.height / 2f, null)
    }

    private fun drawMarker(canvas: Canvas, projection: Projection, marker: MapMarker) {
        val at = marker.coordinate
        when (marker.kind) {
            MarkerKind.START -> {
                dot(canvas, projection, at, DA.bg.toArgb(), 9f)
                dot(canvas, projection, at, DA.good.toArgb(), 7f)
            }
            MarkerKind.FINISH -> {
                dot(canvas, projection, at, DA.bg.toArgb(), 9f)
                dot(canvas, projection, at, DA.ivory.toArgb(), 7f)
                dot(canvas, projection, at, DA.bad.toArgb(), 4f)
            }
            MarkerKind.SPLIT -> {
                dot(canvas, projection, at, DA.ivory.toArgb(), 9f)
                dot(canvas, projection, at, DA.bg.toArgb(), 8f)
                text.color = DA.ivory.toArgb()
                text.textSize = (if (marker.label.length > 2) 7.5f else 9f) * density
                val x = projection.getLongPixelXFromLongitude(at.lon, true).toFloat()
                val y = projection.getLongPixelYFromLatitude(at.lat).toFloat()
                canvas.drawText(marker.label, x, y - (text.descent() + text.ascent()) / 2, text)
            }
            // Your past self in a race: a pale disc ringed in sky, under the live position.
            MarkerKind.GHOST -> {
                dot(canvas, projection, at, DA.sky.copy(alpha = 0.22f).toArgb(), 16f)
                dot(canvas, projection, at, DA.sky.toArgb(), 9f)
                dot(canvas, projection, at, DA.ivory.copy(alpha = 0.9f).toArgb(), 6.5f)
            }
        }
    }

    private fun drawSpeed(canvas: Canvas, projection: Projection, trace: MapTrace, world: Float) {
        val points = trace.vertices
        paint.style = Paint.Style.FILL
        for (pass in 0..1) for (index in 1..points.lastIndex) {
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
            // A dark casing first, then the colour on top, so joins never show the casing.
            if (pass == 0) {
                paint.color = DA.bg.toArgb()
                paint.strokeWidth = 7.5f * density
            } else {
                paint.color = trace.speeds.getOrElse(index) { DA.volt.toArgb() }
                paint.strokeWidth = 4.5f * density
            }
            canvas.drawLine(x, y, x2, y2, paint)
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
        when (trace.style) {
            TraceStyle.HEAT -> {
                paint.xfermode = additive
                paint.strokeWidth = 13f * density
                paint.color = DA.sunrise.copy(alpha = 0.10f).toArgb()
                canvas.drawPath(path, paint)
                paint.strokeWidth = 4f * density
                paint.color = DA.sunrise.copy(alpha = 0.32f).toArgb()
                canvas.drawPath(path, paint)
                paint.xfermode = null
            }
            TraceStyle.GUIDE -> {
                paint.strokeWidth = 9f * density
                paint.color = DA.bg.copy(alpha = 0.6f).toArgb()
                canvas.drawPath(path, paint)
                paint.strokeWidth = 5f * density
                paint.color = DA.sky.copy(alpha = 0.75f).toArgb()
                canvas.drawPath(path, paint)
            }
            else -> {
                paint.strokeWidth = 8f * density
                paint.color = DA.bg.toArgb()
                canvas.drawPath(path, paint)
                paint.strokeWidth = 5f * density
                paint.color = DA.volt.toArgb()
                canvas.drawPath(path, paint)
            }
        }
        paint.style = Paint.Style.FILL
    }

    private fun dot(canvas: Canvas, projection: Projection, at: RouteCoordinate, color: Int, radius: Float) {
        paint.style = Paint.Style.FILL
        paint.color = color
        canvas.drawCircle(
            projection.getLongPixelXFromLongitude(at.lon, true).toFloat(),
            projection.getLongPixelYFromLatitude(at.lat).toFloat(),
            radius * density,
            paint,
        )
    }
}
