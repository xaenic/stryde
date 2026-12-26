package com.dailyactive.domain

import com.dailyactive.data.ActivityType
import com.dailyactive.data.Session

/*
 * Pure rules for Health Connect sync: which Stryde type a workout becomes, which app it came from,
 * whether it duplicates something already logged, and what to send back. The health/ package turns
 * Health Connect records into [HcWorkout] and exercise-type ints into the stable keys used here
 * (the constant's name in lower case, e.g. "running_treadmill").
 */

/** Session.source for sessions imported from Health Connect. */
const val HEALTH_SOURCE = "health"

/** Prefix of the ids of types Stryde creates for workouts it has no built-in type for. */
const val HEALTH_TYPE_PREFIX = "hc-"

/** A workout read from Health Connect, already summed up with its distance, calories and heart rate. */
data class HcWorkout(
    val recordId: String,
    val originPackage: String,
    val exerciseKey: String,
    val startMs: Long,
    val endMs: Long,
    val lastModifiedMs: Long,
    val title: String? = null,
    val notes: String? = null,
    val distanceM: Double? = null,
    val calories: Double? = null,
    val elevationGainM: Double? = null,
    val avgHr: Int? = null,
    val minHr: Int? = null,
    val maxHr: Int? = null,
) {
    val durationSec: Int get() = ((endMs - startMs) / 1000).coerceAtLeast(0).toInt()
}

sealed interface TypeTarget {
    data class BuiltIn(val id: String) : TypeTarget
    data class Custom(val id: String, val name: String, val icon: String, val tracksDistance: Boolean) : TypeTarget
}

private val builtInTargets = mapOf(
    "hiking" to "hiking",
    "running" to "jogging",
    "running_treadmill" to "jogging",
    "walking" to "walking",
    "biking" to "cycling",
    "biking_stationary" to "cycling",
    "swimming_pool" to "swimming",
    "swimming_open_water" to "swimming",
    "strength_training" to "gym",
    "weightlifting" to "gym",
    "calisthenics" to "gym",
)

/** Name and icon key (ui/components ActivityIcons) for workouts that get their own custom type. */
private val customLooks = mapOf(
    "yoga" to ("Yoga" to "yoga"),
    "pilates" to ("Pilates" to "pilates"),
    "stretching" to ("Stretching" to "stretching"),
    "guided_breathing" to ("Breathing" to "yoga"),
    "rowing" to ("Rowing" to "rowing"),
    "rowing_machine" to ("Rowing machine" to "rowing"),
    "paddling" to ("Paddling" to "kayaking"),
    "sailing" to ("Sailing" to "sailing"),
    "surfing" to ("Surfing" to "surfing"),
    "scuba_diving" to ("Diving" to "diving"),
    "water_polo" to ("Water polo" to "swimming"),
    "skiing" to ("Skiing" to "skiing"),
    "snowboarding" to ("Snowboarding" to "snowboarding"),
    "snowshoeing" to ("Snowshoeing" to "snowshoeing"),
    "ice_skating" to ("Ice skating" to "skating"),
    "skating" to ("Skating" to "rollerskating"),
    "rock_climbing" to ("Climbing" to "climbing"),
    "paragliding" to ("Paragliding" to "paragliding"),
    "tennis" to ("Tennis" to "tennis"),
    "table_tennis" to ("Table tennis" to "tennis"),
    "badminton" to ("Badminton" to "badminton"),
    "squash" to ("Squash" to "tennis"),
    "racquetball" to ("Racquetball" to "tennis"),
    "basketball" to ("Basketball" to "basketball"),
    "soccer" to ("Football" to "football"),
    "volleyball" to ("Volleyball" to "volleyball"),
    "dancing" to ("Dance" to "dance"),
    "boxing" to ("Boxing" to "boxing"),
    "martial_arts" to ("Martial arts" to "martial-arts"),
    "golf" to ("Golf" to "golf"),
    "high_intensity_interval_training" to ("HIIT" to "bolt"),
    "boot_camp" to ("Boot camp" to "bolt"),
    "exercise_class" to ("Exercise class" to "bolt"),
    "elliptical" to ("Elliptical" to "bolt"),
    "stair_climbing" to ("Stair climbing" to "trail"),
    "stair_climbing_machine" to ("Stair machine" to "trail"),
    "wheelchair" to ("Wheelchair" to "bolt"),
    "other_workout" to ("Workout" to "bolt"),
)

/** Workouts that cover ground, so their custom type tracks distance. */
private val distanceKeys = setOf(
    "rowing", "paddling", "sailing", "surfing", "skiing", "snowshoeing", "ice_skating", "skating",
    "wheelchair", "paragliding", "water_polo",
)

/** Which Stryde type a Health Connect exercise key becomes. Unknown keys get a custom type of their own. */
fun targetTypeFor(exerciseKey: String): TypeTarget {
    val key = exerciseKey.lowercase().ifBlank { "other_workout" }
    builtInTargets[key]?.let { return TypeTarget.BuiltIn(it) }
    val (name, icon) = customLooks[key] ?: (prettyKey(key) to "bolt")
    return TypeTarget.Custom(HEALTH_TYPE_PREFIX + key, name, icon, tracksDistance = key in distanceKeys)
}

private fun prettyKey(key: String) = key.split('_').filter { it.isNotBlank() }
    .joinToString(" ").replaceFirstChar { it.uppercase() }.ifBlank { "Workout" }

/**
 * The type id to file a workout under, plus a type to save first when it must be created or switched
 * on. Reuses an existing type with the same id, or one the user made with the same name ("Yoga").
 */
data class ResolvedType(val id: String, val toSave: ActivityType?)

fun resolveType(target: TypeTarget, existing: List<ActivityType>): ResolvedType {
    val found = when (target) {
        is TypeTarget.BuiltIn -> existing.firstOrNull { it.id == target.id }
        is TypeTarget.Custom -> existing.firstOrNull { it.id == target.id }
            ?: existing.firstOrNull { it.name.trim().equals(target.name, ignoreCase = true) }
    }
    if (found != null) return ResolvedType(found.id, if (found.enabled) null else found.copy(enabled = true))
    return when (target) {
        // Built-ins are seeded on launch; if one is missing, fall back to its definition.
        is TypeTarget.BuiltIn -> {
            val builtIn = BuiltInTypes.all.firstOrNull { it.id == target.id }
            ResolvedType(target.id, builtIn?.copy(enabled = true))
        }
        is TypeTarget.Custom -> ResolvedType(
            target.id,
            ActivityType(
                id = target.id, name = target.name, icon = target.icon,
                color = TypeSwatches.all[Math.floorMod(target.id.hashCode(), TypeSwatches.all.size)],
                tracksDistance = target.tracksDistance,
                sortOrder = (existing.maxOfOrNull { it.sortOrder } ?: 0) + 1,
            ),
        )
    }
}

/** The Health Connect exercise key a Stryde type is written as. */
fun exerciseKeyFor(type: ActivityType?): String {
    if (type == null) return "other_workout"
    if (type.id.startsWith(HEALTH_TYPE_PREFIX)) return type.id.removePrefix(HEALTH_TYPE_PREFIX)
    when (type.id) {
        "hiking" -> return "hiking"
        "jogging" -> return "running"
        "walking" -> return "walking"
        "cycling" -> return "biking"
        "swimming" -> return "swimming_pool"
        "gym" -> return "strength_training"
    }
    // User-made types: guess from the icon they picked.
    return when (type.icon) {
        "hiking", "trail", "park", "nordic-walking" -> "hiking"
        "jogging" -> "running"
        "walking" -> "walking"
        "cycling" -> "biking"
        "swimming" -> "swimming_pool"
        "gym" -> "strength_training"
        "yoga" -> "yoga"
        "pilates" -> "pilates"
        "stretching" -> "stretching"
        "rowing" -> "rowing"
        "kayaking" -> "paddling"
        "skiing" -> "skiing"
        "snowboarding" -> "snowboarding"
        "skating" -> "ice_skating"
        "rollerskating", "skateboarding" -> "skating"
        "tennis" -> "tennis"
        "badminton" -> "badminton"
        "basketball" -> "basketball"
        "football" -> "soccer"
        "volleyball" -> "volleyball"
        "dance" -> "dancing"
        "boxing" -> "boxing"
        "martial-arts" -> "martial_arts"
        "golf" -> "golf"
        "surfing" -> "surfing"
        "sailing" -> "sailing"
        "diving" -> "scuba_diving"
        "snowshoeing" -> "snowshoeing"
        "paragliding" -> "paragliding"
        "climbing" -> "rock_climbing"
        else -> "other_workout"
    }
}

// ---- sources -----------------------------------------------------------------------------------

private val knownSources = mapOf(
    "com.huami.watch.hmwatchmanager" to "Zepp",
    "com.huami.watch.hmwatchmanager.global" to "Zepp",
    "com.zepp.health" to "Zepp",
    "com.xiaomi.wearable" to "Mi Fitness",
    "com.mi.health" to "Mi Fitness",
    "com.xiaomi.hm.health" to "Zepp Life",
    "com.sec.android.app.shealth" to "Samsung Health",
    "com.google.android.apps.fitness" to "Fit",
    "com.google.android.apps.healthdata" to "Health Connect",
    "com.fitbit.FitbitMobile" to "Fitbit",
    "com.garmin.android.apps.connectmobile" to "Garmin Connect",
    "com.strava" to "Strava",
    "com.huawei.health" to "Huawei Health",
    "com.ouraring.oura" to "Oura",
    "com.withings.wiscale2" to "Withings",
    "fi.polar.polarflow" to "Polar Flow",
    "com.stt.android.suunto" to "Suunto",
    "com.coros.coros" to "COROS",
    "com.wahoofitness.fitness" to "Wahoo",
    "com.whoop.android" to "WHOOP",
    "com.runtastic.android" to "adidas Running",
    "com.nike.plusgps" to "Nike Run Club",
    "com.oneplus.health" to "OHealth",
    "com.heytap.health.international" to "OHealth",
)

/**
 * A readable name for the app a workout came from: a known name first, then the label Android
 * reports ([installedLabel]), then the package itself.
 */
fun healthSourceName(packageName: String, installedLabel: String? = null): String =
    knownSources[packageName] ?: installedLabel?.trim()?.takeIf { it.isNotEmpty() } ?: packageName.ifBlank { "Another app" }

// ---- dedupe --------------------------------------------------------------------------------------

/** A Stryde session's time span, for the overlap check. Times are epoch millis. */
data class SessionSpan(val sessionId: Long, val startMs: Long, val endMs: Long)

/** How much two spans overlap, as a share of the shorter one (0..1). */
fun overlapFraction(aStart: Long, aEnd: Long, bStart: Long, bEnd: Long): Double {
    val shorter = minOf(aEnd - aStart, bEnd - bStart)
    if (shorter <= 0) {
        // A zero-length span counts as a full match when its moment falls inside the other one.
        val (point, from, to) = if (aEnd - aStart <= 0) Triple(aStart, bStart, bEnd) else Triple(bStart, aStart, aEnd)
        return if (point in from..to) 1.0 else 0.0
    }
    val overlap = minOf(aEnd, bEnd) - maxOf(aStart, bStart)
    if (overlap <= 0) return 0.0
    return (overlap.toDouble() / shorter).coerceIn(0.0, 1.0)
}

/**
 * The session [workout] duplicates, if any: the one it overlaps most, when that covers at least
 * [threshold] of the shorter of the two. Logging the same run by hand and on a watch counts once.
 */
fun findOverlap(workout: HcWorkout, candidates: List<SessionSpan>, threshold: Double = 0.5): Long? =
    candidates
        .map { it to overlapFraction(workout.startMs, workout.endMs, it.startMs, it.endMs) }
        .filter { it.second >= threshold }
        .maxByOrNull { it.second }
        ?.first?.sessionId

// ---- links and decisions -----------------------------------------------------------------------

object LinkKind {
    /** A Health Connect workout that became a Stryde session. */
    const val IMPORT = "import"

    /** A Health Connect workout folded into a session the user had already logged. */
    const val MERGE = "merge"

    /** A Stryde session written to Health Connect. Its record id is our client record id. */
    const val EXPORT = "export"
}

/** What a stored link says about a record. [sessionId] is null once the session was deleted in Stryde. */
data class LinkState(val sessionId: Long?, val kind: String, val version: Long, val linkedAt: Long = 0)

sealed interface ImportDecision {
    data object Create : ImportDecision
    data class Update(val sessionId: Long) : ImportDecision
    data class Merge(val sessionId: Long) : ImportDecision
    data class Skip(val reason: SkipReason) : ImportDecision
}

enum class SkipReason { OwnRecord, SourceOff, AlreadyImported, DeletedInStryde, TooShort }

/**
 * What to do with one workout. Our own records never come back in; a workout already linked is
 * only refreshed when it changed in Health Connect; a session deleted in Stryde stays deleted.
 */
fun decideImport(
    workout: HcWorkout,
    ownPackage: String,
    link: LinkState?,
    disabledSources: Set<String>,
    candidates: List<SessionSpan>,
): ImportDecision {
    if (workout.originPackage == ownPackage) return ImportDecision.Skip(SkipReason.OwnRecord)
    if (link != null) {
        val id = link.sessionId ?: return ImportDecision.Skip(SkipReason.DeletedInStryde)
        return if (link.kind == LinkKind.IMPORT && workout.lastModifiedMs > link.version) ImportDecision.Update(id)
        else ImportDecision.Skip(SkipReason.AlreadyImported)
    }
    if (workout.originPackage in disabledSources) return ImportDecision.Skip(SkipReason.SourceOff)
    if (workout.durationSec < 60) return ImportDecision.Skip(SkipReason.TooShort)
    findOverlap(workout, candidates)?.let { return ImportDecision.Merge(it) }
    return ImportDecision.Create
}

/** Combines title and notes into Session.notes. */
private fun workoutNotes(w: HcWorkout): String =
    listOfNotNull(w.title?.trim()?.takeIf { it.isNotEmpty() }, w.notes?.trim()?.takeIf { it.isNotEmpty() })
        .distinct().joinToString("\n")

/** A new Stryde session for [w]. SessionRepository.save derives epochDay. */
fun sessionFromWorkout(w: HcWorkout, typeId: String, now: Long = System.currentTimeMillis()): Session = Session(
    typeId = typeId,
    startAt = w.startMs,
    epochDay = 0,
    durationSec = w.durationSec,
    distanceM = w.distanceM?.takeIf { it > 0 },
    notes = workoutNotes(w),
    calories = w.calories?.takeIf { it > 0 }?.let { Math.round(it).toInt() },
    elevationGainM = w.elevationGainM?.takeIf { it > 0 },
    source = HEALTH_SOURCE,
    createdAt = now,
    updatedAt = now,
)

/** Refreshes an imported session from its changed workout, keeping what the user added (notes, mood, tags…). */
fun updateFromWorkout(existing: Session, w: HcWorkout, typeId: String): Session = existing.copy(
    typeId = typeId,
    startAt = w.startMs,
    durationSec = w.durationSec,
    distanceM = w.distanceM?.takeIf { it > 0 } ?: existing.distanceM,
    calories = w.calories?.takeIf { it > 0 }?.let { Math.round(it).toInt() } ?: existing.calories,
    elevationGainM = w.elevationGainM?.takeIf { it > 0 } ?: existing.elevationGainM,
    notes = existing.notes.ifBlank { workoutNotes(w) },
)

/** Fills only what a hand-logged session is missing; returns null when there is nothing to add. */
fun mergeInto(existing: Session, w: HcWorkout): Session? {
    val merged = existing.copy(
        distanceM = existing.distanceM ?: w.distanceM?.takeIf { it > 0 },
        calories = existing.calories ?: w.calories?.takeIf { it > 0 }?.let { Math.round(it).toInt() },
        elevationGainM = existing.elevationGainM ?: w.elevationGainM?.takeIf { it > 0 },
    )
    return merged.takeIf { it != existing }
}

/**
 * Whether deleting the workout in Health Connect should delete its Stryde session too: only for
 * plain imports the user hasn't touched since, so their notes and photos are never lost.
 */
fun shouldDeleteOnRemoteDeletion(link: LinkState, sessionUpdatedAt: Long): Boolean =
    link.kind == LinkKind.IMPORT && link.sessionId != null && sessionUpdatedAt <= link.linkedAt

/** Our client record id for a session, so writing it again updates the same Health Connect record. */
fun exportClientId(sessionId: Long) = "stryde-session-$sessionId"
fun exportDistanceId(clientId: String) = "$clientId-distance"
fun exportCaloriesId(clientId: String) = "$clientId-calories"

/** Sessions worth writing to Health Connect: real activity with a length. Imports never go back. */
fun shouldExport(session: Session, type: ActivityType?): Boolean =
    session.source != HEALTH_SOURCE && session.durationSec > 0 && (type?.countsAsActive ?: true)

// ---- steps and status ----------------------------------------------------------------------------

/** Health Connect's step total wins when it is available (it merges watch and phone); else the sensor. */
fun preferredSteps(healthConnect: Long?, sensor: Int?): Int? =
    healthConnect?.coerceIn(0, Int.MAX_VALUE.toLong())?.toInt() ?: sensor

/** Points between locations on an imported route: metres and seconds from the previous point. */
data class RoutePoint(val lat: Double, val lon: Double, val timeMs: Long)

fun routeLegs(points: List<RoutePoint>): List<GeoLeg> = points.mapIndexed { i, p ->
    if (i == 0) GeoLeg()
    else {
        val prev = points[i - 1]
        GeoLeg(haversine(prev.lat, prev.lon, p.lat, p.lon), ((p.timeMs - prev.timeMs).coerceAtLeast(0)) / 1000.0)
    }
}

/** "Just now", "12 min ago", "3 h ago", "2 days ago", or "Never". */
fun syncedAgo(lastMs: Long, nowMs: Long): String {
    if (lastMs <= 0) return "Never"
    val minutes = (nowMs - lastMs).coerceAtLeast(0) / 60_000
    return when {
        minutes < 1 -> "Just now"
        minutes < 60 -> "$minutes min ago"
        minutes < 48 * 60 -> "${minutes / 60} h ago"
        else -> "${minutes / (24 * 60)} days ago"
    }
}
