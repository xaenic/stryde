package com.dailyactive.domain

import com.dailyactive.data.ActivityType
import com.dailyactive.data.Session
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/*
 * The Year in Review story (ui/review/): every number on every slide comes from here, so it can be
 * unit-tested without a device. Pure Kotlin, no Android.
 */

/** How much there is to tell: decides which slides show and how the intro is worded. */
enum class ReviewDepth { Empty, Sparse, Full }

/** Below this many sessions the story says "just getting started" and skips the thin slides. */
const val SPARSE_SESSIONS = 5

data class TopActivity(val typeId: String, val sessions: Int, val seconds: Int, val share: Float)

data class StreakRun(val days: Int, val start: LocalDate, val end: LocalDate)

/** A place to compare a distance with. [from]/[to] make it a route ("London to Brighton"). */
data class Landmark(val label: String, val meters: Double, val from: String? = null, val to: String? = null)

data class DistanceComparison(val landmark: Landmark, val times: Double)

data class MonthTotal(val month: Int, val sessions: Int, val seconds: Int)

enum class RecordKind { LongestSession, Farthest, BiggestClimb, BiggestDay, EarliestStart }

/** One personal record. [value] is seconds, meters or minute-of-day depending on [kind]. */
data class ReviewRecord(val kind: RecordKind, val value: Double, val epochDay: Long, val typeId: String?)

data class PlaceCount(val name: String, val sessions: Int)

data class Persona(val key: String, val title: String, val line: String)

data class YearReview(
    val year: Int,
    val depth: ReviewDepth,
    val sessionCount: Int,
    val activeDays: Int,
    /** The active dates themselves, for the day grid. */
    val activeDates: Set<LocalDate>,
    /** Seconds of sessions whose type counts as active. */
    val activeSeconds: Int,
    val totalSeconds: Int,
    /** Own-power distance: active types that track distance. */
    val activeMeters: Double,
    /** Distance on types that don't count as active (motorcycle rides). */
    val rideMeters: Double,
    val typesUsed: Int,
    val topActivity: TopActivity?,
    val longestStreak: StreakRun?,
    val distance: DistanceComparison?,
    /** The active type that covered the most ground (picks the verb: ran, hiked…). */
    val distanceTypeId: String?,
    val months: List<MonthTotal>,
    val busiestMonth: MonthTotal?,
    /** Sessions started in each hour 0..23. */
    val hourCounts: List<Int>,
    val favouriteTime: TimeOfDay?,
    val favouriteHour: Int?,
    val records: List<ReviewRecord>,
    val badgeIds: List<String>,
    val places: List<PlaceCount>,
    val photos: List<String>,
    val persona: Persona,
) {
    val activeHours: Double get() = activeSeconds / 3600.0
}

/** A local list of distances to compare a year with, shortest first. */
val LANDMARKS: List<Landmark> = listOf(
    Landmark("a lap of a running track", 400.0),
    Landmark("the Golden Gate Bridge", 2_737.0),
    Landmark("a parkrun", 5_000.0),
    Landmark("a half marathon", 21_097.5),
    Landmark("the English Channel", 33_000.0, "Dover", "Calais"),
    Landmark("a marathon", 42_195.0),
    Landmark("London to Brighton", 85_000.0, "London", "Brighton"),
    Landmark("Amsterdam to Rotterdam", 78_000.0, "Amsterdam", "Rotterdam"),
    Landmark("Manila to Baguio", 246_000.0, "Manila", "Baguio"),
    Landmark("Paris to Brussels", 264_000.0, "Paris", "Brussels"),
    Landmark("Lisbon to Madrid", 503_000.0, "Lisbon", "Madrid"),
    Landmark("London to Edinburgh", 534_000.0, "London", "Edinburgh"),
    Landmark("San Francisco to Los Angeles", 560_000.0, "San Francisco", "Los Angeles"),
    Landmark("Sydney to Melbourne", 713_000.0, "Sydney", "Melbourne"),
    Landmark("the Camino de Santiago", 780_000.0, "Saint-Jean-Pied-de-Port", "Santiago"),
    Landmark("New York to Chicago", 1_145_000.0, "New York", "Chicago"),
    Landmark("Land's End to John o' Groats", 1_407_000.0, "Land's End", "John o' Groats"),
    Landmark("the Appalachian Trail", 3_500_000.0, "Georgia", "Maine"),
    Landmark("New York to Los Angeles", 3_940_000.0, "New York", "Los Angeles"),
).sortedBy { it.meters }

/**
 * The biggest landmark the distance covers at least once, or the smallest one as a fraction when
 * the distance is shorter than all of them. Null with no distance.
 */
fun compareDistance(meters: Double, landmarks: List<Landmark> = LANDMARKS): DistanceComparison? {
    if (meters <= 0 || landmarks.isEmpty()) return null
    val sorted = landmarks.sortedBy { it.meters }
    val best = sorted.lastOrNull { it.meters <= meters } ?: sorted.first()
    return DistanceComparison(best, meters / best.meters)
}

/** The verb for "you ___ from X to Y", from the activity that covered the most ground. */
fun travelVerb(typeId: String?): String = when (typeId) {
    "jogging" -> "ran"
    "cycling" -> "rode"
    "swimming" -> "swam"
    "hiking" -> "hiked"
    else -> "walked"
}

/**
 * The Home card shows the review for the year that is ending or just ended: all of December and
 * all of January. Null the rest of the year (the Stats screen has a preview button anytime).
 */
fun homeReviewYear(today: LocalDate): Int? = when (today.monthValue) {
    12 -> today.year
    1 -> today.year - 1
    else -> null
}

fun yearReview(
    year: Int,
    sessions: List<Session>,
    types: Map<String, ActivityType>,
    activeDayMinutes: Int,
    photosBySession: Map<Long, List<String>> = emptyMap(),
    badgeUnlocks: Map<String, Long> = emptyMap(),
    zone: ZoneId = ZoneId.systemDefault(),
): YearReview {
    val first = LocalDate.of(year, 1, 1).toEpochDay()
    val last = LocalDate.of(year, 12, 31).toEpochDay()
    val inYear = sessions.filter { it.epochDay in first..last }.sortedBy { it.startAt }
    fun counts(s: Session) = types[s.typeId]?.countsAsActive ?: true
    val active = inYear.filter(::counts)

    val minutes = activeMinutesByDay(inYear, types)
    val activeDates = activeDays(minutes, activeDayMinutes)
    val activeSeconds = active.sumOf { it.durationSec }
    val activeMeters = active.filter { types[it.typeId]?.tracksDistance != false }.sumOf { it.distanceM ?: 0.0 }
    val rideMeters = inYear.filterNot(::counts).sumOf { it.distanceM ?: 0.0 }

    val top = inYear.groupBy { it.typeId }.map { (id, list) -> Triple(id, list.size, list.sumOf { it.durationSec }) }
        .sortedWith(compareByDescending<Triple<String, Int, Int>> { it.third }.thenByDescending { it.second }.thenBy { it.first })
        .firstOrNull()?.let { (id, n, sec) ->
            val total = inYear.sumOf { it.durationSec }
            TopActivity(id, n, sec, if (total > 0) sec.toFloat() / total else n.toFloat() / inYear.size)
        }

    val months = (1..12).map { m ->
        val list = inYear.filter { LocalDate.ofEpochDay(it.epochDay).monthValue == m }
        MonthTotal(m, list.size, list.sumOf { it.durationSec })
    }
    val busiest = months.filter { it.sessions > 0 }
        .maxWithOrNull(compareBy<MonthTotal> { it.seconds }.thenBy { it.sessions }.thenByDescending { it.month })

    val hours = IntArray(24)
    inYear.forEach { hours[hourOf(it, zone)]++ }
    val favouriteHour = hours.indices.filter { hours[it] > 0 }.maxWithOrNull(compareBy<Int> { hours[it] }.thenByDescending { it })
    val byTime = inYear.groupBy { TimeOfDay.atHour(hourOf(it, zone)) }
    val favouriteTime = byTime.entries.maxWithOrNull(
        compareBy<Map.Entry<TimeOfDay, List<Session>>> { it.value.size }
            .thenBy { e -> e.value.sumOf { it.durationSec } }
            .thenByDescending { it.key.ordinal },
    )?.key

    val streak = longestRun(activeDates)
    val distanceLeader = active.filter { (it.distanceM ?: 0.0) > 0 }.groupBy { it.typeId }
        .maxByOrNull { (_, list) -> list.sumOf { it.distanceM ?: 0.0 } }?.key

    val depth = when {
        inYear.isEmpty() -> ReviewDepth.Empty
        inYear.size < SPARSE_SESSIONS -> ReviewDepth.Sparse
        else -> ReviewDepth.Full
    }
    val signals = PersonaSignals(
        sessions = inYear.size,
        activeDays = activeDates.size,
        streak = streak?.days ?: 0,
        typesUsed = inYear.map { it.typeId }.distinct().size,
        topTypeId = top?.typeId,
        topShare = top?.share ?: 0f,
        earlyShare = share(inYear) { hourOf(it, zone) < 7 && hourOf(it, zone) >= 4 },
        nightShare = share(inYear) { hourOf(it, zone) >= 20 || hourOf(it, zone) < 4 },
        weekendShare = share(inYear) { LocalDate.ofEpochDay(it.epochDay).dayOfWeek.value >= DayOfWeek.SATURDAY.value },
        rideShare = share(inYear) { !counts(it) },
        activeKm = activeMeters / 1000.0,
        climbM = inYear.sumOf { it.elevationGainM ?: 0.0 },
        averageMinutes = if (inYear.isEmpty()) 0.0 else inYear.sumOf { it.durationSec } / 60.0 / inYear.size,
    )

    return YearReview(
        year = year,
        depth = depth,
        sessionCount = inYear.size,
        activeDays = activeDates.size,
        activeDates = activeDates,
        activeSeconds = activeSeconds,
        totalSeconds = inYear.sumOf { it.durationSec },
        activeMeters = activeMeters,
        rideMeters = rideMeters,
        typesUsed = signals.typesUsed,
        topActivity = top,
        longestStreak = streak,
        distance = compareDistance(activeMeters),
        distanceTypeId = distanceLeader,
        months = months,
        busiestMonth = busiest,
        hourCounts = hours.toList(),
        favouriteTime = favouriteTime,
        favouriteHour = favouriteHour,
        records = records(inYear, active, types, zone),
        badgeIds = badgeUnlocks.filterValues { Instant.ofEpochMilli(it).atZone(zone).year == year }
            .entries.sortedBy { it.value }.map { it.key },
        places = topPlaces(inYear),
        photos = spreadPhotos(inYear.flatMap { photosBySession[it.id].orEmpty() }, 9),
        persona = persona(signals),
    )
}

private fun hourOf(s: Session, zone: ZoneId) = Instant.ofEpochMilli(s.startAt).atZone(zone).hour

private inline fun share(list: List<Session>, predicate: (Session) -> Boolean): Float =
    if (list.isEmpty()) 0f else list.count(predicate).toFloat() / list.size

/** The longest run of consecutive dates, with where it starts and ends (the earliest on a tie). */
fun longestRun(dates: Set<LocalDate>): StreakRun? {
    var best: StreakRun? = null
    for (day in dates.sorted()) {
        if (day.minusDays(1) in dates) continue
        var end = day
        while (end.plusDays(1) in dates) end = end.plusDays(1)
        val length = (end.toEpochDay() - day.toEpochDay() + 1).toInt()
        if (best == null || length > best.days) best = StreakRun(length, day, end)
    }
    return best
}

/** The year's personal records, in slide order. Distance records only use types that track distance. */
fun records(inYear: List<Session>, active: List<Session>, types: Map<String, ActivityType>, zone: ZoneId): List<ReviewRecord> = buildList {
    inYear.maxWithOrNull(compareBy<Session> { it.durationSec }.thenByDescending { it.startAt })?.takeIf { it.durationSec > 0 }?.let {
        add(ReviewRecord(RecordKind.LongestSession, it.durationSec.toDouble(), it.epochDay, it.typeId))
    }
    inYear.filter { types[it.typeId]?.tracksDistance != false && (it.distanceM ?: 0.0) > 0 }
        .maxWithOrNull(compareBy<Session> { it.distanceM!! }.thenByDescending { it.startAt })?.let {
            add(ReviewRecord(RecordKind.Farthest, it.distanceM!!, it.epochDay, it.typeId))
        }
    inYear.filter { (it.elevationGainM ?: 0.0) > 0 }.maxWithOrNull(compareBy<Session> { it.elevationGainM!! }.thenByDescending { it.startAt })?.let {
        add(ReviewRecord(RecordKind.BiggestClimb, it.elevationGainM!!, it.epochDay, it.typeId))
    }
    // Only days with several sessions: a one-session day is already the longest-session record.
    active.groupBy { it.epochDay }.filterValues { it.size > 1 }.maxWithOrNull(
        compareBy<Map.Entry<Long, List<Session>>> { e -> e.value.sumOf { it.durationSec } }.thenByDescending { it.key },
    )?.let { (day, list) ->
        add(ReviewRecord(RecordKind.BiggestDay, list.sumOf { it.durationSec }.toDouble(), day, null))
    }
    active.minWithOrNull(compareBy<Session> { minuteOfDay(it, zone) }.thenBy { it.startAt })?.takeIf { minuteOfDay(it, zone) < 9 * 60 }?.let {
        add(ReviewRecord(RecordKind.EarliestStart, minuteOfDay(it, zone).toDouble(), it.epochDay, it.typeId))
    }
}

private fun minuteOfDay(s: Session, zone: ZoneId) = Instant.ofEpochMilli(s.startAt).atZone(zone).let { it.hour * 60 + it.minute }

/**
 * The five places visited most. Names are matched ignoring case and spaces around them; the
 * spelling used most often is shown.
 */
fun topPlaces(sessions: List<Session>, limit: Int = 5): List<PlaceCount> =
    sessions.map { it.place.trim() }.filter { it.isNotEmpty() }
        .groupBy { it.lowercase() }.values
        .map { names ->
            val shown = names.groupingBy { it }.eachCount().entries
                .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).first().key
            PlaceCount(shown, names.size)
        }
        .sortedWith(compareByDescending<PlaceCount> { it.sessions }.thenBy { it.name.lowercase() })
        .take(limit)

/** Up to [count] items spread evenly from first to last, so a collage covers the whole year. */
fun <T> spreadPhotos(items: List<T>, count: Int): List<T> {
    if (items.size <= count) return items
    if (count <= 0) return emptyList()
    if (count == 1) return listOf(items.first())
    return List(count) { i -> items[(i * (items.size - 1).toDouble() / (count - 1)).toInt()] }
}

/** What the persona looks at; shares are 0..1. */
data class PersonaSignals(
    val sessions: Int,
    val activeDays: Int,
    val streak: Int,
    val typesUsed: Int,
    val topTypeId: String?,
    val topShare: Float,
    val earlyShare: Float,
    val nightShare: Float,
    val weekendShare: Float,
    val rideShare: Float,
    val activeKm: Double,
    val climbM: Double,
    val averageMinutes: Double,
)

/**
 * "Your year in one word". Each candidate scores how strongly the year fits it (around 1 = a clear
 * fit); the highest wins and ties go to the earlier candidate, so the same stats always give the
 * same word.
 */
fun persona(s: PersonaSignals): Persona {
    if (s.sessions == 0) return Persona("fresh_start", "Fresh Start", "Your story starts with the first session.")
    if (s.sessions < SPARSE_SESSIONS) return Persona("rising_star", "Rising Star", "A few sessions in, and already moving.")
    val top = s.topTypeId
    val candidates = listOf(
        Persona("night_rider", "Night Rider", "After dark, on two wheels.") to
            if (s.rideShare >= 0.3f) s.nightShare * 2.5f + s.rideShare else 0f,
        Persona("night_owl", "Night Owl", "Your best moves came after dark.") to s.nightShare * 2f,
        Persona("early_bird", "Early Bird", "Out the door before the world woke up.") to s.earlyShare * 2.2f,
        Persona("unbreakable", "Unbreakable", "Day after day, you just kept going.") to s.streak / 30f,
        Persona("metronome", "Metronome", "Steady, regular, relentless.") to s.activeDays / 200f,
        Persona("trailblazer", "Trailblazer", "Up the hills and off the beaten path.") to
            (if (top == "hiking") s.topShare * 1.4f else 0f) + (s.climbM / 5_000.0).toFloat(),
        Persona("road_captain", "Road Captain", "Miles of open road behind you.") to s.rideShare * 1.6f,
        Persona("pacesetter", "Pacesetter", "Lace up, head out, set the pace.") to if (top == "jogging") s.topShare * 1.5f else 0f,
        Persona("wave_maker", "Wave Maker", "Length after length after length.") to if (top == "swimming") s.topShare * 1.5f else 0f,
        Persona("spoke_spinner", "Spoke Spinner", "Two wheels, all your own power.") to if (top == "cycling") s.topShare * 1.5f else 0f,
        Persona("iron_will", "Iron Will", "Rep by rep, you built it.") to if (top == "gym") s.topShare * 1.5f else 0f,
        Persona("distance_machine", "Distance Machine", "Kilometre after kilometre.") to (s.activeKm / 750.0).toFloat(),
        Persona("weekend_warrior", "Weekend Warrior", "Saturdays and Sundays belong to you.") to
            if (s.weekendShare >= 0.5f) s.weekendShare * 1.5f else 0f,
        Persona("explorer", "Explorer", "Always trying something new.") to s.typesUsed / 5f,
        Persona("endurance_engine", "Endurance Engine", "Long sessions, no shortcuts.") to (s.averageMinutes / 100.0).toFloat(),
    )
    val (best, score) = candidates.fold(candidates.first()) { acc, c -> if (c.second > acc.second) c else acc }
    return if (score >= 0.6f) best else Persona("mover", "Mover", "You showed up and kept moving.")
}
