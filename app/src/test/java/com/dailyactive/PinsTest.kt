package com.dailyactive

import com.dailyactive.domain.GpxWaypoint
import com.dailyactive.domain.PIN_NOTE_MAX
import com.dailyactive.domain.PhotoExif
import com.dailyactive.domain.PinKind
import com.dailyactive.domain.RouteCoordinate
import com.dailyactive.domain.RouteVertex
import com.dailyactive.domain.TimedCoordinate
import com.dailyactive.domain.cleanPinNote
import com.dailyactive.domain.distanceToSegmentM
import com.dailyactive.domain.gpxSym
import com.dailyactive.domain.paddedBox
import com.dailyactive.domain.parseExifTime
import com.dailyactive.domain.photoSpot
import com.dailyactive.domain.pinKind
import com.dailyactive.domain.pinNote
import com.dailyactive.domain.pinsNearRoute
import com.dailyactive.domain.positionAt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class PinsTest {
    /** Meters per degree of latitude, as the domain code uses. */
    private val degree = 6_371_000.0 * Math.PI / 180

    @Test fun kindIdsAreStableAndUnknownOnesReadAsOther() {
        assertEquals(
            listOf("viewpoint", "water", "hazard", "rest", "photo", "parking", "other"),
            PinKind.entries.map { it.id },
        )
        PinKind.entries.forEach { assertEquals(it, PinKind.of(it.id)) }
        assertEquals(PinKind.OTHER, PinKind.of("campfire"))
        assertEquals(PinKind.OTHER, PinKind.of(null))
    }

    @Test fun notesAreTrimmedAndCapped() {
        assertEquals("Cold spring", cleanPinNote("  Cold spring \n"))
        assertEquals("", cleanPinNote("   "))
        assertEquals(PIN_NOTE_MAX, cleanPinNote("x".repeat(1_000)).length)
    }

    @Test fun distanceToASegmentUsesTheNearestPointOnIt() {
        val a = RouteCoordinate(14.0, 121.0)
        val b = RouteCoordinate(14.01, 121.0)
        // Beside the middle of the segment: the perpendicular distance.
        val beside = RouteCoordinate(14.005, 121.0 + 30 / (degree * Math.cos(Math.toRadians(14.005))))
        assertEquals(30.0, distanceToSegmentM(beside, a, b), 0.5)
        // Past the end: the distance to that end.
        val past = RouteCoordinate(14.01 + 50 / degree, 121.0)
        assertEquals(50.0, distanceToSegmentM(past, a, b), 0.5)
        // A zero-length segment is just a point.
        assertEquals(50.0, distanceToSegmentM(past, b, b), 0.5)
    }

    @Test fun onlyPinsWithinFortyMetersOfTheTrailCount() {
        val route = (0..10).map { RouteVertex(RouteCoordinate(14.0 + it * 0.001, 121.0), it > 0) }
        val east = { m: Double -> 121.0 + m / (degree * Math.cos(Math.toRadians(14.005))) }
        val near = RouteCoordinate(14.0055, east(35.0))
        val far = RouteCoordinate(14.0055, east(60.0))
        val beyondTheEnd = RouteCoordinate(14.01 + 100 / degree, 121.0)
        val pins = listOf("near" to near, "far" to far, "end" to beyondTheEnd)
        assertEquals(listOf("near"), pinsNearRoute(route, pins) { it.second }.map { it.first })
        assertTrue(pinsNearRoute(emptyList(), pins) { it.second }.isEmpty())
    }

    @Test fun aBreakInTheTrailIsNotBridged() {
        // Two pieces with a 1.1 km gap between them; a pin in the gap is near neither.
        val route = listOf(
            RouteVertex(RouteCoordinate(14.0, 121.0), false),
            RouteVertex(RouteCoordinate(14.001, 121.0), true),
            RouteVertex(RouteCoordinate(14.011, 121.0), false),
            RouteVertex(RouteCoordinate(14.012, 121.0), true),
        )
        val gap = RouteCoordinate(14.006, 121.0)
        assertTrue(pinsNearRoute(route, listOf(gap)) { it }.isEmpty())
        assertEquals(1, pinsNearRoute(route, listOf(RouteCoordinate(14.0115, 121.0))) { it }.size)
    }

    @Test fun thePaddedBoxCoversTheRadius() {
        val box = paddedBox(listOf(RouteCoordinate(14.0, 121.0), RouteCoordinate(14.01, 121.01)), 40.0)!!
        assertEquals(14.0 - 40 / degree, box.minLat, 1e-9)
        assertEquals(14.01 + 40 / degree, box.maxLat, 1e-9)
        assertTrue(box.minLon < 121.0 - 40 / degree)
        assertNull(paddedBox(emptyList(), 40.0))
    }

    private val track = listOf(
        TimedCoordinate(1_000_000, RouteCoordinate(14.0, 121.0)),
        TimedCoordinate(1_060_000, RouteCoordinate(14.001, 121.0)),
        TimedCoordinate(1_120_000, RouteCoordinate(14.002, 121.002)),
    )

    @Test fun aMomentInTheRecordingIsInterpolatedAlongTheTrack() {
        val middle = positionAt(track, 1_090_000)!!
        assertEquals(14.0015, middle.lat, 1e-9)
        assertEquals(121.001, middle.lon, 1e-9)
        assertEquals(RouteCoordinate(14.001, 121.0), positionAt(track, 1_060_000))
        // A little before the start or after the finish lands at that end...
        assertEquals(RouteCoordinate(14.0, 121.0), positionAt(track, 1_000_000 - 60_000))
        assertEquals(RouteCoordinate(14.002, 121.002), positionAt(track, 1_120_000 + 60_000))
        // ...but a photo from another day doesn't.
        assertNull(positionAt(track, 1_000_000 - 3 * 60_000))
        assertNull(positionAt(track, 9_000_000))
        // Imported routes without times can't place anything.
        assertNull(positionAt(track.map { it.copy(timeMs = 0) }, 1_060_000))
        assertNull(positionAt(emptyList(), 1_060_000))
    }

    @Test fun aPhotoUsesItsOwnGpsFirstThenItsTime() {
        assertEquals(RouteCoordinate(10.0, 120.0), photoSpot(PhotoExif(10.0, 120.0, 1_060_000), track))
        // 0,0 is a camera without a fix, not a spot in the Atlantic.
        assertEquals(RouteCoordinate(14.001, 121.0), photoSpot(PhotoExif(0.0, 0.0, 1_060_000), track))
        assertEquals(RouteCoordinate(14.001, 121.0), photoSpot(PhotoExif(takenAtMs = 1_060_000), track))
        assertNull(photoSpot(PhotoExif(), track))
        assertNull(photoSpot(PhotoExif(takenAtMs = 99_000_000), track))
        assertNull(photoSpot(PhotoExif(95.0, 120.0), track))
    }

    @Test fun exifTimesUseTheirOffsetOrTheGivenZone() {
        val manila = ZoneId.of("Asia/Manila")
        val expected = ZonedDateTime.of(2027, 3, 14, 7, 30, 5, 0, manila).toInstant().toEpochMilli()
        assertEquals(expected, parseExifTime("2027:03:14 07:30:05", null, manila))
        assertEquals(expected, parseExifTime("2027:03:14 07:30:05", "+08:00", ZoneId.of("UTC")))
        // Sub-second or trailing junk after the 19 characters is ignored.
        assertEquals(expected, parseExifTime("2027:03:14 07:30:05\u0000", "", manila))
        assertNull(parseExifTime("0000:00:00 00:00:00", null, manila))
        assertNull(parseExifTime("   ", null, manila))
        assertNull(parseExifTime(null, null, manila))
        assertNotNull(parseExifTime("2027:03:14 07:30:05", "bogus", manila))
    }

    @Test fun waypointsFromOtherAppsMapToTheClosestKind() {
        fun kind(sym: String? = null, type: String? = null, name: String? = null) =
            GpxWaypoint(0.0, 0.0, sym = sym, type = type, name = name).pinKind()
        assertEquals(PinKind.WATER, kind(type = "water"))
        assertEquals(PinKind.WATER, kind(sym = "Drinking Water"))
        assertEquals(PinKind.HAZARD, kind(sym = "Danger Area"))
        assertEquals(PinKind.VIEWPOINT, kind(sym = "Scenic Area"))
        assertEquals(PinKind.VIEWPOINT, kind(name = "Summit of Mt. Ulap"))
        assertEquals(PinKind.REST, kind(sym = "Picnic Area"))
        assertEquals(PinKind.PARKING, kind(sym = "Parking Area"))
        assertEquals(PinKind.PHOTO, kind(name = "Photo stop"))
        assertEquals(PinKind.OTHER, kind(name = "Lunch"))
        // Whole words only: "scarp" isn't a car park.
        assertEquals(PinKind.OTHER, kind(name = "Scarp"))
        assertEquals(PinKind.OTHER, kind())
        // Every symbol Stryde writes reads back as its own kind.
        PinKind.entries.filter { it != PinKind.OTHER }.forEach { assertEquals(it, kind(sym = it.gpxSym())) }
    }

    @Test fun theNoteComesFromDescUnlessTheNameIsMoreThanALabel() {
        assertEquals("Cold spring", GpxWaypoint(0.0, 0.0, name = "Water", desc = "Cold spring", type = "water").pinNote())
        // Stryde's own name is only the kind's label.
        assertEquals("", GpxWaypoint(0.0, 0.0, name = "Water", type = "water").pinNote())
        // Other apps put the useful text in the name.
        assertEquals("Lunch rock", GpxWaypoint(0.0, 0.0, name = "Lunch rock").pinNote())
        assertEquals("Ask the ranger", GpxWaypoint(0.0, 0.0, name = "Hut", cmt = "Ask the ranger").pinNote())
    }
}
