package com.dailyactive.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlin.math.cos
import kotlin.math.roundToInt

/**
 * Trails from OpenStreetMap through the Overpass API. OSM data is open (ODbL) and may be used with
 * attribution, unlike AllTrails, Strava or Wikiloc, whose terms forbid scraping: trails from those
 * come in by GPX export and import instead.
 */
enum class TrailCategory(val typeId: String) {
    Hiking("hiking"),
    Running("jogging"),
    Cycling("cycling"),
    Rides("motorcycle"),
}

/** The category a search starts on for an activity type the user picked. */
fun trailCategoryFor(typeId: String?): TrailCategory = when (typeId) {
    "jogging", "walking" -> TrailCategory.Running
    "cycling" -> TrailCategory.Cycling
    "motorcycle" -> TrailCategory.Rides
    else -> TrailCategory.Hiking
}

data class SearchArea(val center: RouteCoordinate, val radiusKm: Int) {
    /** south, west, north, east: Overpass's bounding-box order. */
    fun bbox(): DoubleArray {
        val dLat = radiusKm / 111.32
        val dLon = radiusKm / (111.32 * cos(Math.toRadians(center.lat)).coerceAtLeast(0.01))
        return doubleArrayOf(
            (center.lat - dLat).coerceAtLeast(-90.0),
            (center.lon - dLon).coerceAtLeast(-180.0),
            (center.lat + dLat).coerceAtMost(90.0),
            (center.lon + dLon).coerceAtMost(180.0),
        )
    }
}

data class DiscoveredTrail(
    /** "r123" or "w456": stable across searches, so a saved trail can be recognised. */
    val osmId: String,
    val name: String,
    val category: TrailCategory,
    val distanceM: Double,
    /** Sections of the line; a new section starts where the mapped pieces don't touch. */
    val vertices: List<RouteVertex>,
    val difficulty: TrailDifficulty?,
    /** Metres from the search centre to the nearest point of the trail. */
    val awayM: Double,
    val ascentM: Double?,
    val description: String?,
    val network: String?,
) {
    val osmUrl: String get() = "https://www.openstreetmap.org/" + (if (osmId.startsWith("r")) "relation/" else "way/") + osmId.drop(1)
}

/** Results are capped so a dense city doesn't download megabytes or freeze the list. */
const val MAX_TRAIL_RESULTS = 60

/** Overpass QL for [category] inside [area]. Ways that belong to a returned route are dropped when parsing. */
fun overpassQuery(category: TrailCategory, area: SearchArea): String {
    val b = area.bbox().joinToString(",") { "%.5f".format(java.util.Locale.ROOT, it) }
    val parts = when (category) {
        TrailCategory.Hiking -> listOf(
            """relation["route"~"^(hiking|foot|walking)$"]($b);""",
            """way["highway"~"^(path|footway|track|bridleway)$"]["sac_scale"]["name"]($b);""",
            """way["highway"~"^(path|track)$"]["trail_visibility"]["name"]($b);""",
        )
        TrailCategory.Running -> listOf(
            """relation["route"~"^(running|fitness_trail|foot)$"]($b);""",
            """way["leisure"="track"]["sport"~"running|athletics|jogging"]($b);""",
            """way["highway"~"^(footway|path)$"]["name"]["foot"="designated"]($b);""",
        )
        TrailCategory.Cycling -> listOf(
            """relation["route"~"^(bicycle|mtb)$"]($b);""",
            """way["highway"="cycleway"]["name"]($b);""",
            """way["highway"~"^(path|track)$"]["mtb:scale"]["name"]($b);""",
        )
        TrailCategory.Rides -> listOf(
            """relation["route"="motorcycle"]($b);""",
            """way["highway"~"^(primary|secondary|tertiary|unclassified)$"]["scenic"="yes"]($b);""",
            """relation["route"="road"]["scenic"="yes"]($b);""",
        )
    }
    return "[out:json][timeout:25][maxsize:33554432];\n(\n" + parts.joinToString("\n") { "  $it" } +
        "\n);\nout body geom qt $MAX_TRAIL_RESULTS;"
}

private val lenient = Json { ignoreUnknownKeys = true; isLenient = true }

/**
 * Reads an Overpass JSON answer into trails, nearest first. Unnamed bits, crumbs shorter than
 * [minMeters] and ways that are only pieces of a returned route are left out.
 */
fun parseOverpassTrails(json: String, category: TrailCategory, area: SearchArea, minMeters: Double = 200.0): List<DiscoveredTrail> {
    val root = runCatching { lenient.parseToJsonElement(json).jsonObject }.getOrNull() ?: return emptyList()
    val elements = (root["elements"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
    val memberWays = elements.filter { it.str("type") == "relation" }
        .flatMap { relation -> relation.members().mapNotNull { m -> m["ref"]?.jsonPrimitive?.longOrNull?.takeIf { m.str("type") == "way" } } }
        .toSet()
    val out = mutableListOf<DiscoveredTrail>()
    for (element in elements) {
        val type = element.str("type")
        val id = element["id"]?.jsonPrimitive?.longOrNull ?: continue
        val tags = (element["tags"] as? JsonObject)?.mapValues { it.value.jsonPrimitive.contentOrNull.orEmpty() }.orEmpty()
        val pieces: List<List<RouteCoordinate>> = when (type) {
            "relation" -> element.members()
                .filter { it.str("type") == "way" && it.str("role") !in setOf("platform", "stop", "guidepost") }
                .map { it.geometry() }
            "way" -> if (id in memberWays) continue else listOf(element.geometry())
            else -> continue
        }.filter { it.size >= 2 }
        if (pieces.isEmpty()) continue
        val name = trailName(tags, category) ?: continue
        val sections = joinSections(pieces)
        val distance = sections.sumOf { section -> section.zipWithNext { a, b -> haversine(a.lat, a.lon, b.lat, b.lon) }.sum() }
        if (distance < minMeters) continue
        val simplified = sections.map { simplifyRoute(it, if (distance > 50_000) 15.0 else 4.0) }
        val vertices = simplified.flatMap { section -> section.mapIndexed { i, p -> RouteVertex(p, i > 0) } }
        val away = vertices.minOf { haversine(area.center.lat, area.center.lon, it.coordinate.lat, it.coordinate.lon) }
        out += DiscoveredTrail(
            osmId = (if (type == "relation") "r" else "w") + id,
            name = name,
            category = category,
            distanceM = tags["distance"]?.let(::parseKilometres)?.takeIf { it > distance * 0.5 } ?: distance,
            vertices = vertices,
            difficulty = osmDifficulty(tags),
            awayM = away,
            ascentM = tags["ascent"]?.let(::parseMetres),
            description = tags["description"]?.takeIf { it.isNotBlank() }?.take(280),
            network = tags["network"]?.takeIf { it.isNotBlank() },
        )
    }
    return out.distinctBy { it.osmId }.sortedWith(compareBy({ it.awayM }, { -it.distanceM })).take(MAX_TRAIL_RESULTS)
}

private fun trailName(tags: Map<String, String>, category: TrailCategory): String? {
    tags["name"]?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    tags["name:en"]?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    val ref = tags["ref"]?.trim()?.takeIf { it.isNotEmpty() }
    if (ref != null) return ref
    // A running track is useful even when nobody named it.
    if (category == TrailCategory.Running && tags["leisure"] == "track") return ""
    return null
}

/** OSM's sac_scale (hiking) and mtb:scale (cycling) on Stryde's four-step scale. */
fun osmDifficulty(tags: Map<String, String>): TrailDifficulty? {
    when (tags["sac_scale"]?.trim()) {
        "hiking" -> return TrailDifficulty.Easy
        "mountain_hiking" -> return TrailDifficulty.Moderate
        "demanding_mountain_hiking" -> return TrailDifficulty.Hard
        "alpine_hiking", "demanding_alpine_hiking", "difficult_alpine_hiking" -> return TrailDifficulty.Strenuous
    }
    val mtb = tags["mtb:scale"]?.trim()?.takeWhile { it.isDigit() }?.toIntOrNull()
    if (mtb != null) return when {
        mtb <= 1 -> TrailDifficulty.Easy
        mtb == 2 -> TrailDifficulty.Moderate
        mtb == 3 -> TrailDifficulty.Hard
        else -> TrailDifficulty.Strenuous
    }
    return when (tags["difficulty"]?.trim()?.lowercase()) {
        "easy", "novice" -> TrailDifficulty.Easy
        "intermediate", "moderate" -> TrailDifficulty.Moderate
        "hard", "advanced", "difficult" -> TrailDifficulty.Hard
        "expert", "extreme", "freeride" -> TrailDifficulty.Strenuous
        else -> null
    }
}

/** "12.5", "12.5 km", "12,5km" → metres. OSM's distance tag is in kilometres unless it says otherwise. */
fun parseKilometres(value: String): Double? {
    val text = value.trim().lowercase().replace(',', '.')
    val number = Regex("""^\d+(\.\d+)?""").find(text)?.value?.toDoubleOrNull() ?: return null
    return when {
        text.endsWith("mi") -> number * 1609.344
        text.endsWith("m") && !text.endsWith("km") -> number
        else -> number * 1000
    }
}

private fun parseMetres(value: String): Double? =
    Regex("""^\d+(\.\d+)?""").find(value.trim().replace(',', '.'))?.value?.toDoubleOrNull()

/**
 * Joins route pieces end to end. OSM doesn't keep a route's ways in walking order or direction, so a
 * piece may attach at either end of the current section and may need flipping. Pieces that touch
 * neither end start a new section, which the map draws as a gap.
 */
fun joinSections(pieces: List<List<RouteCoordinate>>, touchM: Double = 25.0): List<List<RouteCoordinate>> {
    fun near(a: RouteCoordinate, b: RouteCoordinate) = haversine(a.lat, a.lon, b.lat, b.lon) <= touchM
    val out = mutableListOf<MutableList<RouteCoordinate>>()
    for (piece in pieces) {
        val current = out.lastOrNull()
        when {
            current == null -> out += piece.toMutableList()
            near(current.last(), piece.first()) -> current += piece.drop(1)
            near(current.last(), piece.last()) -> current += piece.reversed().drop(1)
            near(current.first(), piece.last()) -> current.addAll(0, piece.dropLast(1))
            near(current.first(), piece.first()) -> current.addAll(0, piece.reversed().dropLast(1))
            else -> out += piece.toMutableList()
        }
    }
    return out
}

private fun JsonObject.str(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull
private fun JsonObject.members(): List<JsonObject> = (this["members"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
private fun JsonObject.geometry(): List<RouteCoordinate> = (this["geometry"] as? JsonArray).orEmpty().mapNotNull { point ->
    val p = point as? JsonObject ?: return@mapNotNull null
    val lat = p["lat"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
    val lon = p["lon"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
    if (lat !in -90.0..90.0 || lon !in -180.0..180.0) null else RouteCoordinate(lat, lon)
}

data class PlaceResult(val name: String, val center: RouteCoordinate)

/** Reads a Nominatim jsonv2 search answer. */
fun parseNominatim(json: String): List<PlaceResult> {
    val array = runCatching { lenient.parseToJsonElement(json).jsonArray }.getOrNull() ?: return emptyList()
    return array.mapNotNull { item ->
        val o = item as? JsonObject ?: return@mapNotNull null
        val lat = o.str("lat")?.toDoubleOrNull() ?: return@mapNotNull null
        val lon = o.str("lon")?.toDoubleOrNull() ?: return@mapNotNull null
        val name = o.str("display_name")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        PlaceResult(name, RouteCoordinate(lat, lon))
    }
}

/** A stable cache key for one search: the centre is rounded to about 1 km so nearby searches share it. */
fun trailSearchKey(category: TrailCategory, area: SearchArea): String {
    val lat = (area.center.lat * 100).roundToInt()
    val lon = (area.center.lon * 100).roundToInt()
    return "${category.name.lowercase()}_${lat}_${lon}_${area.radiusKm}"
}
