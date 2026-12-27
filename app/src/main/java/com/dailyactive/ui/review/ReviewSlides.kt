package com.dailyactive.ui.review

import com.dailyactive.ui.i18n.tr
import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import com.dailyactive.ui.i18n.appPlural
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.WbTwilight
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import com.dailyactive.data.ActivityType
import com.dailyactive.domain.RecordKind
import com.dailyactive.domain.ReviewDepth
import com.dailyactive.domain.ReviewRecord
import com.dailyactive.domain.TimeOfDay
import com.dailyactive.domain.YearReview
import com.dailyactive.domain.achievements
import com.dailyactive.domain.formatDistance
import com.dailyactive.domain.formatDuration
import com.dailyactive.domain.fromMeters
import com.dailyactive.domain.distanceUnit
import com.dailyactive.domain.travelVerb
import com.dailyactive.ui.achievements.Medallion
import com.dailyactive.ui.achievements.MedalStyles
import com.dailyactive.ui.achievements.badgeIcon
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.iconFor
import com.dailyactive.ui.components.tint
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.DAFonts
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.overshoot
import java.io.File
import java.time.LocalDate
import java.time.Month
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as JavaTextStyle
import java.util.Locale
import kotlin.math.roundToInt

/** One page of the story. [content] draws inside the 9:16 frame from the slide clock. */
class ReviewSlide(
    val key: String,
    val tint: Color,
    val shareable: Boolean = true,
    val content: @Composable ColumnScope.(SlideTime) -> Unit,
)

/** The slide's backdrop, its content and the Stryde footer that also brands the shared image. */
@Composable
fun SlideFrame(slide: ReviewSlide, time: SlideTime, year: Int) {
    Box(Modifier.fillMaxSize().drawBehind { slideBackdrop(slide.tint, time) }) {
        Column(Modifier.fillMaxSize().padding(start = 24.dp, end = 24.dp, top = 28.dp, bottom = 52.dp)) {
            slide.content(this, time)
        }
        Row(Modifier.align(Alignment.BottomStart).padding(start = 24.dp, bottom = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(DA.volt))
            Spacer(Modifier.width(8.dp))
            Text("STRYDE", style = Eyebrow.copy(color = DA.text, fontFamily = DAFonts.display))
            Text(stringResource(R.string.review_year_suffix, year), style = MaterialTheme.typography.labelMedium, color = DA.muted)
        }
    }
}

/**
 * Rises into place from behind its own bottom edge over a slide beat: a mask, not a fade, so nothing
 * is ever half-transparent. [distance] is kept for callers; the travel is the element's own height.
 */
@Suppress("UNUSED_PARAMETER")
private fun Modifier.rise(p: Float, distance: Float = 28f) = clipToBounds().graphicsLayer {
    translationY = (1f - p.coerceIn(0f, 1f)) * size.height
}

private fun Int.grouped(): String = String.format(Locale.getDefault(), "%,d", this)

private fun hoursText(hours: Double): String =
    if (hours < 10) String.format(Locale.getDefault(), "%.1f", hours) else hours.roundToInt().grouped()

private fun monthName(month: Int, style: JavaTextStyle = JavaTextStyle.FULL) =
    Month.of(month).getDisplayName(style, Locale.getDefault())

private val dayMonth: DateTimeFormatter get() = com.dailyactive.ui.i18n.localDate("d MMM")

@Composable
private fun SlideEyebrow(text: String, t: SlideTime, color: Color = DA.volt) {
    Text(text.uppercase(), style = Eyebrow.copy(color = color), modifier = Modifier.rise(t.at(0, 500)))
    Spacer(Modifier.height(10.dp))
}

@Composable
private fun Headline(text: String, t: SlideTime, start: Int = 120) {
    Text(text, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.rise(t.at(start, 600)))
}

@Composable
private fun Body(text: String, t: SlideTime, start: Int, color: Color = DA.text2) {
    Text(text, style = MaterialTheme.typography.bodyLarge, color = color, modifier = Modifier.padding(top = 6.dp).rise(t.at(start, 600)))
}

/** A big counted-up number with its label. */
@Composable
private fun BigNumber(value: String, label: String, t: SlideTime, start: Int, color: Color = DA.text) {
    Column(Modifier.rise(t.at(start, 600))) {
        Text(value, style = MaterialTheme.typography.displayLarge.copy(fontSize = 64.sp, lineHeight = 66.sp), color = color)
        Text(label, style = MaterialTheme.typography.titleMedium, color = DA.text2)
    }
}

/** Builds the slides that have something to say for this year, in story order. */
@Composable
fun reviewSlides(data: ReviewData, nav: Nav): List<ReviewSlide> {
    val r = data.review
    val miles = data.settings.useMiles
    val types = data.types
    if (r.depth == ReviewDepth.Empty) return listOf(emptySlide(r.year, nav))
    val full = r.depth == ReviewDepth.Full
    return buildList {
        add(introSlide(r, data.settings.name))
        add(daysSlide(r))
        r.topActivity?.let { top -> add(topActivitySlide(r, types[top.typeId])) }
        r.longestStreak?.takeIf { it.days >= 2 }?.let { add(streakSlide(r)) }
        if (r.activeMeters > 0) add(distanceSlide(r, miles))
        if (full && r.busiestMonth != null) add(monthsSlide(r))
        if (full && r.favouriteTime != null) add(timeSlide(r))
        if (r.records.isNotEmpty()) add(recordsSlide(r, types, miles))
        if (r.badgeIds.isNotEmpty()) add(badgesSlide(r))
        if (r.places.isNotEmpty()) add(placesSlide(r))
        if (r.photos.isNotEmpty()) add(photosSlide(r))
        add(personaSlide(r))
        add(summarySlide(r, types, miles))
    }
}

private fun emptySlide(year: Int, nav: Nav) = ReviewSlide("empty", DA.muted, shareable = false) { t ->
    Spacer(Modifier.weight(0.3f))
    Box(Modifier.fillMaxWidth().aspectRatio(1.6f), contentAlignment = Alignment.Center) {
        WaitingRing(t, Modifier.fillMaxSize())
    }
    Spacer(Modifier.height(24.dp))
    SlideEyebrow(stringResource(R.string.review_year_in_review_title, year), t, DA.text2)
    Headline(stringResource(R.string.review_not_enough_data), t)
    val past = LocalDate.now().year > year
    Body(
        if (past) stringResource(R.string.review_nothing_logged, year)
        else stringResource(R.string.review_log_a_few, year),
        t, 260,
    )
    Spacer(Modifier.height(20.dp))
    Button(
        onClick = { nav.back(); nav.logSession() },
        colors = ButtonDefaults.buttonColors(containerColor = DA.volt, contentColor = DA.voltInk),
        modifier = Modifier.rise(t.at(400, 600)),
    ) { Text(stringResource(R.string.review_log_an_activity)) }
    Spacer(Modifier.weight(0.7f))
}

private fun introSlide(r: YearReview, name: String) = ReviewSlide("intro", DA.volt) { t ->
    Spacer(Modifier.weight(0.2f))
    Box(Modifier.fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
        IntroRings(t, Modifier.fillMaxSize())
        Row {
            r.year.toString().forEachIndexed { i, digit ->
                val p = t.at(250 + i * 110, 700, overshoot(1.3f))
                Text(
                    digit.toString(),
                    style = MaterialTheme.typography.displayLarge.copy(fontSize = 88.sp, lineHeight = 90.sp),
                    color = if (i >= 2) DA.volt else DA.text,
                    modifier = Modifier.clipToBounds().graphicsLayer { translationY = (1f - p.coerceIn(0f, 1f)) * size.height },
                )
            }
        }
    }
    Spacer(Modifier.weight(0.15f))
    SlideEyebrow(stringResource(R.string.review_your_year_in_review_2), t)
    val who = name.takeIf { it.isNotBlank() }?.let { "$it, " } ?: ""
    Headline(if (r.depth == ReviewDepth.Sparse) stringResource(R.string.review_hello_sparse, who) else stringResource(R.string.review_hello, who, r.year), t, 700)
    Body(
        if (r.depth == ReviewDepth.Sparse) pluralStringResource(R.plurals.review_sessions_so_far, r.sessionCount, r.sessionCount)
        else pluralStringResource(R.plurals.review_sessions_tap, r.sessionCount, r.sessionCount.grouped()),
        t, 900,
    )
    Spacer(Modifier.weight(0.2f))
}

private fun daysSlide(r: YearReview) = ReviewSlide("days", DA.volt) { t ->
    SlideEyebrow(stringResource(R.string.review_time_well_spent), t)
    val count = t.at(200, 1600)
    BigNumber((r.activeDays * count).roundToInt().grouped(), pluralStringResource(R.plurals.review_active_days_label, r.activeDays), t, 100, DA.volt)
    Spacer(Modifier.height(14.dp))
    BigNumber(hoursText(r.activeHours * t.at(500, 1600)), pluralStringResource(R.plurals.review_hours_label, if (r.activeHours in 0.95..1.05) 1 else 2), t, 400)
    Spacer(Modifier.weight(1f))
    YearDots(r.year, r.activeDates, t, Modifier.fillMaxWidth().aspectRatio(53f / 7f))
    Spacer(Modifier.height(10.dp))
    Body(stringResource(R.string.review_dots_body, r.year), t, 2200)
}

private fun topActivitySlide(r: YearReview, type: ActivityType?) = ReviewSlide("top", type?.tint ?: DA.volt) { t ->
    val top = r.topActivity!!
    val tint = type?.tint ?: DA.volt
    SlideEyebrow(stringResource(R.string.review_your_top_activity), t, tint)
    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
        ShareRing(top.share, tint, t, Modifier.fillMaxWidth().aspectRatio(1f))
        val pop = t.at(150, 800, overshoot(1.8f))
        Icon(
            iconFor(type?.icon ?: "bolt"), null, tint = tint,
            modifier = Modifier.size(120.dp).graphicsLayer { scaleX = pop.coerceAtLeast(0f); scaleY = pop.coerceAtLeast(0f) },
        )
    }
    Headline(type?.name ?: top.typeId, t, 500)
    Body("${top.sessions.grouped()} ${if (top.sessions == 1) "session" else "sessions"} · ${formatDuration(top.seconds)}", t, 700, DA.text)
    Body(stringResource(R.string.review_top_share, (top.share * 100 * t.at(300, 1400)).roundToInt()), t, 900)
}

private fun streakSlide(r: YearReview) = ReviewSlide("streak", DA.sunrise) { t ->
    val run = r.longestStreak!!
    SlideEyebrow(stringResource(R.string.stats_longest_streak), t, DA.sunrise)
    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
        Flame(t, Modifier.fillMaxWidth(0.85f).aspectRatio(0.9f))
    }
    BigNumber((run.days * t.at(300, 1500)).roundToInt().coerceAtLeast(1).grouped(), pluralStringResource(R.plurals.review_days_in_a_row, run.days), t, 300, DA.sunrise)
    Body(stringResource(R.string.review_streak_range, run.start.format(dayMonth), run.end.format(dayMonth)), t, 900)
}

private fun distanceSlide(r: YearReview, miles: Boolean) = ReviewSlide("distance", DA.sky) { t ->
    SlideEyebrow(stringResource(R.string.home_distance), t, DA.sky)
    val value = fromMeters(r.activeMeters, miles) * t.at(300, 2000)
    BigNumber(
        if (value < 10) String.format(Locale.getDefault(), "%.1f", value) else value.roundToInt().grouped(),
        stringResource(R.string.review_distance_label, distanceUnit(miles)), t, 100, DA.sky,
    )
    Box(Modifier.fillMaxWidth().weight(1f).padding(vertical = 12.dp)) {
        RouteLine(t, DA.sky, Modifier.fillMaxSize())
        val landmark = r.distance?.landmark
        if (landmark?.from != null) {
            Text(tr(landmark.from), style = MaterialTheme.typography.labelLarge, color = DA.text2, modifier = Modifier.align(Alignment.BottomStart).rise(t.at(300, 500)))
            Text(landmark.to.orEmpty(), style = MaterialTheme.typography.labelLarge, color = DA.text, modifier = Modifier.align(Alignment.TopEnd).rise(t.at(2100, 500)))
        }
    }
    r.distance?.let { c ->
        val verb = when (travelVerb(r.distanceTypeId)) {
            "ran" -> stringResource(R.string.review_verb_ran)
            "rode" -> stringResource(R.string.review_verb_rode)
            "swam" -> stringResource(R.string.review_verb_swam)
            "hiked" -> stringResource(R.string.review_verb_hiked)
            else -> stringResource(R.string.review_verb_walked)
        }
        val mark = c.landmark
        val line = when {
            c.times < 1 -> stringResource(R.string.review_landmark_partial, (c.times * 100).roundToInt(), tr(mark.label))
            mark.from != null && c.times < 1.5 -> stringResource(R.string.review_landmark_trip, verb, tr(mark.from.orEmpty()), mark.to.orEmpty())
            mark.from != null -> stringResource(R.string.review_landmark_trip_times, verb, tr(mark.from.orEmpty()), mark.to.orEmpty(), String.format(Locale.getDefault(), "%.1f", c.times))
            else -> stringResource(R.string.review_landmark_times, String.format(Locale.getDefault(), "%.1f", c.times), tr(mark.label))
        }
        Headline(line, t, 2000)
    }
    if (r.rideMeters > 0) Body(stringResource(R.string.review_ride_extra, formatDistance(r.rideMeters, miles)), t, 2400)
}

private fun monthsSlide(r: YearReview) = ReviewSlide("months", DA.volt) { t ->
    val best = r.busiestMonth!!
    SlideEyebrow(stringResource(R.string.review_busiest_month), t)
    Headline(stringResource(R.string.review_month_was_yours, monthName(best.month)), t)
    Body(pluralStringResource(R.plurals.review_month_sessions, best.sessions, formatDuration(best.seconds), best.sessions), t, 300)
    Spacer(Modifier.height(18.dp))
    MonthRace(
        r.months.map { it.seconds.toFloat() },
        r.months.map { monthName(it.month, JavaTextStyle.SHORT) },
        best.month - 1, DA.volt, t, Modifier.fillMaxWidth().weight(1f),
    )
}

private fun timeSlide(r: YearReview) = ReviewSlide("time", if (r.favouriteTime == TimeOfDay.Night) DA.sky else DA.sunrise) { t ->
    val time = r.favouriteTime!!
    val tint = if (time == TimeOfDay.Night) DA.sky else DA.sunrise
    SlideEyebrow(stringResource(R.string.review_favourite_time_of_day), t, tint)
    Headline(
        when (time) {
            TimeOfDay.Morning -> stringResource(R.string.review_morning)
            TimeOfDay.Afternoon -> stringResource(R.string.review_afternoon)
            TimeOfDay.Evening -> stringResource(R.string.review_evening)
            TimeOfDay.Night -> stringResource(R.string.review_night)
        },
        t,
    )
    Box(Modifier.fillMaxWidth().weight(1f).padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        HourDial(r.hourCounts, r.favouriteHour, tint, t, Modifier.fillMaxWidth().aspectRatio(1f))
    }
    r.favouriteHour?.let { h ->
        val sessions = r.hourCounts[h]
        Body(pluralStringResource(R.plurals.review_favourite_hour, sessions, "$h:00", sessions), t, 1600)
    }
}

private fun recordsSlide(r: YearReview, types: Map<String, ActivityType>, miles: Boolean) = ReviewSlide("records", DA.sunrise) { t ->
    Box(Modifier.fillMaxWidth().weight(1f)) {
        Sparkles(DA.sunrise, t, Modifier.fillMaxSize())
        Column {
            SlideEyebrow(stringResource(R.string.stats_personal_records), t, DA.sunrise)
            Headline(stringResource(R.string.review_bests_of, r.year), t)
            Spacer(Modifier.height(16.dp))
            r.records.forEachIndexed { i, record ->
                RecordRow(record, types[record.typeId ?: ""], miles, Modifier.padding(bottom = 10.dp).rise(t.at(350 + i * 170, 550)))
            }
        }
    }
}

@Composable
private fun RecordRow(record: ReviewRecord, type: ActivityType?, miles: Boolean, modifier: Modifier) {
    val (icon, title, value) = when (record.kind) {
        RecordKind.LongestSession -> Triple(Icons.Rounded.Timer, stringResource(R.string.stats_longest_session), formatDuration(record.value.toInt()))
        RecordKind.Farthest -> Triple(Icons.Rounded.Route, stringResource(R.string.review_farthest), formatDistance(record.value, miles))
        RecordKind.BiggestClimb -> Triple(
            Icons.Rounded.Terrain, stringResource(R.string.review_biggest_climb),
            if (miles) stringResource(R.string.review_feet, (record.value * 3.28084).roundToInt().grouped()) else "${record.value.roundToInt().grouped()} m",
        )
        RecordKind.BiggestDay -> Triple(Icons.Rounded.Bolt, stringResource(R.string.review_biggest_day), formatDuration(record.value.toInt()))
        RecordKind.EarliestStart -> Triple(
            Icons.Rounded.WbTwilight, stringResource(R.string.review_earliest_start),
            String.format(Locale.getDefault(), "%d:%02d", record.value.toInt() / 60, record.value.toInt() % 60),
        )
    }
    val date = LocalDate.ofEpochDay(record.epochDay).format(dayMonth)
    DACard(modifier.fillMaxWidth(), padding = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(38.dp).clip(CircleShape).background(DA.sunrise.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = DA.sunrise, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(listOfNotNull(type?.name, date).joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = DA.muted)
            }
            Text(value, style = MaterialTheme.typography.titleLarge, color = DA.text)
        }
    }
}

private fun badgesSlide(r: YearReview) = ReviewSlide("badges", lerp(DA.volt, DA.sunrise, 0.45f)) { t ->
    val all = achievements(r.year).associateBy { it.id }
    val earned = r.badgeIds.mapNotNull { all[it] }.sortedByDescending { it.tier.ordinal }
    val shown = earned.take(6)
    val tint = lerp(DA.volt, DA.sunrise, 0.45f)
    SlideEyebrow(stringResource(R.string.review_badges), t, tint)
    BigNumber((earned.size * t.at(200, 1000)).roundToInt().grouped(), pluralStringResource(R.plurals.review_badges_earned, earned.size, r.year), t, 100, tint)
    Spacer(Modifier.weight(0.3f))
    shown.chunked(3).forEachIndexed { row, badges ->
        Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            badges.forEachIndexed { col, badge ->
                val i = row * 3 + col
                val pop = t.at(500 + i * 160, 700, overshoot(1.8f))
                Column(
                    Modifier.width(96.dp).graphicsLayer { scaleX = pop.coerceAtLeast(0f); scaleY = pop.coerceAtLeast(0f) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val shine = if (t.motion) ((t.ambient * 0.35f + i * 0.17f) % 1.6f) else -1f
                    Medallion(badgeIcon(badge.icon), MedalStyles.forTier(badge.tier), size = 76.dp, shine = shine, contentDescription = tr(badge.title))
                    Text(tr(badge.title), style = MaterialTheme.typography.labelMedium, color = DA.text2, textAlign = TextAlign.Center, maxLines = 2)
                }
            }
        }
    }
    Spacer(Modifier.weight(0.7f))
    if (earned.size > shown.size) Body(stringResource(R.string.review_and_more, earned.size - shown.size), t, 1600)
}

private fun placesSlide(r: YearReview) = ReviewSlide("places", DA.good) { t ->
    SlideEyebrow(stringResource(R.string.review_top_places), t, DA.good)
    Headline(if (r.places.size == 1) stringResource(R.string.review_your_spot) else stringResource(R.string.review_where_you_went), t)
    Box(Modifier.fillMaxWidth().weight(1f)) {
        PlacesMap(r.places.size, r.places.map { it.name }, DA.good, t, Modifier.fillMaxSize())
    }
    r.places.forEachIndexed { i, place ->
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).rise(t.at(500 + i * 180, 500)), verticalAlignment = Alignment.CenterVertically) {
            Text("${i + 1}", style = MaterialTheme.typography.titleLarge, color = if (i == 0) DA.good else DA.muted, modifier = Modifier.width(28.dp))
            Text(place.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, modifier = Modifier.weight(1f))
            Text("${place.sessions}×", style = MaterialTheme.typography.titleMedium, color = DA.text2)
        }
    }
}

/** Polaroid slots: x, y as fractions of the area, and a tilt in degrees. */
private val PolaroidSlots = listOf(
    Triple(0.04f, 0.02f, -7f), Triple(0.50f, 0.00f, 5f), Triple(0.26f, 0.26f, -2f),
    Triple(0.02f, 0.50f, 6f), Triple(0.52f, 0.46f, -5f), Triple(0.28f, 0.70f, 3f),
)

private fun photosSlide(r: YearReview) = ReviewSlide("photos", DA.sky) { t ->
    val context = LocalContext.current
    SlideEyebrow(stringResource(R.string.review_in_pictures, r.year), t, DA.sky)
    Headline(stringResource(R.string.review_moments), t)
    Spacer(Modifier.height(12.dp))
    val photos = r.photos.take(PolaroidSlots.size)
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
        val card = maxWidth * 0.46f
        photos.forEachIndexed { i, path ->
            val (fx, fy, tilt) = PolaroidSlots[i]
            val p = t.at(250 + i * 200, 800)
            Column(
                Modifier
                    .padding(start = maxWidth * fx, top = (maxHeight - card * 1.15f) * (fy / 0.70f).coerceIn(0f, 1f))
                    .width(card)
                    .graphicsLayer {
                        // Flies up from below the slide; no fade.
                        rotationZ = tilt * p + (1f - p) * tilt * 3f
                        translationY = (1f - p) * 900f * density
                        val s = 0.8f + 0.2f * p
                        scaleX = s
                        scaleY = s
                    }
                    .background(DA.ivory, RoundedCornerShape(6.dp))
                    .padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 18.dp),
            ) {
                AsyncImage(
                    // Software bitmaps, so a shared capture of the slide can include them.
                    ImageRequest.Builder(context).data(File(path)).allowHardware(false).size(600).build(),
                    contentDescription = stringResource(R.string.review_session_photo),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().aspectRatio(1f).background(DA.surface2),
                )
            }
        }
    }
}

private fun personaSlide(r: YearReview) = ReviewSlide("persona", DA.volt) { t ->
    SlideEyebrow(stringResource(R.string.review_one_word, r.year), t)
    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
        Sparkles(DA.volt, t, Modifier.fillMaxSize(), count = 22)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            tr(r.persona.title).split(" ").forEachIndexed { i, word ->
                val p = t.at(400 + i * 260, 800, overshoot(1.4f))
                BasicText(
                    word.uppercase(),
                    style = MaterialTheme.typography.displayLarge.copy(color = if (i == 0) DA.volt else DA.text, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center),
                    maxLines = 1,
                    autoSize = TextAutoSize.StepBased(minFontSize = 28.sp, maxFontSize = 80.sp),
                    modifier = Modifier.fillMaxWidth().graphicsLayer {
                        val s = p.coerceAtLeast(0f)
                        scaleX = s
                        scaleY = s
                        translationY = (1f - p) * 40f * density
                    },
                )
            }
        }
    }
    Headline(tr(r.persona.line), t, 1200)
    Body(personaWhy(r), t, 1500)
}

/** One line on what earned the persona, from the same numbers it was chosen from. */
private fun personaWhy(r: YearReview): String = when (r.persona.key) {
    "early_bird" -> appString(R.string.review_why_early)
    "night_owl", "night_rider" -> appString(R.string.review_why_night)
    "unbreakable" -> appString(R.string.review_why_streak, r.longestStreak?.days ?: 0)
    "metronome" -> appPlural(R.plurals.review_why_metronome, r.activeDays, r.activeDays)
    "explorer" -> appPlural(R.plurals.review_why_explorer, r.typesUsed, r.typesUsed)
    "rising_star", "fresh_start" -> appString(R.string.review_why_rising)
    else -> appPlural(R.plurals.review_why_default, r.activeDays, r.activeDays, formatDuration(r.totalSeconds))
}

private fun summarySlide(r: YearReview, types: Map<String, ActivityType>, miles: Boolean) = ReviewSlide("summary", DA.volt) { t ->
    SlideEyebrow(stringResource(R.string.review_my_year, r.year), t)
    Text(
        tr(r.persona.title), style = MaterialTheme.typography.displaySmall, color = DA.volt,
        modifier = Modifier.rise(t.at(100, 600)),
    )
    Spacer(Modifier.height(16.dp))
    val tiles = buildList {
        add(r.activeDays.grouped() to appPlural(R.plurals.review_active_days_label, r.activeDays))
        add(hoursText(r.activeHours) to stringResource(R.string.review_hours_moving))
        add(r.sessionCount.grouped() to appPlural(R.plurals.review_sessions_label, r.sessionCount))
        if (r.activeMeters > 0) add(formatDistance(r.activeMeters, miles) to stringResource(R.string.review_distance_label_short))
        r.longestStreak?.let { add("${it.days}" to appPlural(R.plurals.review_best_streak_label, it.days)) }
        r.topActivity?.let { top -> add((types[top.typeId]?.name ?: top.typeId) to stringResource(R.string.review_top_activity)) }
        if (r.badgeIds.isNotEmpty()) add("${r.badgeIds.size}" to appPlural(R.plurals.review_badges_label, r.badgeIds.size))
        r.busiestMonth?.let { add(monthName(it.month) to stringResource(R.string.review_busiest_month_label)) }
    }.take(8)
    tiles.chunked(2).forEachIndexed { row, pair ->
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            pair.forEachIndexed { col, (value, label) ->
                val i = row * 2 + col
                val p = t.at(250 + i * 110, 550)
                DACard(
                    Modifier.weight(1f).graphicsLayer {
                        val s = 0.92f + 0.08f * p
                        scaleX = s
                        scaleY = s
                        translationY = (1f - p) * 700f * density
                    },
                    padding = 14.dp,
                ) {
                    Text(value, style = MaterialTheme.typography.headlineSmall, color = if (i == 0) DA.volt else DA.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(label, style = MaterialTheme.typography.labelMedium, color = DA.muted, maxLines = 1)
                }
            }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
    Spacer(Modifier.weight(1f))
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).border(1.dp, DA.line, RoundedCornerShape(18.dp))
            .background(DA.volt.copy(alpha = 0.10f)).padding(14.dp).rise(t.at(1200, 600)),
    ) {
        Text(stringResource(R.string.review_closing, r.year + 1), style = MaterialTheme.typography.titleMedium, color = DA.text)
    }
}
