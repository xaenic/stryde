package com.dailyactive.wear.complication

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import com.dailyactive.wear.MainActivity
import com.dailyactive.wear.R
import com.dailyactive.wear.StrydeWearApp
import com.dailyactive.wear.data.WatchHome

private fun plain(text: String) = PlainComplicationText.Builder(text).build()

private fun Context.flame() = MonochromaticImage.Builder(Icon.createWithResource(this, R.drawable.ic_flame)).build()

private fun Context.openApp(): PendingIntent = PendingIntent.getActivity(
    this, 0,
    Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    PendingIntent.FLAG_IMMUTABLE,
)

private val preview = WatchHome(todayMinutes = 18, goalMinutes = 30, streak = 12, week = List(7) { it < 3 }, todayIndex = 3, synced = true, stale = false)

/** The streak with the flame, e.g. "12" over "streak". */
class StreakComplicationService : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? = build(type, preview)

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? =
        build(request.complicationType, (application as StrydeWearApp).store.home())

    private fun build(type: ComplicationType, home: WatchHome): ComplicationData? {
        val description = plain(getString(R.string.streak_description, home.streak))
        return when (type) {
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(plain(home.streak.toString()), description)
                .setTitle(plain(getString(R.string.streak_short)))
                .setMonochromaticImage(flame())
                .setTapAction(openApp())
                .build()
            ComplicationType.RANGED_VALUE -> RangedValueComplicationData.Builder(
                // The ring shows today's progress; the number is the streak it protects.
                home.todayMinutes.coerceAtMost(home.goalMinutes).toFloat(), 0f, home.goalMinutes.toFloat(), description,
            )
                .setText(plain(home.streak.toString()))
                .setMonochromaticImage(flame())
                .setTapAction(openApp())
                .build()
            else -> null
        }
    }
}

/** Today's active minutes against the active-day goal. */
class TodayComplicationService : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? = build(type, preview)

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? =
        build(request.complicationType, (application as StrydeWearApp).store.home())

    private fun build(type: ComplicationType, home: WatchHome): ComplicationData? {
        val description = plain(getString(R.string.today_minutes, home.todayMinutes, home.goalMinutes))
        return when (type) {
            ComplicationType.RANGED_VALUE -> RangedValueComplicationData.Builder(
                home.todayMinutes.coerceAtMost(home.goalMinutes).toFloat(), 0f, home.goalMinutes.toFloat(), description,
            )
                .setText(plain(home.todayMinutes.toString()))
                .setTitle(plain(getString(R.string.min_short)))
                .setTapAction(openApp())
                .build()
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(plain(home.todayMinutes.toString()), description)
                .setTitle(plain(getString(R.string.min_short)))
                .setTapAction(openApp())
                .build()
            else -> null
        }
    }
}
