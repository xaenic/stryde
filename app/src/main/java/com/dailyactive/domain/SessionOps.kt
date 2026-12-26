package com.dailyactive.domain

import com.dailyactive.data.ActivityType
import com.dailyactive.data.Session
import java.text.Normalizer

/**
 * "Log again": the same activity starting [now]. Ratings, notes and source are personal to that
 * day, so they are not copied; photos aren't either (each session owns its photo files).
 */
fun duplicateSession(original: Session, now: Long): Session = original.copy(
    id = 0,
    startAt = now,
    epochDay = 0, // SessionRepository.save derives it
    notes = "",
    effort = null,
    mood = null,
    source = "manual",
    createdAt = now,
    updatedAt = now,
)

/** A fresh, stable id for a user-made type, e.g. "custom-rock-climbing", never clashing with [taken]. */
fun newTypeId(name: String, taken: Set<String>): String {
    val slug = Normalizer.normalize(name, Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "")
        .lowercase()
        .replace(Regex("[^a-z0-9]+"), "-")
        .trim('-')
        .ifEmpty { "type" }
        .take(32)
    val base = "custom-$slug"
    if (base !in taken) return base
    var n = 2
    while ("$base-$n" in taken) n++
    return "$base-$n"
}

/** Built-ins keep their switches (their ids and meaning are fixed); custom types can change them. */
fun ActivityType.canEditFlags() = !builtIn
fun ActivityType.canDelete() = !builtIn

/** Next sort position after every existing type, so new types land at the end of pickers. */
fun nextSortOrder(types: List<ActivityType>) = (types.maxOfOrNull { it.sortOrder } ?: -1) + 1

/** Elevation gain: "+350 m", or "+1148 ft" when the user uses miles. */
fun formatElevation(meters: Double, miles: Boolean): String =
    if (miles) "+${Math.round(meters * 3.28084)} ft" else "+${Math.round(meters)} m"
