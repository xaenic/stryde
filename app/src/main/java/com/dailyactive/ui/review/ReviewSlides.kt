package com.dailyactive.ui.review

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
            Text("  ·  $year in review", style = MaterialTheme.typography.labelMedium, color = DA.muted)
        }
    }
}

/** Fades in and rises into place over a slide beat. graphicsLayer only. */
private fun Modifier.rise(p: Float, distance: Float = 28f) = graphicsLayer {
    alpha = p
    translationY = (1f - p) * distance * density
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
    SlideEyebrow("$year in review", t, DA.text2)
    Headline("Not enough data yet", t)
    val past = LocalDate.now().year > year
    Body(
        if (past) "Nothing was logged in $year, so there's no story to tell. Your next year can be different."
        else "Log a few sessions in $year and Stryde will turn them into your story: streaks, records, places and more.",
        t, 260,
    )
    Spacer(Modifier.height(20.dp))
    Button(
        onClick = { nav.back(); nav.logSession() },
        colors = ButtonDefaults.buttonColors(containerColor = DA.volt, contentColor = DA.voltInk),
        modifier = Modifier.rise(t.at(400, 600)),
    ) { Text("Log an activity") }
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
                    modifier = Modifier.graphicsLayer { alpha = p.coerceIn(0f, 1f); translationY = (1f - p) * 60f * density },
                )
            }
        }
    }
    Spacer(Modifier.weight(0.15f))
    SlideEyebrow("Your year in review", t)
    val who = name.takeIf { it.isNotBlank() }?.let { "$it, " } ?: ""
    Headline(if (r.depth == ReviewDepth.Sparse) "${who}your story is just getting started." else "${who}here's how you moved in ${r.year}.", t, 700)
    Body(
        if (r.depth == ReviewDepth.Sparse) "${r.sessionCount} ${if (r.sessionCount == 1) "session" else "sessions"} so far. Every story starts somewhere."
        else "${r.sessionCount.grouped()} sessions. Tap to see the highlights.",
        t, 900,
    )
    Spacer(Modifier.weight(0.2f))
}

private fun daysSlide(r: YearReview) = ReviewSlide("days", DA.volt) { t ->
    SlideEyebrow("Time well spent", t)
    val count = t.at(200, 1600)
    BigNumber((r.activeDays * count).roundToInt().grouped(), if (r.activeDays == 1) "active day" else "active days", t, 100, DA.volt)
    Spacer(Modifier.height(14.dp))
    BigNumber(hoursText(r.activeHours * t.at(500, 1600)), if (r.activeHours in 0.95..1.05) "hour on the move" else "hours on the move", t, 400)
    Spacer(Modifier.weight(1f))
    YearDots(r.year, r.activeDates, t, Modifier.fillMaxWidth().aspectRatio(53f / 7f))
    Spacer(Modifier.height(10.dp))
    Body("Every dot is a day of ${r.year}. The bright ones are the days you showed up.", t, 2200)
}

private fun topActivitySlide(r: YearReview, type: ActivityType?) = ReviewSlide("top", type?.tint ?: DA.volt) { t ->
    val top = r.topActivity!!
    val tint = type?.tint ?: DA.volt
    SlideEyebrow("Your top activity", t, tint)
    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
        ShareRing(top.share, tint, t, Modifier.fillMaxWidth().aspectRatio(1f))
        val pop = t.at(150, 800, overshoot(1.8f))
        Icon(
            iconFor(type?.icon ?: "bolt"), null, tint = tint,
            modifier = Modifier.size(120.dp).graphicsLayer { scaleX = pop; scaleY = pop; alpha = pop.coerceIn(0f, 1f) },
        )
    }
    Headline(type?.name ?: top.typeId, t, 500)
    Body("${top.sessions.grouped()} ${if (top.sessions == 1) "session" else "sessions"} · ${formatDuration(top.seconds)}", t, 700, DA.text)
    Body("${(top.share * 100 * t.at(300, 1400)).roundToInt()}% of all the time you logged.", t, 900)
}

private fun streakSlide(r: YearReview) = ReviewSlide("streak", DA.sunrise) { t ->
    val run = r.longestStreak!!
    SlideEyebrow("Longest streak", t, DA.sunrise)
    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
        Flame(t, Modifier.fillMaxWidth(0.85f).aspectRatio(0.9f))
    }
    BigNumber((run.days * t.at(300, 1500)).roundToInt().coerceAtLeast(1).grouped(), "days in a row", t, 300, DA.sunrise)
    Body("${run.start.format(dayMonth)} – ${run.end.format(dayMonth)}. Nothing could stop you.", t, 900)
}

private fun distanceSlide(r: YearReview, miles: Boolean) = ReviewSlide("distance", DA.sky) { t ->
    SlideEyebrow("Distance", t, DA.sky)
    val value = fromMeters(r.activeMeters, miles) * t.at(300, 2000)
    BigNumber(
        if (value < 10) String.format(Locale.getDefault(), "%.1f", value) else value.roundToInt().grouped(),
        "${distanceUnit(miles)} under your own power", t, 100, DA.sky,
    )
    Box(Modifier.fillMaxWidth().weight(1f).padding(vertical = 12.dp)) {
        RouteLine(t, DA.sky, Modifier.fillMaxSize())
        val landmark = r.distance?.landmark
        if (landmark?.from != null) {
            Text(landmark.from, style = MaterialTheme.typography.labelLarge, color = DA.text2, modifier = Modifier.align(Alignment.BottomStart).rise(t.at(300, 500)))
            Text(landmark.to.orEmpty(), style = MaterialTheme.typography.labelLarge, color = DA.text, modifier = Modifier.align(Alignment.TopEnd).rise(t.at(2100, 500)))
        }
    }
    r.distance?.let { c ->
        val verb = travelVerb(r.distanceTypeId)
        val mark = c.landmark
        val line = when {
            c.times < 1 -> "That's ${(c.times * 100).roundToInt()}% of ${mark.label}. A great start."
            mark.from != null && c.times < 1.5 -> "That's like you $verb from ${mark.from} to ${mark.to}."
            mark.from != null -> "That's like you $verb from ${mark.from} to ${mark.to}, ${String.format(Locale.getDefault(), "%.1f", c.times)} times over."
            else -> "That's ${String.format(Locale.getDefault(), "%.1f", c.times)}× ${mark.label}."
        }
        Headline(line, t, 2000)
    }
    if (r.rideMeters > 0) Body("Plus ${formatDistance(r.rideMeters, miles)} on two wheels.", t, 2400)
}

private fun monthsSlide(r: YearReview) = ReviewSlide("months", DA.volt) { t ->
    val best = r.busiestMonth!!
    SlideEyebrow("Busiest month", t)
    Headline("${monthName(best.month)} was your month.", t)
    Body("${formatDuration(best.seconds)} across ${best.sessions} ${if (best.sessions == 1) "session" else "sessions"}.", t, 300)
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
    SlideEyebrow("Favourite time of day", t, tint)
    Headline(
        when (time) {
            TimeOfDay.Morning -> "A morning person, through and through."
            TimeOfDay.Afternoon -> "Afternoons were yours."
            TimeOfDay.Evening -> "You came alive in the evening."
            TimeOfDay.Night -> "A creature of the night."
        },
        t,
    )
    Box(Modifier.fillMaxWidth().weight(1f).padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        HourDial(r.hourCounts, r.favouriteHour, tint, t, Modifier.fillMaxWidth().aspectRatio(1f))
    }
    r.favouriteHour?.let { h ->
        val sessions = r.hourCounts[h]
        Body("Most often you started around $h:00 ($sessions ${if (sessions == 1) "session" else "sessions"}).", t, 1600)
    }
}

private fun recordsSlide(r: YearReview, types: Map<String, ActivityType>, miles: Boolean) = ReviewSlide("records", DA.sunrise) { t ->
    Box(Modifier.fillMaxWidth().weight(1f)) {
        Sparkles(DA.sunrise, t, Modifier.fillMaxSize())
        Column {
            SlideEyebrow("Personal records", t, DA.sunrise)
            Headline("Your bests of ${r.year}", t)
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
        RecordKind.LongestSession -> Triple(Icons.Rounded.Timer, "Longest session", formatDuration(record.value.toInt()))
        RecordKind.Farthest -> Triple(Icons.Rounded.Route, "Farthest", formatDistance(record.value, miles))
        RecordKind.BiggestClimb -> Triple(
            Icons.Rounded.Terrain, "Biggest climb",
            if (miles) "${(record.value * 3.28084).roundToInt().grouped()} ft" else "${record.value.roundToInt().grouped()} m",
        )
        RecordKind.BiggestDay -> Triple(Icons.Rounded.Bolt, "Biggest day", formatDuration(record.value.toInt()))
        RecordKind.EarliestStart -> Triple(
            Icons.Rounded.WbTwilight, "Earliest start",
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
    SlideEyebrow("Badges", t, tint)
    BigNumber((earned.size * t.at(200, 1000)).roundToInt().grouped(), if (earned.size == 1) "badge earned in ${r.year}" else "badges earned in ${r.year}", t, 100, tint)
    Spacer(Modifier.weight(0.3f))
    shown.chunked(3).forEachIndexed { row, badges ->
        Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            badges.forEachIndexed { col, badge ->
                val i = row * 3 + col
                val pop = t.at(500 + i * 160, 700, overshoot(1.8f))
                Column(
                    Modifier.width(96.dp).graphicsLayer { scaleX = pop; scaleY = pop; alpha = pop.coerceIn(0f, 1f) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val shine = if (t.motion) ((t.ambient * 0.35f + i * 0.17f) % 1.6f) else -1f
                    Medallion(badgeIcon(badge.icon), MedalStyles.forTier(badge.tier), size = 76.dp, shine = shine, contentDescription = badge.title)
                    Text(badge.title, style = MaterialTheme.typography.labelMedium, color = DA.text2, textAlign = TextAlign.Center, maxLines = 2)
                }
            }
        }
    }
    Spacer(Modifier.weight(0.7f))
    if (earned.size > shown.size) Body("…and ${earned.size - shown.size} more.", t, 1600)
}

private fun placesSlide(r: YearReview) = ReviewSlide("places", DA.good) { t ->
    SlideEyebrow("Top places", t, DA.good)
    Headline(if (r.places.size == 1) "Your spot" else "Where you went", t)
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
    SlideEyebrow("${r.year} in pictures", t, DA.sky)
    Headline("Moments worth keeping", t)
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
                        alpha = p
                        rotationZ = tilt * p + (1f - p) * tilt * 3f
                        translationY = (1f - p) * 140f * density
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
                    contentDescription = "Session photo",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().aspectRatio(1f).background(DA.surface2),
                )
            }
        }
    }
}

private fun personaSlide(r: YearReview) = ReviewSlide("persona", DA.volt) { t ->
    SlideEyebrow("Your ${r.year} in one word", t)
    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
        Sparkles(DA.volt, t, Modifier.fillMaxSize(), count = 22)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            r.persona.title.split(" ").forEachIndexed { i, word ->
                val p = t.at(400 + i * 260, 800, overshoot(1.4f))
                BasicText(
                    word.uppercase(),
                    style = MaterialTheme.typography.displayLarge.copy(color = if (i == 0) DA.volt else DA.text, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center),
                    maxLines = 1,
                    autoSize = TextAutoSize.StepBased(minFontSize = 28.sp, maxFontSize = 80.sp),
                    modifier = Modifier.fillMaxWidth().graphicsLayer {
                        alpha = p.coerceIn(0f, 1f)
                        val s = 0.6f + 0.4f * p
                        scaleX = s
                        scaleY = s
                        translationY = (1f - p) * 40f * density
                    },
                )
            }
        }
    }
    Headline(r.persona.line, t, 1200)
    Body(personaWhy(r), t, 1500)
}

/** One line on what earned the persona, from the same numbers it was chosen from. */
private fun personaWhy(r: YearReview): String = when (r.persona.key) {
    "early_bird" -> "Most of your sessions started before 7:00."
    "night_owl", "night_rider" -> "So many of your sessions started after 20:00."
    "unbreakable" -> "A ${r.longestStreak?.days ?: 0}-day streak says it all."
    "metronome" -> "${r.activeDays} active days. That's a habit."
    "explorer" -> "${r.typesUsed} different activities this year."
    "rising_star", "fresh_start" -> "Keep logging and this word could change."
    else -> "${r.activeDays} active days · ${formatDuration(r.totalSeconds)} logged."
}

private fun summarySlide(r: YearReview, types: Map<String, ActivityType>, miles: Boolean) = ReviewSlide("summary", DA.volt) { t ->
    SlideEyebrow("My ${r.year} on Stryde", t)
    Text(
        r.persona.title, style = MaterialTheme.typography.displaySmall, color = DA.volt,
        modifier = Modifier.rise(t.at(100, 600)),
    )
    Spacer(Modifier.height(16.dp))
    val tiles = buildList {
        add(r.activeDays.grouped() to "active days")
        add(hoursText(r.activeHours) to "hours moving")
        add(r.sessionCount.grouped() to "sessions")
        if (r.activeMeters > 0) add(formatDistance(r.activeMeters, miles) to "distance")
        r.longestStreak?.let { add("${it.days}" to "day best streak") }
        r.topActivity?.let { top -> add((types[top.typeId]?.name ?: top.typeId) to "top activity") }
        if (r.badgeIds.isNotEmpty()) add("${r.badgeIds.size}" to "badges")
        r.busiestMonth?.let { add(monthName(it.month) to "busiest month") }
    }.take(8)
    tiles.chunked(2).forEachIndexed { row, pair ->
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            pair.forEachIndexed { col, (value, label) ->
                val i = row * 2 + col
                val p = t.at(250 + i * 110, 550)
                DACard(
                    Modifier.weight(1f).graphicsLayer {
                        alpha = p
                        val s = 0.92f + 0.08f * p
                        scaleX = s
                        scaleY = s
                        translationY = (1f - p) * 16f * density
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
        Text("Here's to an even more active ${r.year + 1}.", style = MaterialTheme.typography.titleMedium, color = DA.text)
    }
}
