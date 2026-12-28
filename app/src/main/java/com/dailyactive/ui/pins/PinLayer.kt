package com.dailyactive.ui.pins

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.ui.graphics.toArgb
import com.dailyactive.domain.RouteCoordinate
import com.dailyactive.ui.theme.DA
import org.osmdroid.views.Projection
import kotlin.math.hypot

/**
 * One thing marked on a map: a dropped pin (a disc in its kind's colour with its icon) or a photo
 * (a small rounded thumbnail). [key] comes back from a tap.
 */
internal class MapPin(
    val key: String,
    val coordinate: RouteCoordinate,
    val tint: Int,
    val icon: Bitmap?,
    val photo: Bitmap? = null,
)

/** Draws [pins] on the route map's canvas and finds the one under a tap. */
internal class PinLayer(private val density: Float) {
    var pins: List<MapPin> = emptyList()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val matrix = Matrix()

    fun draw(canvas: Canvas, projection: Projection) {
        if (pins.isEmpty()) return
        val ring = DA.bg.toArgb()
        // Photos sit above pins: they're bigger and easier to read as "something to open".
        for (pin in pins.sortedBy { it.photo != null }) {
            val x = projection.getLongPixelXFromLongitude(pin.coordinate.lon, true).toFloat()
            val y = projection.getLongPixelYFromLatitude(pin.coordinate.lat).toFloat()
            val photo = pin.photo
            if (photo != null) drawPhoto(canvas, x, y, photo, ring) else drawPin(canvas, x, y, pin, ring)
        }
        paint.shader = null
    }

    private fun drawPin(canvas: Canvas, x: Float, y: Float, pin: MapPin, ring: Int) {
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = ring
        canvas.drawCircle(x, y, PIN_RADIUS_DP * density + 2f * density, paint)
        paint.color = pin.tint
        canvas.drawCircle(x, y, PIN_RADIUS_DP * density, paint)
        pin.icon?.let { canvas.drawBitmap(it, x - it.width / 2f, y - it.height / 2f, null) }
    }

    private fun drawPhoto(canvas: Canvas, x: Float, y: Float, photo: Bitmap, ring: Int) {
        val half = PHOTO_DP / 2 * density
        val corner = 7f * density
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = ring
        rect.set(x - half - 2.5f * density, y - half - 2.5f * density, x + half + 2.5f * density, y + half + 2.5f * density)
        canvas.drawRoundRect(rect, corner + 2f * density, corner + 2f * density, paint)
        paint.color = DA.ivory.toArgb()
        rect.set(x - half - 1.5f * density, y - half - 1.5f * density, x + half + 1.5f * density, y + half + 1.5f * density)
        canvas.drawRoundRect(rect, corner + 1f * density, corner + 1f * density, paint)
        // Centre-crop the thumbnail into the square.
        val side = 2 * half
        val scale = side / minOf(photo.width, photo.height).toFloat()
        matrix.setScale(scale, scale)
        matrix.postTranslate(x - photo.width * scale / 2, y - photo.height * scale / 2)
        val shader = BitmapShader(photo, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        shader.setLocalMatrix(matrix)
        paint.shader = shader
        rect.set(x - half, y - half, x + half, y + half)
        canvas.drawRoundRect(rect, corner, corner, paint)
        paint.shader = null
    }

    /** The top-most pin within a finger's reach of ([x], [y]), in view pixels. */
    fun hit(x: Float, y: Float, projection: Projection): MapPin? {
        val reach = TOUCH_DP * density
        return pins.sortedBy { it.photo != null }.lastOrNull { pin ->
            // Screen pixels, as a touch reports them (drawing uses the canvas's own offset space).
            val point = projection.toPixels(org.osmdroid.util.GeoPoint(pin.coordinate.lat, pin.coordinate.lon), null)
            hypot(point.x - x, point.y - y) <= reach
        }
    }

    private companion object {
        const val PIN_RADIUS_DP = 11f
        const val PHOTO_DP = 30f
        const val TOUCH_DP = 24f
    }
}
