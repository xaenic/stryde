package com.dailyactive.domain

import com.dailyactive.data.ActivityType
import java.time.Instant
import java.time.ZoneId

/** Part of the day a session started in, for titles like "Morning Run". */
enum class DayPart { Morning, Lunch, Afternoon, Evening, Night }

/** Morning 5–11, lunch 11–14, afternoon 14–17, evening 17–21, night 21–5 (local hour). */
fun dayPart(hour: Int): DayPart = when (Math.floorMod(hour, 24)) {
    in 5..10 -> DayPart.Morning
    in 11..13 -> DayPart.Lunch
    in 14..16 -> DayPart.Afternoon
    in 17..20 -> DayPart.Evening
    else -> DayPart.Night
}

/** The short noun a built-in type goes by in a title: jogging is a run, cycling and motorcycle are rides. */
enum class TitleNoun { Run, Walk, Hike, Ride, Swim, Workout, Activity }

/** What a title names: a translated [TitleNoun], or a type's own name as the user wrote it. */
sealed interface TitleSubject {
    data class Noun(val noun: TitleNoun) : TitleSubject
    data class Named(val name: String) : TitleSubject
}

/** A derived session title, never stored: rendering picks the language. */
data class ActivityTitle(val part: DayPart, val subject: TitleSubject)

private val builtInNouns = mapOf(
    "jogging" to TitleNoun.Run,
    "walking" to TitleNoun.Walk,
    "hiking" to TitleNoun.Hike,
    "cycling" to TitleNoun.Ride,
    "motorcycle" to TitleNoun.Ride,
    "swimming" to TitleNoun.Swim,
    "gym" to TitleNoun.Workout,
)

/**
 * The noun for [type]. A built-in still under its shipped (or translated, [localizedDefault])
 * name gets its short noun; a renamed built-in or a custom type keeps the name the user chose.
 * A missing type (deleted) is just an activity.
 */
fun titleSubject(type: ActivityType?, localizedDefault: String? = null): TitleSubject {
    if (type == null || type.name.isBlank()) return TitleSubject.Noun(TitleNoun.Activity)
    val noun = builtInNouns[type.id]
    val unrenamed = type.builtIn && (type.name == builtInDefaultName(type.id) || type.name == localizedDefault)
    return if (noun != null && unrenamed) TitleSubject.Noun(noun) else TitleSubject.Named(type.name.trim())
}

fun activityTitle(startAt: Long, type: ActivityType?, zone: ZoneId = ZoneId.systemDefault(), localizedDefault: String? = null) =
    ActivityTitle(dayPart(Instant.ofEpochMilli(startAt).atZone(zone).hour), titleSubject(type, localizedDefault))

/**
 * The title in one language: [template] gives the part of day's pattern with `%1$s` where the
 * noun goes ("Morning %1$s", "%1$s por la mañana"), [noun] the translated noun.
 */
fun ActivityTitle.render(template: (DayPart) -> String, noun: (TitleNoun) -> String): String {
    val what = when (subject) {
        is TitleSubject.Noun -> noun(subject.noun)
        is TitleSubject.Named -> subject.name
    }
    return template(part).replace("%1\$s", what)
}
