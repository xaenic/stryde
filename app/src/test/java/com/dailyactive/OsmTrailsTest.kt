package com.dailyactive

import com.dailyactive.domain.RouteCoordinate
import com.dailyactive.domain.SearchArea
import com.dailyactive.domain.TrailCategory
import com.dailyactive.domain.TrailDifficulty
import com.dailyactive.domain.joinSections
import com.dailyactive.domain.osmDifficulty
import com.dailyactive.domain.overpassQuery
import com.dailyactive.domain.parseKilometres
import com.dailyactive.domain.parseNominatim
import com.dailyactive.domain.parseOverpassTrails
import com.dailyactive.domain.trailCategoryFor
import com.dailyactive.domain.trailSearchKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OsmTrailsTest {
    private val area = SearchArea(RouteCoordinate(16.60, 120.90), 15)

    @Test fun queryAsksForTheRightRoutesInsideTheBox() {
        val hiking = overpassQuery(TrailCategory.Hiking, area)
        assertTrue(hiking.startsWith("[out:json]"))
        assertTrue("route=hiking relations", "\"route\"~\"^(hiking|foot|walking)$\"" in hiking)
        assertTrue("capped", hiking.trimEnd().endsWith("out body geom qt 60;"))
        val bbox = area.bbox()
        assertTrue(bbox[0] < 16.60 && bbox[2] > 16.60 && bbox[1] < 120.90 && bbox[3] > 120.90)
        assertEquals(30.0 / 111.32, bbox[2] - bbox[0], 1e-6)
        assertTrue("\"route\"=\"motorcycle\"" in overpassQuery(TrailCategory.Rides, area))
        assertTrue("mtb" in overpassQuery(TrailCategory.Cycling, area))
        assertTrue("leisure\"=\"track\"" in overpassQuery(TrailCategory.Running, area))
        // Locale-independent numbers: a comma decimal would break the query.
        val before = java.util.Locale.getDefault()
        java.util.Locale.setDefault(java.util.Locale.GERMANY)
        try { assertFalse(Regex("""\d,\d{5}""").containsMatchIn(overpassQuery(TrailCategory.Hiking, area).substringAfter("(\n"))) }
        finally { java.util.Locale.setDefault(before) }
    }

    @Test fun categoriesFollowTheActivity() {
        assertEquals(TrailCategory.Hiking, trailCategoryFor("hiking"))
        assertEquals(TrailCategory.Running, trailCategoryFor("jogging"))
        assertEquals(TrailCategory.Cycling, trailCategoryFor("cycling"))
        assertEquals(TrailCategory.Rides, trailCategoryFor("motorcycle"))
        assertEquals(TrailCategory.Hiking, trailCategoryFor(null))
        assertEquals("jogging", TrailCategory.Running.typeId)
    }

    // A relation of two ways, the second stored backwards; a loose named path; a way that is part of
    // the relation (must not show twice); an unnamed path (skipped); a 60 m crumb (skipped).
    private val sample = """
        {"version":0.6,"elements":[
          {"type":"relation","id":100,"tags":{"name":"Mt. Ulap Trail","route":"hiking","sac_scale":"mountain_hiking","network":"lwn","distance":"8.5"},
           "members":[
             {"type":"way","ref":1,"role":"","geometry":[{"lat":16.600,"lon":120.900},{"lat":16.610,"lon":120.900}]},
             {"type":"way","ref":2,"role":"","geometry":[{"lat":16.620,"lon":120.900},{"lat":16.610,"lon":120.900}]},
             {"type":"node","ref":9,"role":"guidepost"}
           ]},
          {"type":"way","id":1,"tags":{"name":"Part of Ulap","highway":"path","sac_scale":"hiking"},"geometry":[{"lat":16.600,"lon":120.900},{"lat":16.610,"lon":120.900}]},
          {"type":"way","id":7,"tags":{"name":"Ridge Path","highway":"path","sac_scale":"demanding_mountain_hiking"},
           "geometry":[{"lat":16.700,"lon":121.000},{"lat":16.705,"lon":121.000}]},
          {"type":"way","id":8,"tags":{"highway":"path","sac_scale":"hiking"},"geometry":[{"lat":16.600,"lon":120.900},{"lat":16.700,"lon":120.900}]},
          {"type":"way","id":9,"tags":{"name":"Crumb","highway":"path","sac_scale":"hiking"},"geometry":[{"lat":16.6000,"lon":120.9000},{"lat":16.6005,"lon":120.9000}]}
        ]}
    """.trimIndent()

    @Test fun parsesRoutesAndSkipsDuplicatesAndCrumbs() {
        val trails = parseOverpassTrails(sample, TrailCategory.Hiking, area)
        assertEquals(listOf("r100", "w7"), trails.map { it.osmId })
        val ulap = trails.first()
        assertEquals("Mt. Ulap Trail", ulap.name)
        assertEquals(TrailDifficulty.Moderate, ulap.difficulty)
        assertEquals("tagged distance wins when it's plausible", 8_500.0, ulap.distanceM, 0.1)
        assertEquals("the reversed piece joins into one section", 1, ulap.vertices.count { !it.connects })
        assertEquals(0.0, ulap.awayM, 1.0)
        assertEquals("lwn", ulap.network)
        assertEquals("https://www.openstreetmap.org/relation/100", ulap.osmUrl)
        val ridge = trails[1]
        assertEquals(TrailDifficulty.Hard, ridge.difficulty)
        assertEquals(556.0, ridge.distanceM, 5.0)
        assertTrue("nearest first", ridge.awayM > ulap.awayM)
    }

    @Test fun brokenAnswersGiveNoTrails() {
        assertTrue(parseOverpassTrails("", TrailCategory.Hiking, area).isEmpty())
        assertTrue(parseOverpassTrails("<html>busy</html>", TrailCategory.Hiking, area).isEmpty())
        assertTrue(parseOverpassTrails("""{"elements":[{"type":"way","id":1}]}""", TrailCategory.Hiking, area).isEmpty())
        assertTrue(parseOverpassTrails("""{"elements":[{"type":"way","id":1,"tags":{"name":"X"},"geometry":[{"lat":99,"lon":0},{"lat":98,"lon":0}]}]}""", TrailCategory.Hiking, area).isEmpty())
    }

    @Test fun unnamedRunningTracksStillCount() {
        val json = """{"elements":[{"type":"way","id":5,"tags":{"leisure":"track","sport":"running"},
            "geometry":[{"lat":16.6,"lon":120.9},{"lat":16.6009,"lon":120.9},{"lat":16.6009,"lon":120.9012},{"lat":16.6,"lon":120.9012},{"lat":16.6,"lon":120.9}]}]}"""
        val trails = parseOverpassTrails(json, TrailCategory.Running, area)
        assertEquals(1, trails.size)
        assertEquals("", trails.first().name)
        assertTrue(parseOverpassTrails(json, TrailCategory.Hiking, area).isEmpty())
    }

    @Test fun piecesJoinWhicheverWayTheyPoint() {
        val a = RouteCoordinate(0.0, 0.0)
        val b = RouteCoordinate(0.0, 0.001)
        val c = RouteCoordinate(0.0, 0.002)
        val d = RouteCoordinate(0.0, 0.003)
        assertEquals(listOf(listOf(a, b, c, d)), joinSections(listOf(listOf(a, b), listOf(b, c), listOf(c, d))))
        assertEquals(listOf(listOf(a, b, c)), joinSections(listOf(listOf(a, b), listOf(c, b))))
        assertEquals(listOf(listOf(a, b, c)), joinSections(listOf(listOf(b, c), listOf(a, b))))
        assertEquals(listOf(listOf(a, b, c)), joinSections(listOf(listOf(b, c), listOf(b, a))))
        val far = RouteCoordinate(1.0, 1.0)
        assertEquals(2, joinSections(listOf(listOf(a, b), listOf(far, RouteCoordinate(1.0, 1.001)))).size)
    }

    @Test fun difficultyComesFromOsmScales() {
        assertEquals(TrailDifficulty.Easy, osmDifficulty(mapOf("sac_scale" to "hiking")))
        assertEquals(TrailDifficulty.Strenuous, osmDifficulty(mapOf("sac_scale" to "alpine_hiking")))
        assertEquals(TrailDifficulty.Easy, osmDifficulty(mapOf("mtb:scale" to "1")))
        assertEquals(TrailDifficulty.Hard, osmDifficulty(mapOf("mtb:scale" to "3+")))
        assertEquals(TrailDifficulty.Strenuous, osmDifficulty(mapOf("mtb:scale" to "5")))
        assertEquals(TrailDifficulty.Moderate, osmDifficulty(mapOf("difficulty" to "Intermediate")))
        assertNull(osmDifficulty(emptyMap()))
    }

    @Test fun distanceTagsReadInKilometresUnlessMarked() {
        assertEquals(12_500.0, parseKilometres("12.5")!!, 0.01)
        assertEquals(12_500.0, parseKilometres("12,5 km")!!, 0.01)
        assertEquals(800.0, parseKilometres("800 m")!!, 0.01)
        assertEquals(1609.344, parseKilometres("1 mi")!!, 0.01)
        assertNull(parseKilometres("about ten"))
    }

    @Test fun placesComeFromNominatim() {
        val places = parseNominatim("""[{"lat":"16.5964","lon":"120.8972","display_name":"Mount Ulap, Itogon, Benguet, Philippines"},{"lat":"x","lon":"1","display_name":"bad"}]""")
        assertEquals(1, places.size)
        assertEquals(16.5964, places.first().center.lat, 1e-6)
        assertTrue(parseNominatim("{}").isEmpty())
    }

    @Test fun nearbySearchesShareACacheEntry() {
        val near = SearchArea(RouteCoordinate(16.6012, 120.9031), 15)
        assertEquals(trailSearchKey(TrailCategory.Hiking, area), trailSearchKey(TrailCategory.Hiking, near))
        assertFalse(trailSearchKey(TrailCategory.Hiking, area) == trailSearchKey(TrailCategory.Running, area))
        assertFalse(trailSearchKey(TrailCategory.Hiking, area) == trailSearchKey(TrailCategory.Hiking, SearchArea(area.center, 40)))
    }

    @Test fun overpassTimeoutsCountAsBusy() {
        val gaveUp = """{"version":0.6,"elements": [

], "remark": "runtime error: Query timed out in \"query\" at line 3 after 26 seconds."}"""
        assertTrue(com.dailyactive.data.TrailDiscovery.overpassGaveUp(gaveUp))
        assertFalse(com.dailyactive.data.TrailDiscovery.overpassGaveUp(sample))
    }

    @Test fun sameNamedPiecesBecomeOneTrailButFarNamesakesStayApart() {
        val json = """{"elements":[
          {"type":"way","id":11,"tags":{"name":"Lusod Trail","highway":"path","sac_scale":"hiking"},"geometry":[{"lat":16.600,"lon":120.900},{"lat":16.605,"lon":120.900}]},
          {"type":"way","id":12,"tags":{"name":"Lusod Trail","highway":"path","sac_scale":"demanding_mountain_hiking"},"geometry":[{"lat":16.610,"lon":120.900},{"lat":16.605,"lon":120.900}]},
          {"type":"way","id":13,"tags":{"name":"Lusod Trail","highway":"path","sac_scale":"hiking"},"geometry":[{"lat":16.610,"lon":120.900},{"lat":16.615,"lon":120.900}]},
          {"type":"way","id":14,"tags":{"name":"lusod trail","highway":"path","sac_scale":"hiking"},"geometry":[{"lat":16.700,"lon":120.900},{"lat":16.705,"lon":120.900}]}
        ]}"""
        val trails = parseOverpassTrails(json, TrailCategory.Hiking, area)
        assertEquals(2, trails.size)
        val merged = trails.first { it.osmId == "w11" }
        assertEquals("three pieces join into one line", 1, merged.vertices.count { !it.connects })
        assertEquals(1_669.0, merged.distanceM, 10.0)
        assertEquals("the hardest piece sets the difficulty", TrailDifficulty.Hard, merged.difficulty)
        assertTrue(trails.any { it.osmId == "w14" })
    }
}
