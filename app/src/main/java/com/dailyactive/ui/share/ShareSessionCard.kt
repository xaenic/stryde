package com.dailyactive.ui.share

import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import com.dailyactive.DailyActiveApp
import com.dailyactive.R
import com.dailyactive.data.ActivityType
import com.dailyactive.data.Session
import com.dailyactive.domain.activeDays
import com.dailyactive.domain.activeMinutesByDay
import com.dailyactive.domain.currentStreak
import com.dailyactive.domain.formatDistance
import com.dailyactive.domain.formatDuration
import com.dailyactive.ui.theme.DADark
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Renders the saved session and opens the Android share sheet. */
suspend fun shareSessionCard(context: Context, sessionId: Long) {
    val graph = (context.applicationContext as DailyActiveApp).graph
    val file = withContext(Dispatchers.IO) {
        val session = checkNotNull(graph.sessions.get(sessionId)?.session) { appString(R.string.share_session_unavailable) }
        val types = graph.types.all.first().associateBy { it.id }
        val settings = graph.settings.settings.first()
        val minutes = activeMinutesByDay(graph.sessions.all.first().map { it.session }, types)
        val streak = currentStreak(activeDays(minutes, settings.activeDayMinutes), LocalDate.now())
        val image = renderCard(context, session, types[session.typeId], streak, settings.useMiles)
        try {
            sharedFile(context, "stryde-session-$sessionId.png").apply {
                outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            }
        } finally {
            image.recycle()
        }
    }
    withContext(Dispatchers.Main) { shareFile(context, file, "image/png", appString(R.string.share_share_activity_card)) }
}

@Composable
fun ShareSessionButton(sessionId: Long) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var sharing by remember(sessionId) { mutableStateOf(false) }
    IconButton(
        enabled = sessionId > 0 && !sharing,
        onClick = {
            sharing = true
            scope.launch {
                try {
                    shareSessionCard(context, sessionId)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    Toast.makeText(context, appString(R.string.share_failed), Toast.LENGTH_SHORT).show()
                } finally {
                    sharing = false
                }
            }
        },
    ) { Icon(Icons.Rounded.Share, stringResource(R.string.share_share_activity_card)) }
}

private fun renderCard(context: Context, session: Session, type: ActivityType?, streak: Int, miles: Boolean): Bitmap {
    val accent = type?.let { Color(it.color.toInt()) } ?: DADark.volt
    val bitmap = Bitmap.createBitmap(1080, 1350, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val padding = 74f
    val width = 932
    val display = ResourcesCompat.getFont(context, R.font.bricolage_800) ?: Typeface.DEFAULT_BOLD
    val body = ResourcesCompat.getFont(context, R.font.jakarta_600) ?: Typeface.DEFAULT
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    canvas.drawColor(DADark.bg.toArgb())
    paint.shader = LinearGradient(
        80f, 40f, 980f, 1150f,
        intArrayOf(lerp(DADark.bg2, accent, .62f).toArgb(), lerp(DADark.bg, accent, .14f).toArgb(), DADark.bg.toArgb()),
        floatArrayOf(0f, .46f, 1f), Shader.TileMode.CLAMP,
    )
    canvas.drawRoundRect(26f, 26f, 1054f, 1324f, 62f, 62f, paint)
    paint.shader = null

    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 2f
    paint.color = DADark.text.copy(alpha = .12f).toArgb()
    canvas.save()
    canvas.clipRect(60f, 170f, 1018f, 520f)
    for (radius in listOf(136f, 171f, 207f, 244f)) {
        canvas.drawCircle(833f, 240f, radius, paint)
    }
    canvas.restore()
    paint.style = Paint.Style.FILL
    paint.color = DADark.volt.toArgb()
    canvas.drawRoundRect(padding, 76f, 110f, 112f, 12f, 12f, paint)

    canvas.cardText("STRYDE", 130f, 73f, 450, 30f, display, DADark.text)
    canvas.cardText(com.dailyactive.ui.titles.activityTitleString(context, session, type), padding, 292f, width, 98f, display, DADark.text, 2)
    val date = LocalDate.ofEpochDay(session.epochDay).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG))
    canvas.cardText(listOfNotNull(type?.name, date).joinToString(" · "), padding, 545f, width, 36f, body, DADark.text)
    if (session.place.isNotBlank()) {
        canvas.cardText(session.place, padding, 603f, width, 34f, body, DADark.text2, 2)
    }

    paint.color = DADark.text.copy(alpha = .11f).toArgb()
    canvas.drawRect(padding, 745f, 1006f, 747f, paint)
    canvas.cardText(appString(R.string.share_duration), padding, 790f, width, 27f, body, DADark.text2)
    canvas.cardText(formatDuration(session.durationSec), padding, 828f, width, 78f, display, DADark.text)

    session.distanceM?.let {
        canvas.cardText(appString(R.string.share_distance), padding, 946f, width, 27f, body, DADark.text2)
        canvas.cardText(formatDistance(it, miles), padding, 984f, width, 78f, display, DADark.text)
    }

    paint.color = DADark.volt.toArgb()
    canvas.drawRoundRect(padding, 1170f, 1006f, 1260f, 28f, 28f, paint)
    canvas.cardText(appString(R.string.share_streak, streak), 104f, 1191f, 870, 40f, display, DADark.voltInk)
    return bitmap
}

private fun Canvas.cardText(
    text: String,
    x: Float,
    y: Float,
    width: Int,
    size: Float,
    font: Typeface,
    color: Color,
    lines: Int = 1,
) {
    val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        typeface = font
        this.color = color.toArgb()
    }
    val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
        .setIncludePad(false)
        .setMaxLines(lines)
        .setEllipsize(TextUtils.TruncateAt.END)
        .build()
    save()
    translate(x, y)
    layout.draw(this)
    restore()
}
