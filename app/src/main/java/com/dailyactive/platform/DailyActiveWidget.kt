package com.dailyactive.platform

import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.dailyactive.DailyActiveApp
import com.dailyactive.domain.activeDays
import com.dailyactive.domain.activeMinutesByDay
import com.dailyactive.domain.currentStreak
import com.dailyactive.domain.weekProgress
import com.dailyactive.domain.Accent
import com.dailyactive.domain.ThemeMode
import com.dailyactive.domain.resolve
import com.dailyactive.ui.theme.Palette
import com.dailyactive.ui.theme.Palettes
import java.time.LocalDate
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

class DailyActiveWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = DailyActiveWidget()
}

class DailyActiveWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(DpSize(130.dp, 100.dp), DpSize(245.dp, 100.dp)))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val graph = (context.applicationContext as DailyActiveApp).graph
        val data = combine(graph.sessions.all, graph.types.all, graph.settings.settings) { entries, types, settings ->
            val today = LocalDate.now()
            val sessions = entries.map { it.session }
            val minutes = activeMinutesByDay(sessions, types.associateBy { it.id })
            val active = activeDays(minutes, settings.activeDayMinutes)
            val week = weekProgress(minutes, settings.activeDayMinutes, today, settings.weeklyGoalDays, settings.weeklyGoalMinutes)
            val todayMinutes = sessions.filter { it.epochDay == today.toEpochDay() }.sumOf { it.durationSec.toLong() } / 60
            val night = (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES
            val palette = Palettes.of(ThemeMode.of(settings.theme).resolve(night), Accent.of(settings.accent))
            WidgetProgress(currentStreak(active, today), todayMinutes, week.activeDays, week.goalDays, week.dayFraction, palette)
        }
        val initial = data.first()
        provideContent {
            val progress by data.collectAsState(initial)
            WidgetContent(progress)
        }
    }
}

private data class WidgetProgress(
    val streak: Int,
    val todayMinutes: Long,
    val weekDays: Int,
    val goalDays: Int,
    val fraction: Float,
    /** The app's theme, so the widget matches Stryde in dark, AMOLED and light. */
    val palette: Palette,
)

@Composable
private fun WidgetContent(progress: WidgetProgress) {
    val context = LocalContext.current
    val wide = LocalSize.current.width >= 245.dp
    val p = progress.palette
    val ring = remember(progress.fraction, p) { ringBitmap(progress.fraction, p) }
    Row(
        modifier = GlanceModifier.fillMaxSize().background(p.surface).cornerRadius(22.dp).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(GlanceModifier.defaultWeight(), verticalAlignment = Alignment.CenterVertically) {
            Text("🔥 ${progress.streak}d", style = TextStyle(color = ColorProvider(p.text), fontSize = 16.sp, fontWeight = FontWeight.Bold), maxLines = 1)
            Text(stringResource(R.string.widget_min_today, progress.todayMinutes), style = TextStyle(color = ColorProvider(p.text2), fontSize = 11.sp), maxLines = 1)
            Spacer(GlanceModifier.height(5.dp))
            Text(
                stringResource(R.string.widget_log),
                modifier = GlanceModifier.background(p.volt).cornerRadius(12.dp)
                    .clickable(actionStartActivity(logIntent(context))).padding(horizontal = 9.dp, vertical = 4.dp),
                style = TextStyle(color = ColorProvider(p.voltInk), fontSize = 12.sp, fontWeight = FontWeight.Bold),
            )
        }
        Spacer(GlanceModifier.width(4.dp))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Image(
                ImageProvider(ring),
                contentDescription = stringResource(R.string.widget_weekly_a11y, progress.weekDays, progress.goalDays),
                modifier = GlanceModifier.size(if (wide) 54.dp else 30.dp),
            )
            Text(
                if (wide) stringResource(R.string.widget_days_this_week, progress.weekDays, progress.goalDays) else "${progress.weekDays}/${progress.goalDays}",
                style = TextStyle(color = ColorProvider(p.text2), fontSize = 10.sp),
                maxLines = 1,
            )
        }
    }
}

private fun ringBitmap(fraction: Float, p: Palette): Bitmap {
    val bitmap = Bitmap.createBitmap(144, 144, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 12f
        strokeCap = Paint.Cap.ROUND
        color = p.surface3.toArgb()
    }
    canvas.drawCircle(72f, 72f, 58f, paint)
    if (fraction > 0f) {
        paint.color = p.volt.toArgb()
        canvas.drawArc(14f, 14f, 130f, 130f, -90f, 360f * fraction, false, paint)
    }
    return bitmap
}
