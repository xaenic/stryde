package com.dailyactive.ui.map

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.data.ActivityType
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.components.iconFor
import com.dailyactive.ui.components.tint
import com.dailyactive.ui.theme.DA
import kotlin.math.roundToInt

/**
 * How "you are here" looks on a map: the activity's own icon on a disc in its colour, so a ride, a
 * hike and a run each have their own marker. Drawn from bundled vectors, so it needs no internet.
 */
internal class PositionLook(val icon: Bitmap, val tint: Int)

internal const val POSITION_ICON_DP = 17

@Composable
internal fun rememberPositionLook(typeId: String?): PositionLook? {
    val types by appGraph().types.all.collectAsStateWithLifecycle(emptyList())
    return rememberPositionLook(types.firstOrNull { it.id == typeId })
}

@Composable
internal fun rememberPositionLook(type: ActivityType?): PositionLook? {
    type ?: return null
    val painter = rememberVectorPainter(iconFor(type.icon))
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val tint = type.tint
    return remember(painter, tint, density) {
        val px = with(density) { POSITION_ICON_DP.dp.toPx() }.roundToInt().coerceAtLeast(1)
        // Null falls back to the plain blue dot, should a bitmap ever fail to allocate.
        runCatching {
            val bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
            CanvasDrawScope().draw(density, direction, androidx.compose.ui.graphics.Canvas(bitmap.asImageBitmap()), Size(px.toFloat(), px.toFloat())) {
                with(painter) { draw(size, colorFilter = ColorFilter.tint(DA.bg)) }
            }
            PositionLook(bitmap, tint.toArgb())
        }.getOrNull()
    }
}
