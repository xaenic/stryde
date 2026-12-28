package com.dailyactive.ui.pins

import android.graphics.Bitmap
import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Chair
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.LocalParking
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import com.dailyactive.R
import com.dailyactive.domain.PinKind
import com.dailyactive.ui.theme.DA
import kotlin.math.roundToInt

@StringRes
internal fun pinLabelRes(kind: PinKind): Int = when (kind) {
    PinKind.VIEWPOINT -> R.string.pins_kind_viewpoint
    PinKind.WATER -> R.string.pins_kind_water
    PinKind.HAZARD -> R.string.pins_kind_hazard
    PinKind.REST -> R.string.pins_kind_rest
    PinKind.PHOTO -> R.string.pins_kind_photo
    PinKind.PARKING -> R.string.pins_kind_parking
    PinKind.OTHER -> R.string.pins_kind_other
}

internal fun pinIcon(kind: PinKind): ImageVector = when (kind) {
    PinKind.VIEWPOINT -> Icons.Rounded.Landscape
    PinKind.WATER -> Icons.Rounded.WaterDrop
    PinKind.HAZARD -> Icons.Rounded.WarningAmber
    PinKind.REST -> Icons.Rounded.Chair
    PinKind.PHOTO -> Icons.Rounded.PhotoCamera
    PinKind.PARKING -> Icons.Rounded.LocalParking
    PinKind.OTHER -> Icons.Rounded.PushPin
}

/** Warm for things to see, cool for water and parking, red only for hazards. */
internal fun pinTint(kind: PinKind): Color = when (kind) {
    PinKind.VIEWPOINT -> DA.sunrise
    PinKind.WATER -> DA.sky
    PinKind.HAZARD -> DA.bad
    PinKind.REST -> DA.good
    PinKind.PHOTO -> DA.ivory
    PinKind.PARKING -> DA.sky
    PinKind.OTHER -> DA.volt
}

internal const val PIN_ICON_DP = 14

/** Each kind's icon as a small bitmap in the page colour, for drawing on the map's canvas. */
@Composable
internal fun rememberPinIcons(): Map<PinKind, Bitmap> {
    val painters = PinKind.entries.associateWith { rememberVectorPainter(pinIcon(it)) }
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val ink = DA.bg
    return remember(density, ink) {
        val px = with(density) { PIN_ICON_DP.dp.toPx() }.roundToInt().coerceAtLeast(1)
        painters.mapNotNull { (kind, painter) ->
            // A kind without its bitmap still draws as a plain coloured dot.
            runCatching {
                val bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
                CanvasDrawScope().draw(density, direction, androidx.compose.ui.graphics.Canvas(bitmap.asImageBitmap()), Size(px.toFloat(), px.toFloat())) {
                    with(painter) { draw(size, colorFilter = ColorFilter.tint(ink)) }
                }
                kind to bitmap
            }.getOrNull()
        }.toMap()
    }
}
