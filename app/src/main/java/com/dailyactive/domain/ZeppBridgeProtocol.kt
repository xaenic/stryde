package com.dailyactive.domain

import com.dailyactive.data.ActivityType
import com.dailyactive.data.AppSettings
import com.dailyactive.data.Session
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import kotlin.random.Random

/*
 * The wire format between Stryde and the Zepp watch app's Side Service (watch-zepp/shared/bridge.js).
 * Pure: the socket server lives in zepp/LocalBridge.kt.
 *
 *   GET  /v1/summary   -> [WatchSummary]
 *   POST /v1/workouts  {"workouts": [WatchWorkout…]} -> {"accepted": [id…]}
 *
 * Every request carries "Authorization: Bearer <pairing code>".
 */

object PairingCode {
    /** No 0/O, 1/I/L: the code is read off one screen and typed on another. */
    const val ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"
    const val LENGTH = 8

    fun generate(random: Random = Random.Default): String =
        buildString { repeat(LENGTH) { append(ALPHABET[random.nextInt(ALPHABET.length)]) } }

    /** "k7q2-mx4p" → "K7Q2MX4P", the same normalization as the watch side. */
    fun normalize(code: String?): String = code.orEmpty().uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }

    /** "K7Q2MX4P" → "K7Q2 MX4P" for display. */
    fun grouped(code: String): String = code.chunked(4).joinToString(" ")

    /** Constant-time, so response timing doesn't leak how much of a guess was right. */
    fun matches(expected: String?, given: String?): Boolean {
        val e = normalize(expected)
        if (e.length != LENGTH) return false
        return MessageDigest.isEqual(e.toByteArray(), normalize(given).toByteArray())
    }

    /** The code from an "Authorization: Bearer …" header, or null. */
    fun fromAuthorization(header: String?): String? {
        val h = header?.trim() ?: return null
        if (!h.startsWith("Bearer ", ignoreCase = true)) return null
        return h.substring(7).trim().ifEmpty { null }
    }
}

@Serializable
data class WatchWorkout(
    val id: String,
    val typeId: String,
    val startAt: Long,
    val endAt: Long? = null,
    val durationSec: Int,
    val distanceM: Double? = null,
    val avgHr: Int? = null,
    val maxHr: Int? = null,
)

@Serializable
data class WatchWorkoutUpload(val workouts: List<WatchWorkout> = emptyList())

@Serializable
data class WatchAccepted(val accepted: List<String>)

@Serializable
data class WatchToday(val minutes: Int, val goalMinutes: Int)

@Serializable
data class WatchWeek(val days: List<Boolean>, val todayIndex: Int)

@Serializable
data class WatchType(val id: String, val name: String, val color: Long, val tracksDistance: Boolean, val countsAsActive: Boolean)

@Serializable
data class WatchSummary(
    val v: Int = 1,
    val app: String = "Stryde",
    val generatedAt: Long,
    val today: WatchToday,
    val streak: Int,
    val week: WatchWeek,
    val useMiles: Boolean,
    val types: List<WatchType>,
)

object ZeppBridgeProtocol {
    /** Session.source for workouts recorded on a Zepp watch. */
    const val SOURCE = "zepp"
    const val MAX_WORKOUTS_PER_REQUEST = 100
    private const val MAX_DURATION_SEC = 24 * 3600
    private const val MAX_DISTANCE_M = 1_000_000.0

    val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }

    /**
     * Workouts from a POST body. Malformed JSON throws IllegalArgumentException (a 400); entries
     * that make no sense (negative or day-long durations, future starts) are dropped one by one,
     * so one bad record can't block the rest of the queue.
     */
    fun parseUpload(body: String, now: Long = System.currentTimeMillis()): List<WatchWorkout> {
        val upload = try {
            json.decodeFromString(WatchWorkoutUpload.serializer(), body)
        } catch (e: Exception) {
            throw IllegalArgumentException("Not a workout upload", e)
        }
        return upload.workouts.take(MAX_WORKOUTS_PER_REQUEST).filter { isPlausible(it, now) }
    }

    fun isPlausible(w: WatchWorkout, now: Long): Boolean =
        w.id.isNotBlank() && w.id.length <= 64 &&
            w.typeId.isNotBlank() &&
            w.durationSec in 1..MAX_DURATION_SEC &&
            w.startAt in 1..(now + 10 * 60_000) &&
            (w.distanceM == null || w.distanceM in 0.0..MAX_DISTANCE_M)

    /**
     * The Session saved for [w]. An unknown type (deleted in Stryde since the last sync) falls back
     * to [fallbackTypeId], so the minutes still count.
     */
    fun toSession(w: WatchWorkout, knownTypeIds: Set<String>, fallbackTypeId: String): Session {
        val hr = when {
            w.avgHr != null && w.maxHr != null -> "Avg ${w.avgHr} bpm, max ${w.maxHr} bpm"
            w.avgHr != null -> "Avg ${w.avgHr} bpm"
            else -> null
        }
        return Session(
            typeId = if (w.typeId in knownTypeIds) w.typeId else fallbackTypeId,
            startAt = w.startAt,
            epochDay = 0, // SessionRepository.save derives it
            durationSec = w.durationSec,
            distanceM = w.distanceM?.takeIf { it > 0 },
            notes = listOfNotNull("Recorded on Zepp watch", hr).joinToString(". "),
            source = SOURCE,
        )
    }

    /** True when [existing] already holds this watch workout: same source, type and start. */
    fun isDuplicate(saved: Session, existing: List<Session>): Boolean =
        existing.any { it.source == SOURCE && it.startAt == saved.startAt && it.typeId == saved.typeId }

    fun summary(
        sessions: List<Session>,
        types: List<ActivityType>,
        settings: AppSettings,
        now: Instant,
        zone: ZoneId,
    ): WatchSummary {
        val today = now.atZone(zone).toLocalDate()
        val byId = types.associateBy { it.id }
        val minutes = activeMinutesByDay(sessions, byId)
        val active = activeDays(minutes, settings.activeDayMinutes)
        val monday = weekStart(today)
        return WatchSummary(
            generatedAt = now.toEpochMilli(),
            today = WatchToday(todaySummary(sessions, byId, today.toEpochDay(), settings.activeDayMinutes).countedMinutes, settings.activeDayMinutes),
            // The same streak Home shows: freezes bridge missed days.
            streak = currentStreakWithFreezes(active, today).streak,
            week = WatchWeek((0L..6L).map { monday.plusDays(it) in active }, (today.toEpochDay() - monday.toEpochDay()).toInt()),
            useMiles = settings.useMiles,
            types = types.filter { it.enabled }.map {
                WatchType(it.id, it.name, it.color and 0xFFFFFF, it.tracksDistance, it.countsAsActive)
            },
        )
    }

    fun encode(summary: WatchSummary): String = json.encodeToString(WatchSummary.serializer(), summary)
    fun encode(accepted: WatchAccepted): String = json.encodeToString(WatchAccepted.serializer(), accepted)

    /** The local days a workout could fall on, to look for duplicates without loading all history. */
    fun dayRange(w: WatchWorkout, zone: ZoneId): LongRange {
        val day = Instant.ofEpochMilli(w.startAt).atZone(zone).toLocalDate().toEpochDay()
        return (day - 1)..(day + 1)
    }
}
