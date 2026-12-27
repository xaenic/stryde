package com.dailyactive.ui.titles

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.dailyactive.R
import com.dailyactive.data.ActivityType
import com.dailyactive.data.Session
import com.dailyactive.domain.DayPart
import com.dailyactive.domain.TitleNoun
import com.dailyactive.domain.activityTitle
import com.dailyactive.domain.render
import com.dailyactive.ui.i18n.builtInTypeName

private fun DayPart.templateRes() = when (this) {
    DayPart.Morning -> R.string.title_morning
    DayPart.Lunch -> R.string.title_lunch
    DayPart.Afternoon -> R.string.title_afternoon
    DayPart.Evening -> R.string.title_evening
    DayPart.Night -> R.string.title_night
}

private fun TitleNoun.res() = when (this) {
    TitleNoun.Run -> R.string.title_noun_run
    TitleNoun.Walk -> R.string.title_noun_walk
    TitleNoun.Hike -> R.string.title_noun_hike
    TitleNoun.Ride -> R.string.title_noun_ride
    TitleNoun.Swim -> R.string.title_noun_swim
    TitleNoun.Workout -> R.string.title_noun_workout
    TitleNoun.Activity -> R.string.title_noun_activity
}

/** "Morning Run" for [session] in the app language. Derived each time, never stored. */
fun activityTitleString(context: Context, session: Session, type: ActivityType?): String =
    activityTitle(session.startAt, type, localizedDefault = type?.let { builtInTypeName(context, it.id) })
        .render({ context.getString(it.templateRes()) }, { context.getString(it.res()) })

/** [activityTitleString] for composables; follows a language change. */
@Composable
fun activityTitleText(session: Session, type: ActivityType?): String {
    val context = LocalContext.current
    val locales = LocalConfiguration.current.locales
    return remember(session.startAt, type, locales) { activityTitleString(context, session, type) }
}
