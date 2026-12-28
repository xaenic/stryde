package com.dailyactive

import com.dailyactive.data.ActivityType
import com.dailyactive.data.Session
import com.dailyactive.domain.CsvHeaders
import com.dailyactive.domain.GpxError
import com.dailyactive.domain.GpxFile
import com.dailyactive.domain.GpxOutPoint
import com.dailyactive.domain.GpxPoint
import com.dailyactive.domain.GpxWaypoint
import com.dailyactive.domain.PinKind
import com.dailyactive.domain.pinKind
import com.dailyactive.domain.pinNote
import com.dailyactive.domain.csvCell
import com.dailyactive.domain.exportFileName
import com.dailyactive.domain.legs
import com.dailyactive.domain.parseGpx
import com.dailyactive.domain.parseGpxTime
import com.dailyactive.domain.sessionsCsv
import com.dailyactive.domain.summary
import com.dailyactive.domain.trailRoute
import com.dailyactive.domain.writeGpx
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.SequenceInputStream
import java.time.ZoneOffset
import java.util.Collections
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class GpxTest {
    private fun parse(xml: String) = parseGpx(ByteArrayInputStream(xml.toByteArray()))

    @Test fun readsAGpx11TrackWithSegmentsElevationAndTime() {
        val file = parse(
            """<?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1" creator="Watch" xmlns="http://www.topografix.com/GPX/1/1">
              <metadata><name>File name</name></metadata>
              <wpt lat="1" lon="1"><name>Ignored</name></wpt>
              <trk><name>Morning &amp; ridge</name>
                <trkseg>
                  <trkpt lat="14.0" lon="121.0"><ele>100</ele><time>2027-01-09T06:00:00Z</time><name>pt</name></trkpt>
                  <trkpt lat="14.001" lon="121.0"><ele>110.5</ele><time>2027-01-09T06:01:00.500Z</time></trkpt>
                </trkseg>
                <trkseg><trkpt lat="14.002" lon="121.0"><time>2027-01-09T14:10:00+08:00</time></trkpt></trkseg>
              </trk>
            </gpx>""",
        )
        assertEquals("Morning & ridge", file.name)
        assertEquals(listOf(2, 1), file.segments.map { it.size })
        assertEquals(GpxPoint(14.001, 121.0, 110.5, 1_799_474_460_500), file.segments[0][1])
        val summary = file.summary()
        assertEquals(111.2, summary.meters, 0.5)
        assertEquals(1_799_474_400_000, summary.startMs)
        assertEquals(600, summary.durationSec)
    }

    @Test fun readsGpx10RoutesWithPrefixesAndFileName() {
        val file = parse(
            """<gpx:gpx version="1.0" xmlns:gpx="http://www.topografix.com/GPX/1/0"><gpx:name>Old file</gpx:name>
              <gpx:rte><gpx:rtept lat="10" lon="20"/><gpx:rtept lat="10.01" lon="20"/></gpx:rte>
              <gpx:rte><gpx:rtept lat="11" lon="20"/></gpx:rte></gpx:gpx>""",
        )
        assertEquals("Old file", file.name)
        assertEquals(listOf(2, 1), file.segments.map { it.size })
        assertNull(file.summary().durationSec)
    }

    @Test fun skipsBadPointsAndRejectsBrokenOrEmptyFiles() {
        val file = parse("""<gpx><trk><trkseg><trkpt lat="x" lon="1"/><trkpt lat="95" lon="1"/><trkpt lat="1" lon="2"/></trkseg></trk></gpx>""")
        assertEquals(1, file.points)
        assertThrows(GpxError.Empty::class.java) { parse("""<gpx version="1.1"><wpt lat="1" lon="1"/></gpx>""") }
        assertThrows(GpxError.Malformed::class.java) { parse("""<gpx><trk><trkseg><trkpt lat="1" lon="2">""") }
        assertThrows(GpxError.Malformed::class.java) { parse("not xml at all") }
        assertThrows(GpxError.Malformed::class.java) { parse("""<kml><trkpt lat="1" lon="2"/></kml>""") }
        assertThrows(GpxError.Malformed::class.java) {
            parse("""<?xml version="1.0"?><!DOCTYPE gpx [<!ENTITY x SYSTEM "file:///etc/passwd">]><gpx><trk><trkseg><trkpt lat="1" lon="2"><name>&x;</name></trkpt></trkseg></trk></gpx>""")
        }
    }

    @Test fun streamsBigFilesAndStopsAtTheLimit() {
        fun big(count: Int): InputStream {
            val parts = sequence {
                yield("<gpx><trk><trkseg>")
                repeat(count) { yield("<trkpt lat=\"${10 + it * 1e-5}\" lon=\"20\"><ele>5</ele></trkpt>") }
                yield("</trkseg></trk></gpx>")
            }.map { ByteArrayInputStream(it.toByteArray()) as InputStream }.iterator()
            return SequenceInputStream(Collections.enumeration(parts.asSequence().toList()))
        }
        assertEquals(100_000, parseGpx(big(100_000)).points)
        assertThrows(GpxError.TooLarge::class.java) { parseGpx(big(2_000), maxPoints = 1_000) }
        assertThrows(java.util.concurrent.CancellationException::class.java) { parseGpx(big(5_000), cancelled = { true }) }
    }

    @Test fun timesWithoutAnOffsetAreUtc() {
        assertEquals(parseGpxTime("2027-01-09T06:00:00Z"), parseGpxTime("2027-01-09T06:00:00"))
        assertNull(parseGpxTime("yesterday"))
    }

    @Test fun legsBreakAtSegmentsDropRepeatsAndThinHugeFiles() {
        val a = GpxPoint(14.0, 121.0, timeMs = 0)
        val b = GpxPoint(14.001, 121.0, timeMs = 30_000)
        val file = GpxFile(null, listOf(listOf(a, a, b), listOf(b)))
        val legs = file.legs()
        assertEquals(3, legs.size)
        assertEquals(0.0, legs[0].meters, 0.0)
        assertEquals(30.0, legs[1].seconds, 0.0)
        assertTrue(legs[1].meters > 100)
        assertEquals(0.0, legs[2].meters, 0.0)
        val long = GpxFile(null, listOf(List(10_000) { GpxPoint(10 + it * 1e-4, 20.0) }))
        val thinned = long.legs(maxPoints = 1_000)
        assertTrue(thinned.size in 900..1_001)
        assertEquals(long.segments[0].last(), thinned.last().point)
    }

    @Test fun trailRoutesAreSimplifiedAndKeepBreaks() {
        val straight = List(1_000) { GpxPoint(10 + it * 1e-5, 20.0) }
        val route = GpxFile(null, listOf(straight, straight)).trailRoute()
        assertEquals(4, route.size)
        assertEquals(listOf(false, true, false, true), route.map { it.connects })
    }

    @Test fun writtenGpxParsesBackWithSegmentsElevationAndTime() {
        val out = StringBuilder()
        writeGpx(
            out, "Ridge <loop> & \"more\"", "Hiking", 1_000,
            listOf(
                GpxOutPoint(14.0, 121.0, 100.0, 1_799_474_400_000, false),
                GpxOutPoint(14.001, 121.0, null, 1_799_474_460_000, true),
                GpxOutPoint(14.002, 121.0, 101.25, null, false),
            ),
        )
        assertTrue(out.startsWith("<?xml"))
        assertTrue("<ele>101.3</ele>" in out || "<ele>101.2</ele>" in out)
        val back = parse(out.toString())
        assertEquals("Ridge <loop> & \"more\"", back.name)
        assertEquals(listOf(2, 1), back.segments.map { it.size })
        assertEquals(GpxPoint(14.0, 121.0, 100.0, 1_799_474_400_000), back.segments[0][0])
        assertEquals(60, back.summary().durationSec)
    }

    @Test fun exportFileNamesAreSafe() {
        assertEquals("morning-hike-2027-01-09.gpx", exportFileName("Morning hike · 2027/01/09", "gpx"))
        assertEquals("stryde.csv", exportFileName("¡¿", "csv"))
    }

    @Test fun csvCellsCannotRunFormulas() {
        assertEquals("\"'=HYPERLINK(\"\"x\"\")\"", csvCell("=HYPERLINK(\"x\")"))
        listOf("+1", "-1", "@SUM(A1)", "\tcmd").forEach { assertTrue(it, csvCell(it).startsWith("\"'")) }
        assertEquals("\"Ridge = fun\"", csvCell("Ridge = fun"))
        assertEquals("\"\"", csvCell(""))
    }

    @Test fun csvUsesTheUsersUnitsAndLocalisedHeaders() {
        val type = ActivityType(id = "hiking", name = "Senderismo", icon = "hike", color = 0)
        val session = Session(typeId = "hiking", startAt = 0, epochDay = 0, durationSec = 3600, distanceM = 1609.344,
            elevationGainM = 100.0, calories = 300, notes = "-cold-", place = "Cerro", source = "gpx")
        val csv = sessionsCsv(listOf(session), mapOf(type.id to type), miles = true,
            headers = CsvHeaders(distance = "Distancia (%1\$s)"), zone = ZoneOffset.UTC)
        val (header, row) = csv.removePrefix("﻿").split("\r\n")
        assertTrue(header, "\"Distancia (mi)\"" in header && "\"Elevation gain (ft)\"" in header)
        assertEquals("\"1970-01-01 00:00\",\"Senderismo\",\"60\",\"1\",\"328\",\"300\",\"\",\"\",\"\",\"'-cold-\",\"Cerro\",\"gpx\"", row)
        assertFalse(sessionsCsv(emptyList(), emptyMap()).contains("\r\n\""))
    }

    @Test fun readsWaypointsWithTheirTextElevationAndTime() {
        val file = parse(
            """<?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1" creator="Other app" xmlns="http://www.topografix.com/GPX/1/1">
              <metadata><name>Ridge</name></metadata>
              <wpt lat="14.5" lon="121.25"><ele>412.5</ele><time>2027-01-09T06:00:00Z</time>
                <name>Spring</name><desc>Cold &amp; clear</desc><sym>Drinking Water</sym></wpt>
              <wpt lat="14.6" lon="121.3"><name>Lunch rock</name></wpt>
              <wpt lat="95" lon="121.3"><name>Impossible</name></wpt>
              <trk><name>Ridge walk</name><trkseg>
                <trkpt lat="14.5" lon="121.25"/><trkpt lat="14.51" lon="121.25"/>
              </trkseg></trk>
            </gpx>""",
        )
        assertEquals("Ridge walk", file.name)
        assertEquals(2, file.waypoints.size)
        val spring = file.waypoints[0]
        assertEquals(GpxWaypoint(14.5, 121.25, 412.5, 1_799_474_400_000, "Spring", "Cold & clear", null, "Drinking Water", null), spring)
        assertEquals(PinKind.WATER, spring.pinKind())
        assertEquals("Cold & clear", spring.pinNote())
        assertEquals(PinKind.OTHER, file.waypoints[1].pinKind())
        assertEquals("Lunch rock", file.waypoints[1].pinNote())
        // Waypoints don't count as route points.
        assertEquals(2, file.points)
    }

    @Test fun aFileWithOnlyWaypointsIsStillEmpty() {
        assertThrows(GpxError.Empty::class.java) {
            parse("""<gpx version="1.1"><wpt lat="1" lon="1"><name>Only a spot</name></wpt></gpx>""")
        }
    }

    @Test fun pinsAreWrittenAsWaypointsBeforeTheTrackAndReadBack() {
        val out = StringBuilder()
        val pins = listOf(
            GpxWaypoint(14.0, 121.0, 88.0, 1_799_474_400_000, name = "Viewpoint", desc = "Sunrise <here>", sym = "Scenic Area", type = "viewpoint"),
            GpxWaypoint(14.001, 121.0, null, 1_799_474_460_000, name = "Water", sym = "Drinking Water", type = "water"),
        )
        writeGpx(
            out, "Ridge", "Hiking", 1_799_474_400_000,
            listOf(GpxOutPoint(14.0, 121.0, 100.0, 1_799_474_400_000, false), GpxOutPoint(14.001, 121.0, 101.0, 1_799_474_460_000, true)),
            pins,
        )
        val xml = out.toString()
        assertTrue(xml, xml.indexOf("<wpt") in 0 until xml.indexOf("<trk>"))
        val back = parse(xml)
        assertEquals(pins, back.waypoints.map { it.copy(cmt = null) })
        assertEquals(listOf(PinKind.VIEWPOINT, PinKind.WATER), back.waypoints.map { it.pinKind() })
        assertEquals(listOf("Sunrise <here>", ""), back.waypoints.map { it.pinNote() })
        assertEquals(listOf(2), back.segments.map { it.size })
        // Without pins the file is exactly what it was before pins existed.
        val plain = StringBuilder().also { writeGpx(it, "Ridge", null, null, listOf(GpxOutPoint(14.0, 121.0, null, null, false))) }
        assertFalse(plain.toString().contains("<wpt"))
    }
}
