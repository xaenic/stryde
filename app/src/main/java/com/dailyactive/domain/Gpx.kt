package com.dailyactive.domain

import java.io.InputStream
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler

/** One GPX point. [timeMs] is epoch millis, null when the file has no time for it (routes rarely do). */
data class GpxPoint(val lat: Double, val lon: Double, val ele: Double? = null, val timeMs: Long? = null)

/** A <wpt>: a named spot, which Stryde imports as a map pin. Text fields are as the file wrote them. */
data class GpxWaypoint(
    val lat: Double,
    val lon: Double,
    val ele: Double? = null,
    val timeMs: Long? = null,
    val name: String? = null,
    val desc: String? = null,
    val cmt: String? = null,
    val sym: String? = null,
    val type: String? = null,
)

/** Waypoints past this are dropped: a file with thousands is a POI dump, not one outing. */
const val GPX_MAX_WAYPOINTS = 2_000

/** A parsed file: each segment is one unbroken line (a trkseg, or a whole rte). */
data class GpxFile(val name: String?, val segments: List<List<GpxPoint>>, val waypoints: List<GpxWaypoint> = emptyList()) {
    val points get() = segments.sumOf { it.size }
}

sealed class GpxError(message: String) : Exception(message) {
    /** Not XML, cut off, or not a GPX document at all. */
    class Malformed(detail: String?) : GpxError(detail ?: "malformed")
    /** Valid GPX, but without a single track or route point. */
    object Empty : GpxError("no points")
    /** More points than an import can hold. */
    class TooLarge(val limit: Int) : GpxError("more than $limit points")
}

/** Imports stop here: a full day of 1 s logging is ~86k points, so this only rejects absurd files. */
const val GPX_MAX_POINTS = 300_000

/**
 * Stream-parses GPX 1.0 or 1.1 (tracks, routes and waypoints) without loading the
 * whole document. Points with impossible coordinates are skipped rather than failing the file.
 * [cancelled] is polled while reading so a closed screen can abandon a big import.
 */
fun parseGpx(input: InputStream, maxPoints: Int = GPX_MAX_POINTS, cancelled: () -> Boolean = { false }): GpxFile {
    val handler = GpxHandler(maxPoints, cancelled)
    val factory = SAXParserFactory.newInstance().apply { isNamespaceAware = false; isValidating = false }
    // No DTDs or external entities: a GPX never needs them, and they'd let a file read other files.
    listOf(
        "http://apache.org/xml/features/disallow-doctype-decl" to true,
        "http://xml.org/sax/features/external-general-entities" to false,
        "http://xml.org/sax/features/external-parameter-entities" to false,
        "http://apache.org/xml/features/nonvalidating/load-external-dtd" to false,
    ).forEach { (feature, value) -> runCatching { factory.setFeature(feature, value) } }
    try {
        factory.newSAXParser().parse(InputSource(input), handler)
    } catch (stop: StopParsing) {
        throw stop.cause
    } catch (e: SAXException) {
        throw GpxError.Malformed(e.message)
    } catch (e: java.io.IOException) {
        throw GpxError.Malformed(e.message)
    } catch (e: IllegalArgumentException) {
        throw GpxError.Malformed(e.message)
    }
    if (!handler.sawGpx) throw GpxError.Malformed("not a GPX file")
    val file = GpxFile(handler.trackName ?: handler.fileName, handler.segments.filter { it.isNotEmpty() }, handler.waypoints)
    if (file.segments.isEmpty()) throw GpxError.Empty
    return file
}

/** Thrown through the SAX parser to stop it; carries the real reason. */
private class StopParsing(override val cause: Exception) : SAXException(cause)

private class GpxHandler(private val maxPoints: Int, private val cancelled: () -> Boolean) : DefaultHandler() {
    var sawGpx = false
    var fileName: String? = null
    var trackName: String? = null
    val segments = mutableListOf<List<GpxPoint>>()
    val waypoints = mutableListOf<GpxWaypoint>()

    private val path = ArrayList<String>()
    private val text = StringBuilder()
    private var current: MutableList<GpxPoint>? = null
    private var lat = Double.NaN
    private var lon = Double.NaN
    private var ele: Double? = null
    private var time: Long? = null
    private var inPoint = false
    private var count = 0
    private var inWaypoint = false
    private val waypointText = mutableMapOf<String, String>()

    override fun startElement(uri: String?, localName: String?, qName: String, attributes: Attributes) {
        if ((count and 1023) == 0 && cancelled()) throw StopParsing(java.util.concurrent.CancellationException("cancelled"))
        val name = local(qName)
        if (path.isEmpty()) {
            if (name != "gpx") throw StopParsing(GpxError.Malformed("root is <$name>, not <gpx>"))
            sawGpx = true
        }
        path += name
        text.setLength(0)
        when (name) {
            "trkseg", "rte" -> current = mutableListOf()
            "trkpt", "rtept", "wpt" -> {
                inPoint = true
                if (name == "wpt") {
                    inWaypoint = true
                    waypointText.clear()
                }
                lat = attributes.number("lat")
                lon = attributes.number("lon")
                ele = null
                time = null
            }
        }
    }

    override fun characters(ch: CharArray, start: Int, length: Int) {
        // Only short leaf values matter; a huge <desc> mustn't grow this without bound.
        if (text.length < 256) text.append(ch, start, minOf(length, 256 - text.length))
    }

    override fun endElement(uri: String?, localName: String?, qName: String) {
        val name = local(qName)
        val parent = path.getOrNull(path.size - 2)
        val value = text.toString().trim()
        when {
            name == "ele" && inPoint -> ele = value.toDoubleOrNull()?.takeIf { it.isFinite() }
            name == "time" && inPoint -> time = parseGpxTime(value)
            inWaypoint && parent == "wpt" && name in WAYPOINT_TEXT -> if (value.isNotEmpty()) waypointText[name] = value
            name == "wpt" -> {
                inPoint = false
                inWaypoint = false
                if (lat in -90.0..90.0 && lon in -180.0..180.0 && waypoints.size < GPX_MAX_WAYPOINTS) {
                    waypoints += GpxWaypoint(
                        lat, lon, ele, time, waypointText["name"], waypointText["desc"], waypointText["cmt"],
                        waypointText["sym"], waypointText["type"],
                    )
                }
            }
            name == "trkpt" || name == "rtept" -> {
                inPoint = false
                if (lat in -90.0..90.0 && lon in -180.0..180.0) {
                    if (++count > maxPoints) throw StopParsing(GpxError.TooLarge(maxPoints))
                    // A trkpt outside a trkseg is invalid GPX, but some exporters write it: keep it.
                    val target = current ?: mutableListOf<GpxPoint>().also { current = it }
                    target += GpxPoint(lat, lon, ele, time)
                }
            }
            name == "trkseg" || name == "rte" -> {
                current?.let { if (it.isNotEmpty()) segments += it }
                current = null
            }
            name == "trk" -> current?.let { if (it.isNotEmpty()) segments += it; current = null }
            name == "name" && value.isNotEmpty() -> when (parent) {
                "trk", "rte" -> if (trackName == null) trackName = value.take(120)
                "gpx", "metadata" -> if (fileName == null) fileName = value.take(120)
            }
        }
        path.removeAt(path.lastIndex)
        text.setLength(0)
    }

    override fun endDocument() {
        current?.let { if (it.isNotEmpty()) segments += it }
        current = null
    }

    private fun local(qName: String) = qName.substringAfter(':').lowercase(Locale.ROOT)
    private companion object {
        val WAYPOINT_TEXT = setOf("name", "desc", "cmt", "sym", "type")
    }
    private fun Attributes.number(name: String) = getValue(name)?.trim()?.toDoubleOrNull() ?: Double.NaN
}

/** ISO 8601 as GPX writes it; a time without an offset is taken as UTC, as GPX 1.1 requires. */
fun parseGpxTime(value: String): Long? {
    if (value.isEmpty()) return null
    return try {
        OffsetDateTime.parse(value).toInstant().toEpochMilli()
    } catch (_: DateTimeParseException) {
        try {
            LocalDateTime.parse(value).toInstant(ZoneOffset.UTC).toEpochMilli()
        } catch (_: DateTimeParseException) {
            null
        }
    }
}

/** Distance, climb and timing of a parsed file. */
data class GpxSummary(
    val meters: Double,
    val elevationGainM: Double?,
    val startMs: Long?,
    val durationSec: Int?,
)

fun GpxFile.summary(): GpxSummary {
    var meters = 0.0
    val elevation = Elevation()
    var first: Long? = null
    var last: Long? = null
    for (segment in segments) {
        elevation.breakSegment()
        segment.forEachIndexed { i, p ->
            if (i > 0) meters += haversine(segment[i - 1].lat, segment[i - 1].lon, p.lat, p.lon)
            elevation.add(p.ele)
            p.timeMs?.let { t ->
                if (first == null || t < first!!) first = t
                if (last == null || t > last!!) last = t
            }
        }
    }
    val duration = if (first != null && last != null && last!! > first!!) ((last!! - first!!) / 1000).coerceAtMost(Int.MAX_VALUE.toLong()).toInt() else null
    return GpxSummary(meters, elevation.gain, first, duration)
}

/** A point ready to store as a track point: the leg from the previous point of its segment. */
data class GpxLeg(val point: GpxPoint, val meters: Double, val seconds: Double)

/**
 * Turns segments into stored legs. The first point of every segment gets a zero leg, which is how
 * the app marks a break (see [RouteVertex.connects]); repeated points are dropped so they can't
 * read as one. Over [maxPoints], points are thinned evenly so the map stays fast.
 */
fun GpxFile.legs(maxPoints: Int = 50_000): List<GpxLeg> {
    val stride = if (points > maxPoints) (points + maxPoints - 1) / maxPoints else 1
    val out = ArrayList<GpxLeg>(minOf(points, maxPoints) + segments.size)
    for (segment in segments) {
        var previous: GpxPoint? = null
        segment.forEachIndexed { i, p ->
            if (stride > 1 && i % stride != 0 && i != segment.lastIndex) return@forEachIndexed
            val before = previous
            if (before == null) {
                out += GpxLeg(p, 0.0, 0.0)
                previous = p
                return@forEachIndexed
            }
            val meters = haversine(before.lat, before.lon, p.lat, p.lon)
            if (meters < 0.05) return@forEachIndexed
            val seconds = if (p.timeMs != null && before.timeMs != null) ((p.timeMs - before.timeMs) / 1000.0).coerceAtLeast(0.0) else 0.0
            out += GpxLeg(p, meters, seconds)
            previous = p
        }
    }
    return out
}

/** Route vertices for a saved trail, simplified so a long file stays a small database row. */
fun GpxFile.trailRoute(toleranceM: Double = 3.0, maxVertices: Int = 5_000): List<RouteVertex> {
    var tolerance = toleranceM
    while (true) {
        val route = segments.flatMap { segment ->
            simplifyRoute(segment.map { RouteCoordinate(it.lat, it.lon) }, tolerance)
                .mapIndexed { i, c -> RouteVertex(c, i > 0) }
        }
        if (route.size <= maxVertices || tolerance > 1_000) return route
        tolerance *= 2
    }
}

/** A track point as [writeGpx] needs it; [connects] false starts a new trkseg. */
data class GpxOutPoint(val lat: Double, val lon: Double, val ele: Double?, val timeMs: Long?, val connects: Boolean)

private val gpxTime = DateTimeFormatter.ISO_INSTANT

/**
 * Writes a GPX 1.1 track, with [waypoints] (map pins) as <wpt>. Streams to [out], so a long
 * recording never sits in memory twice.
 */
fun writeGpx(
    out: Appendable,
    name: String,
    type: String?,
    startMs: Long?,
    points: Iterable<GpxOutPoint>,
    waypoints: List<GpxWaypoint> = emptyList(),
) {
    out.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
    out.append("<gpx version=\"1.1\" creator=\"Stryde\" xmlns=\"http://www.topografix.com/GPX/1/1\" ")
    out.append("xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" ")
    out.append("xsi:schemaLocation=\"http://www.topografix.com/GPX/1/1 http://www.topografix.com/GPX/1/1/gpx.xsd\">\n")
    out.append("  <metadata>\n    <name>").append(xmlEscape(name)).append("</name>\n")
    startMs?.let { out.append("    <time>").append(gpxTime.format(Instant.ofEpochMilli(it))).append("</time>\n") }
    out.append("  </metadata>\n")
    // GPX 1.1 puts every wpt before the first rte or trk.
    for (w in waypoints) {
        out.append("  <wpt lat=\"").append(coordinate(w.lat)).append("\" lon=\"").append(coordinate(w.lon)).append("\">\n")
        w.ele?.takeIf { it.isFinite() }?.let { out.append("    <ele>").append(String.format(Locale.ROOT, "%.1f", it)).append("</ele>\n") }
        w.timeMs?.takeIf { it > 0 }?.let { out.append("    <time>").append(gpxTime.format(Instant.ofEpochMilli(it))).append("</time>\n") }
        listOf("name" to w.name, "cmt" to w.cmt, "desc" to w.desc, "sym" to w.sym, "type" to w.type).forEach { (tag, value) ->
            if (!value.isNullOrBlank()) out.append("    <").append(tag).append(">").append(xmlEscape(value)).append("</").append(tag).append(">\n")
        }
        out.append("  </wpt>\n")
    }
    out.append("  <trk>\n    <name>").append(xmlEscape(name)).append("</name>\n")
    type?.let { out.append("    <type>").append(xmlEscape(it)).append("</type>\n") }
    var open = false
    for (p in points) {
        if (!open || !p.connects) {
            if (open) out.append("    </trkseg>\n")
            out.append("    <trkseg>\n")
            open = true
        }
        out.append("      <trkpt lat=\"").append(coordinate(p.lat)).append("\" lon=\"").append(coordinate(p.lon)).append("\">")
        p.ele?.takeIf { it.isFinite() }?.let { out.append("<ele>").append(String.format(Locale.ROOT, "%.1f", it)).append("</ele>") }
        p.timeMs?.takeIf { it > 0 }?.let { out.append("<time>").append(gpxTime.format(Instant.ofEpochMilli(it))).append("</time>") }
        out.append("</trkpt>\n")
    }
    if (open) out.append("    </trkseg>\n")
    out.append("  </trk>\n</gpx>\n")
}

private fun coordinate(value: Double) = String.format(Locale.ROOT, "%.7f", value)

private fun xmlEscape(value: String) = buildString(value.length) {
    for (c in value) when {
        c == '&' -> append("&amp;")
        c == '<' -> append("&lt;")
        c == '>' -> append("&gt;")
        c == '"' -> append("&quot;")
        // XML 1.0 can't carry most control characters at all.
        c < ' ' && c != '\n' && c != '\t' -> Unit
        else -> append(c)
    }
}

/** A safe file name for an export: letters, digits and dashes only. */
fun exportFileName(base: String, extension: String): String {
    val slug = base.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "-").trim('-').take(60)
    return "${slug.ifEmpty { "stryde" }}.$extension"
}
