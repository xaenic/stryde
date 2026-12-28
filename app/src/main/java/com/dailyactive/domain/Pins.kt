package com.dailyactive.domain

import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot

/**
 * What a map pin marks. [id] is stored in the database and written to GPX, so it never changes;
 * the order here is the order of the picker grid.
 */
enum class PinKind(val id: String) {
    VIEWPOINT("viewpoint"),
    WATER("water"),
    HAZARD("hazard"),
    REST("rest"),
    PHOTO("photo"),
    PARKING("parking"),
    OTHER("other");

    companion object {
        /** An id this version doesn't know (from a newer app or a hand-edited file) reads as Other. */
        fun of(id: String?): PinKind = entries.firstOrNull { it.id == id } ?: OTHER
    }
}

/** Notes are a line or two said in passing, not a diary entry. */
const val PIN_NOTE_MAX = 280

fun cleanPinNote(note: String): String = note.trim().take(PIN_NOTE_MAX).trim()

/** Pins from earlier hikes count as on a trail when they're this close to its line. */
const val TRAIL_PIN_RADIUS_M = 40.0

private const val EARTH_M = 6_371_000.0
private const val METERS_PER_DEGREE = EARTH_M * PI / 180

/** Meters from [p] to the segment [a]–[b], on a flat projection around [p] (fine at trail scale). */
fun distanceToSegmentM(p: RouteCoordinate, a: RouteCoordinate, b: RouteCoordinate): Double {
    val scale = cos(p.lat * PI / 180)
    fun x(c: RouteCoordinate) = wrapLongitude(c.lon - p.lon) * METERS_PER_DEGREE * scale
    fun y(c: RouteCoordinate) = (c.lat - p.lat) * METERS_PER_DEGREE
    val ax = x(a)
    val ay = y(a)
    val dx = x(b) - ax
    val dy = y(b) - ay
    val length = dx * dx + dy * dy
    val t = if (length == 0.0) 0.0 else (-(ax * dx + ay * dy) / length).coerceIn(0.0, 1.0)
    return hypot(ax + t * dx, ay + t * dy)
}

/** The route's bounding box grown by [paddingM], for a cheap SQL prefilter. Null for an empty route. */
fun paddedBox(route: List<RouteCoordinate>, paddingM: Double): SegmentBox? {
    val box = segmentBox(route) ?: return null
    val lat = paddingM / METERS_PER_DEGREE
    val widest = maxOf(kotlin.math.abs(box.minLat), kotlin.math.abs(box.maxLat)) + lat
    val lon = paddingM / (METERS_PER_DEGREE * cos(widest.coerceAtMost(89.0) * PI / 180))
    return SegmentBox(box.minLat - lat, box.maxLat + lat, box.minLon - lon, box.maxLon + lon)
}

/**
 * The items of [pins] that lie within [radiusM] of the route's line. Breaks in the route (a vertex
 * that doesn't connect) aren't bridged, and a lone vertex still counts as a point on the route.
 */
fun <T> pinsNearRoute(
    route: List<RouteVertex>,
    pins: List<T>,
    radiusM: Double = TRAIL_PIN_RADIUS_M,
    at: (T) -> RouteCoordinate,
): List<T> {
    if (route.isEmpty() || pins.isEmpty()) return emptyList()
    val box = paddedBox(route.map { it.coordinate }, radiusM) ?: return emptyList()
    return pins.filter { pin ->
        val p = at(pin)
        if (!box.contains(p)) return@filter false
        route.indices.any { i ->
            val here = route[i].coordinate
            if (i > 0 && route[i].connects) distanceToSegmentM(p, route[i - 1].coordinate, here) <= radiusM
            else distanceToSegmentM(p, here, here) <= radiusM
        }
    }
}

private fun SegmentBox.contains(c: RouteCoordinate) = c.lat in minLat..maxLat && c.lon in minLon..maxLon

/** A track point reduced to where and when, for placing photos. */
data class TimedCoordinate(val timeMs: Long, val coordinate: RouteCoordinate)

/** A photo taken this long before the start or after the finish still lands at that end. */
const val PHOTO_MATCH_SLACK_MS = 2 * 60_000L

/**
 * Where the track was at [timeMs], interpolated between the two fixes around it. Null when the
 * track has no times (most imported routes) or the moment is outside the recording.
 */
fun positionAt(track: List<TimedCoordinate>, timeMs: Long, slackMs: Long = PHOTO_MATCH_SLACK_MS): RouteCoordinate? {
    val timed = track.filter { it.timeMs > 0 }.sortedBy { it.timeMs }
    if (timed.isEmpty()) return null
    if (timeMs < timed.first().timeMs - slackMs || timeMs > timed.last().timeMs + slackMs) return null
    if (timeMs <= timed.first().timeMs) return timed.first().coordinate
    if (timeMs >= timed.last().timeMs) return timed.last().coordinate
    var low = 0
    var high = timed.lastIndex
    while (high - low > 1) {
        val mid = (low + high) / 2
        if (timed[mid].timeMs <= timeMs) low = mid else high = mid
    }
    val a = timed[low]
    val b = timed[high]
    val span = (b.timeMs - a.timeMs).toDouble()
    val t = if (span <= 0) 0.0 else (timeMs - a.timeMs) / span
    return RouteCoordinate(
        a.coordinate.lat + (b.coordinate.lat - a.coordinate.lat) * t,
        a.coordinate.lon + wrapLongitude(b.coordinate.lon - a.coordinate.lon) * t,
    )
}

/** What a photo's EXIF says about where and when it was taken; any part may be missing. */
data class PhotoExif(val lat: Double? = null, val lon: Double? = null, val takenAtMs: Long? = null)

/**
 * Where a photo goes on the session map: its own GPS tag when it has a real one, otherwise the
 * track's position at the moment it was taken. Null when neither is known.
 */
fun photoSpot(exif: PhotoExif, track: List<TimedCoordinate>): RouteCoordinate? {
    val lat = exif.lat
    val lon = exif.lon
    // Some cameras write 0,0 when they had no fix.
    if (lat != null && lon != null && lat in -90.0..90.0 && lon in -180.0..180.0 && (lat != 0.0 || lon != 0.0)) {
        return RouteCoordinate(lat, lon)
    }
    return exif.takenAtMs?.let { positionAt(track, it) }
}

private val exifFormat = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss", Locale.ROOT)

/**
 * EXIF DateTimeOriginal ("2027:03:14 07:30:05") as epoch millis. It's a local time: [offset]
 * (OffsetTimeOriginal, "+08:00") says which zone when the camera wrote one, else [zone] is assumed.
 */
fun parseExifTime(value: String?, offset: String?, zone: ZoneId): Long? {
    val text = value?.trim()?.takeIf { it.length >= 19 } ?: return null
    val local = try {
        LocalDateTime.parse(text.take(19), exifFormat)
    } catch (_: DateTimeParseException) {
        return null
    }
    val explicit = offset?.trim()?.takeIf { it.isNotEmpty() }?.let { runCatching { ZoneOffset.of(it) }.getOrNull() }
    return if (explicit != null) local.toInstant(explicit).toEpochMilli() else local.atZone(zone).toInstant().toEpochMilli()
}

/** A GPX symbol other apps understand (Garmin's names), written next to the Stryde kind. */
fun PinKind.gpxSym(): String = when (this) {
    PinKind.VIEWPOINT -> "Scenic Area"
    PinKind.WATER -> "Drinking Water"
    PinKind.HAZARD -> "Danger Area"
    PinKind.REST -> "Picnic Area"
    PinKind.PHOTO -> "Photo"
    PinKind.PARKING -> "Parking Area"
    PinKind.OTHER -> "Flag, Blue"
}

private val kindWords: List<Pair<PinKind, Set<String>>> = listOf(
    PinKind.HAZARD to setOf("danger", "hazard", "warning", "caution", "alert"),
    PinKind.WATER to setOf("water", "spring", "fountain", "drinking", "tap", "well"),
    PinKind.VIEWPOINT to setOf("scenic", "view", "viewpoint", "overlook", "vista", "lookout", "summit", "peak"),
    PinKind.REST to setOf("rest", "picnic", "shelter", "bench", "camp", "campground", "campsite", "hut"),
    PinKind.PHOTO to setOf("photo", "camera", "picture"),
    PinKind.PARKING to setOf("parking", "car", "trailhead"),
)

private fun wordsOf(text: String?): Set<String> =
    text.orEmpty().lowercase(Locale.ROOT).split(Regex("[^\\p{L}]+")).filterTo(mutableSetOf()) { it.isNotEmpty() }

/** The kind a waypoint from any app most likely means: Stryde's own type first, then its symbol or name. */
fun GpxWaypoint.pinKind(): PinKind {
    PinKind.entries.firstOrNull { it.id == type?.trim()?.lowercase(Locale.ROOT) }?.let { return it }
    for (text in listOf(sym, type, name)) {
        val words = wordsOf(text)
        kindWords.firstOrNull { (_, keys) -> words.any { it in keys } }?.let { return it.first }
    }
    return PinKind.OTHER
}

/**
 * The note a waypoint carries. Stryde writes the kind's label as the name and the note as desc, so
 * when the type is a Stryde kind the name is only a label; other apps put the useful text in name.
 */
fun GpxWaypoint.pinNote(): String {
    val ours = PinKind.entries.any { it.id == type?.trim()?.lowercase(Locale.ROOT) }
    val text = desc?.takeIf { it.isNotBlank() } ?: cmt?.takeIf { it.isNotBlank() } ?: name.takeUnless { ours }
    return cleanPinNote(text.orEmpty())
}
