package com.dailyactive.domain

import com.dailyactive.data.Session

/** One personal-record category. Best efforts have a [meters] target; lower time wins for them. */
enum class PrKind(val meters: Double? = null) {
    Fastest1k(1_000.0),
    FastestMile(METERS_PER_MILE_EXACT),
    Fastest5k(5_000.0),
    Fastest10k(10_000.0),
    FastestHalf(21_097.5),
    FastestMarathon(42_195.0),
    LongestDistance,
    LongestDuration,
    MostElevation;

    val isBestEffort get() = meters != null

    /** Best efforts are times (lower wins); the rest are amounts (higher wins). */
    fun beats(a: Double, b: Double) = if (isBestEffort) a < b else a > b

    companion object {
        val bestEfforts = entries.filter { it.isBestEffort }
    }
}

private const val METERS_PER_MILE_EXACT = 1609.344

/** A session's candidate values for every [PrKind] it can hold, plus how a best effort was measured. */
data class SessionEfforts(
    val sessionId: Long,
    val typeId: String,
    val startAt: Long,
    val epochDay: Long,
    val values: Map<PrKind, Double>,
    /** Best efforts timed from GPS track points rather than estimated from the whole session's pace. */
    val fromTrack: Set<PrKind> = emptySet(),
)

/** The holder of one record: [value] is seconds for best efforts, meters/seconds/meters otherwise. */
data class PersonalRecord(
    val kind: PrKind,
    val typeId: String,
    val sessionId: Long,
    val value: Double,
    val epochDay: Long,
    val startAt: Long,
    val fromTrack: Boolean = false,
)

/** Every record, by activity type, plus how many sessions each type has (records need context). */
data class RecordBook(
    val byType: Map<String, Map<PrKind, PersonalRecord>> = emptyMap(),
    val sessionCounts: Map<String, Int> = emptyMap(),
) {
    fun record(typeId: String, kind: PrKind) = byType[typeId]?.get(kind)

    /**
     * Records [sessionId] holds. A type's only session trivially holds them all, which is no
     * achievement, so nothing counts until a type has at least two sessions.
     */
    fun heldBy(sessionId: Long): List<PersonalRecord> = byType.flatMap { (typeId, records) ->
        if ((sessionCounts[typeId] ?: 0) < 2) emptyList() else records.values.filter { it.sessionId == sessionId }
    }.sortedBy { it.kind.ordinal }

    val isEmpty get() = byType.values.all { it.isEmpty() }
}

/**
 * The fastest time, in moving seconds, to cover [targetMeters] anywhere within a track, or null
 * when the track is shorter. Each leg is assumed to have a constant speed, so a window may start
 * or end part way through one. Legs with no distance (pauses, signal gaps) add no time.
 */
fun bestEffortSeconds(legs: List<GeoLeg>, targetMeters: Double): Double? {
    if (targetMeters <= 0) return null
    val moving = legs.filter { it.meters > 0 && it.seconds >= 0 }
    if (moving.sumOf { it.meters } < targetMeters - 1e-6) return null
    val n = moving.size
    // Prefix sums: c[i] / t[i] are the distance and time before leg i.
    val c = DoubleArray(n + 1)
    val t = DoubleArray(n + 1)
    for (i in 0 until n) {
        c[i + 1] = c[i] + moving[i].meters
        t[i + 1] = t[i] + moving[i].seconds
    }
    // Time at which the cumulative distance reaches d, with leg j the one containing d.
    fun timeAt(d: Double, j: Int): Double {
        val leg = moving[j]
        val into = ((d - c[j]) / leg.meters).coerceIn(0.0, 1.0)
        return t[j] + into * leg.seconds
    }
    var best = Double.MAX_VALUE
    // An optimal window starts or ends on a leg boundary, so trying both families is exact.
    var j = 0
    for (i in 0..n) { // windows starting at boundary i
        val endD = c[i] + targetMeters
        if (endD > c[n] + 1e-6) break
        if (j < i) j = i
        while (j < n && c[j + 1] < endD) j++
        if (j >= n) break
        best = minOf(best, timeAt(endD, j) - t[i])
    }
    var k = 0
    for (e in 0..n) { // windows ending at boundary e
        val startD = c[e] - targetMeters
        if (startD < -1e-6) continue
        while (k < n && c[k + 1] <= startD) k++
        if (k >= n) break
        best = minOf(best, t[e] - timeAt(startD.coerceAtLeast(0.0), k))
    }
    return best.takeIf { it < Double.MAX_VALUE }?.coerceAtLeast(0.0)
}

/**
 * Candidate record values for one session. [legs] are its GPS track legs, or empty without a
 * track. With [bestEfforts] off (types that don't count as active, like motorcycle rides) only
 * the distance, duration and elevation records apply.
 */
fun sessionEfforts(session: Session, legs: List<GeoLeg>, bestEfforts: Boolean, tracksDistance: Boolean = true): SessionEfforts {
    val values = mutableMapOf<PrKind, Double>()
    val fromTrack = mutableSetOf<PrKind>()
    val meters = session.distanceM?.takeIf { tracksDistance && it > 0 }
    if (session.durationSec > 0) values[PrKind.LongestDuration] = session.durationSec.toDouble()
    meters?.let { values[PrKind.LongestDistance] = it }
    session.elevationGainM?.takeIf { it > 0 }?.let { values[PrKind.MostElevation] = it }
    if (bestEfforts && tracksDistance) {
        for (kind in PrKind.bestEfforts) {
            val target = kind.meters!!
            val tracked = bestEffortSeconds(legs, target)?.takeIf { it > 0 }
            if (tracked != null) {
                values[kind] = tracked
                fromTrack += kind
            } else if (meters != null && meters >= target && session.durationSec > 0) {
                values[kind] = session.durationSec * target / meters
            }
        }
    }
    return SessionEfforts(session.id, session.typeId, session.startAt, session.epochDay, values, fromTrack)
}

/** The best value per type and kind. Ties go to the session that set it first. */
fun personalRecords(efforts: List<SessionEfforts>): RecordBook {
    val byType = mutableMapOf<String, MutableMap<PrKind, PersonalRecord>>()
    for (e in efforts.sortedWith(compareBy({ it.startAt }, { it.sessionId }))) {
        val records = byType.getOrPut(e.typeId) { mutableMapOf() }
        for ((kind, value) in e.values) {
            val current = records[kind]
            if (current == null || kind.beats(value, current.value)) {
                records[kind] = PersonalRecord(kind, e.typeId, e.sessionId, value, e.epochDay, e.startAt, kind in e.fromTrack)
            }
        }
    }
    return RecordBook(byType, efforts.groupingBy { it.typeId }.eachCount())
}

/** Key for remembering which session's record has already been celebrated. */
fun recordMarkKey(typeId: String, kind: PrKind) = "pr_${typeId}_${kind.name}"

/**
 * Records [sessionId] newly holds after a save. [acknowledged] maps [recordMarkKey] to the
 * holder already seen (celebrated or baselined); a missing key falls back to [before], the book
 * as it was before the save. [kinds] limits which categories count (e.g. no mile unless miles).
 */
fun newRecords(
    after: RecordBook,
    before: RecordBook,
    sessionId: Long,
    acknowledged: Map<String, Long?>,
    kinds: Set<PrKind> = PrKind.entries.toSet(),
): List<PersonalRecord> = after.heldBy(sessionId).filter { record ->
    if (record.kind !in kinds) return@filter false
    val key = recordMarkKey(record.typeId, record.kind)
    val seen = if (key in acknowledged) acknowledged[key] else before.record(record.typeId, record.kind)?.sessionId
    seen != sessionId
}

/** Which record kinds to show and celebrate: the mile only when distances are in miles. */
fun visibleRecordKinds(miles: Boolean): Set<PrKind> =
    PrKind.entries.filter { miles || it != PrKind.FastestMile }.toSet()

/** Seconds per km (or mile) for a best effort, for the "mile splits" line. */
fun bestEffortPace(record: PersonalRecord, miles: Boolean): Double? {
    val meters = record.kind.meters ?: return null
    return record.value / (meters / if (miles) METERS_PER_MILE_EXACT else 1000.0)
}
