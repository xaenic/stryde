package com.dailyactive.ui.review

import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import com.dailyactive.ui.share.shareFile
import com.dailyactive.ui.share.sharedFile
import com.dailyactive.ui.theme.DA
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.min

const val SHARE_WIDTH = 1080
const val SHARE_HEIGHT = 1920

/**
 * Scales a captured 9:16 slide onto a 1080×1920 story image and opens the share sheet through
 * the app's FileProvider (ui/share/SharedFiles.kt).
 */
suspend fun shareSlideImage(context: Context, image: ImageBitmap, name: String) {
    val file = withContext(Dispatchers.Default) {
        val captured = image.asAndroidBitmap()
        // Captures may be hardware bitmaps, which a software Canvas can't draw.
        val source = if (captured.config == Bitmap.Config.HARDWARE) captured.copy(Bitmap.Config.ARGB_8888, false) else captured
        val out = Bitmap.createBitmap(SHARE_WIDTH, SHARE_HEIGHT, Bitmap.Config.ARGB_8888)
        try {
            Canvas(out).apply {
                drawColor(DA.bg.toArgb())
                val scale = min(SHARE_WIDTH / source.width.toFloat(), SHARE_HEIGHT / source.height.toFloat())
                val w = source.width * scale
                val h = source.height * scale
                val left = (SHARE_WIDTH - w) / 2
                val top = (SHARE_HEIGHT - h) / 2
                drawBitmap(source, null, RectF(left, top, left + w, top + h), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            }
            withContext(Dispatchers.IO) {
                sharedFile(context, name).apply { outputStream().use { check(out.compress(Bitmap.CompressFormat.PNG, 100, it)) } }
            }
        } finally {
            out.recycle()
            if (source !== captured) source.recycle()
        }
    }
    withContext(Dispatchers.Main) { shareFile(context, file, "image/png", appString(R.string.review_share_your_year)) }
}
