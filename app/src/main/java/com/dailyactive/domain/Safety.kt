package com.dailyactive.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

/** People the user can text their position to while out. Only ever sent by the user's own tap. */
const val MAX_SAFETY_CONTACTS = 3

/** How long after "Back by" Stryde waits before asking "Are you OK?". */
const val CHECK_IN_GRACE_MINUTES = 15L

@Serializable
data class SafetyContact(val name: String, val phone: String)

/** In-case-of-emergency details shown on the full-screen card. Every field is optional. */
data class EmergencyInfo(
    val name: String = "",
    val bloodType: String = "",
    val allergies: String = "",
    val notes: String = "",
) {
    val isEmpty get() = listOf(name, bloodType, allergies, notes).all { it.isBlank() }
}

private val contactsJson = Json { ignoreUnknownKeys = true }

fun encodeSafetyContacts(contacts: List<SafetyContact>): String =
    contactsJson.encodeToString(ListSerializer(SafetyContact.serializer()), contacts.take(MAX_SAFETY_CONTACTS))

/** Reads what [encodeSafetyContacts] wrote. Anything unreadable means no contacts rather than a crash. */
fun decodeSafetyContacts(raw: String?): List<SafetyContact> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching { contactsJson.decodeFromString(ListSerializer(SafetyContact.serializer()), raw) }
        .getOrDefault(emptyList())
        .filter { normalizePhone(it.phone) != null }
        .take(MAX_SAFETY_CONTACTS)
}

/**
 * Keeps what an SMS app needs from a typed or picked number: digits and a leading "+".
 * Spaces, dashes, dots and brackets are dropped. Null when fewer than 3 digits remain.
 */
fun normalizePhone(raw: String): String? {
    val trimmed = raw.trim()
    val digits = trimmed.filter { it in '0'..'9' }
    if (digits.length < 3 || digits.length > 20) return null
    return if (trimmed.startsWith("+")) "+$digits" else digits
}

/** Adds [contact] unless the list is full or already has that number. Returns the new list. */
fun addSafetyContact(contacts: List<SafetyContact>, contact: SafetyContact): List<SafetyContact> {
    val phone = normalizePhone(contact.phone) ?: return contacts
    if (contacts.size >= MAX_SAFETY_CONTACTS || contacts.any { normalizePhone(it.phone) == phone }) return contacts
    return contacts + contact.copy(name = contact.name.trim().ifEmpty { phone }, phone = phone)
}

/** A coordinate as the map link wants it: dot decimal in every locale, 5 places (about 1 m). */
fun formatCoordinate(value: Double): String = String.format(Locale.ROOT, "%.5f", value)

/** An OpenStreetMap link that drops a marker on [position]: opens in any browser, no app needed. */
fun osmLink(position: RouteCoordinate, zoom: Int = 16): String {
    val lat = formatCoordinate(position.lat)
    val lon = formatCoordinate(position.lon)
    return "https://www.openstreetmap.org/?mlat=$lat&mlon=$lon#map=$zoom/$lat/$lon"
}

/** The recipients part of an smsto: URI. ";" is the separator Android's SMS apps accept. */
fun smsRecipients(contacts: List<SafetyContact>): String =
    contacts.mapNotNull { normalizePhone(it.phone) }.distinct().joinToString(";")

/**
 * The localised sentences of a location message. [intro] takes the activity (%1$s) and start
 * time (%2$s), [position] takes the map link (%1$s), [noPosition] is used before the first fix.
 */
data class SafetyWords(val intro: String, val position: String, val noPosition: String)

/** "I'm out for jogging with Stryde, started 06:12. Last position: https://…" */
fun safetyMessage(words: SafetyWords, activity: String, started: String, position: RouteCoordinate?): String {
    val intro = words.intro.replace("%1\$s", activity).replace("%2\$s", started)
    val where = if (position == null) words.noPosition else words.position.replace("%1\$s", osmLink(position))
    return "$intro $where"
}

/**
 * When to ask "Are you OK?": [CHECK_IN_GRACE_MINUTES] after the next [backBy] following [startedAt].
 * A "Back by" earlier in the day than the start means tomorrow (a late ride past midnight), but
 * one that is only a minute behind the start still means today, so picking the current minute
 * doesn't push the check-in a whole day away.
 */
fun checkInAlertAt(startedAt: Long, backBy: LocalTime, zone: ZoneId): Long {
    val start = Instant.ofEpochMilli(startedAt).atZone(zone)
    var due = start.toLocalDate().atTime(backBy).atZone(zone)
    if (due.toInstant().toEpochMilli() < startedAt - 60_000) due = start.toLocalDate().plusDays(1).atTime(backBy).atZone(zone)
    return due.plusMinutes(CHECK_IN_GRACE_MINUTES).toInstant().toEpochMilli()
}

/** How long the check-in work should wait from [now]; never negative. */
fun checkInDelay(now: Long, alertAt: Long): Long = (alertAt - now).coerceAtLeast(0)

/**
 * Whether the check-in should post now: only while a recording is still in progress (or was
 * interrupted and not finished), and not before its time. A few seconds early counts, since
 * WorkManager may run slightly ahead.
 */
fun shouldCheckIn(now: Long, alertAt: Long, recordingInProgress: Boolean): Boolean =
    recordingInProgress && alertAt > 0 && now >= alertAt - 5_000

/** Minutes since midnight, the form "Back by" is saved and restored in. */
fun minuteOfDay(time: LocalTime): Int = time.hour * 60 + time.minute

fun timeOfMinute(minute: Int): LocalTime = LocalTime.of(Math.floorMod(minute, 1440) / 60, Math.floorMod(minute, 60))
