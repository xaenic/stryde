package com.dailyactive

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.dailyactive.data.AppDatabase
import com.dailyactive.data.PhotoStore
import com.dailyactive.data.Pin
import com.dailyactive.data.PinRepository
import com.dailyactive.data.SessionRepository
import com.dailyactive.data.TrackPoint
import com.dailyactive.data.importGpxSession
import com.dailyactive.data.routeVertex
import com.dailyactive.domain.PinKind
import com.dailyactive.domain.RouteCoordinate
import com.dailyactive.domain.parseGpx
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** 7 -> 8 adds map pins; everything already there survives, and pins follow their session. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class PinMigrationTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @Test fun version7UpgradesWithDataIntactAndPinsWork() = runBlocking {
        context.deleteDatabase("daily-active.db")
        seed(context, 7)
        val db = AppDatabase.build(context)
        try {
            assertEquals(9, db.openHelper.readableDatabase.version)
            assertEquals("Kept through the upgrade", db.sessions().observe(1).first()!!.session.notes)
            assertEquals(22, db.tracks().observe(1).first().size)
            assertTrue(db.pins().all().isEmpty())

            val pins = PinRepository(db)
            // A recording in progress: its pins are staged, like its points.
            db.tracks().insert(listOf(point(null, 0, 14.03, 25.0)))
            assertEquals(25.0, db.pins().lastStagedAltitude()!!, 1e-9)
            pins.drop(PinKind.WATER, "  Cold spring  ", RouteCoordinate(14.005, 121.0), 25.0, atMillis = BASE + 60_000)
            pins.drop(PinKind.VIEWPOINT, "", RouteCoordinate(14.02, 121.0), null, atMillis = BASE + 120_000)
            val staged = pins.observeStaged().first()
            assertEquals(listOf("water", "viewpoint"), staged.map { it.kind })
            assertEquals("Cold spring", staged.first().note)

            // Saving the session attaches them; nothing stays staged.
            db.pins().attachStaged(1)
            db.tracks().clearStaged()
            assertTrue(pins.observeStaged().first().isEmpty())
            val saved = pins.observe(1).first()
            assertEquals(2, saved.size)
            pins.edit(saved[1], PinKind.REST, " Bench ")
            assertEquals(PinKind.REST, pins.observe(1).first()[1].pinKind)
            assertEquals("Bench", pins.observe(1).first()[1].note)

            // A discarded recording takes its pins with it.
            pins.drop(PinKind.HAZARD, "", RouteCoordinate(14.0, 121.0), null)
            db.pins().clearStaged()
            assertEquals(2, db.pins().all().size)

            // A trail along the same road sees both pins; a trail elsewhere sees none.
            val trail = db.tracks().observe(1).first().map { it.routeVertex() }
            assertEquals(2, pins.observeNear(trail).first().size)
            val elsewhere = trail.map { it.copy(coordinate = RouteCoordinate(it.coordinate.lat + 1, it.coordinate.lon)) }
            assertTrue(pins.observeNear(elsewhere).first().isEmpty())
            assertTrue(pins.observeNear(emptyList()).first().isEmpty())

            pins.delete(saved[0].id)
            assertEquals(1, pins.observe(1).first().size)
            // Deleting the session cascades to its pins.
            db.sessions().delete(1)
            assertTrue(db.pins().all().isEmpty())
        } finally {
            db.close()
        }
    }

    @Test fun gpxWaypointsBecomePinsOfTheImportedSession() = runBlocking {
        context.deleteDatabase("daily-active.db")
        val db = AppDatabase.build(context)
        try {
            val file = parseGpx(
                """<gpx version="1.1"><wpt lat="14.001" lon="121.0"><name>Water</name><desc>Spring</desc><type>water</type></wpt>
                <wpt lat="14.002" lon="121.0"><time>2027-01-09T06:00:00Z</time><name>Car park</name><sym>Parking Area</sym></wpt>
                <trk><trkseg><trkpt lat="14.0" lon="121.0"/><trkpt lat="14.003" lon="121.0"/></trkseg></trk></gpx>""".byteInputStream(),
            )
            db.activityTypes().insertIgnore(listOf(com.dailyactive.data.ActivityType(id = "hiking", name = "Hiking", icon = "hike", color = 0)))
            val id = importGpxSession(db, SessionRepository(db, PhotoStore(context)), file, "hiking", "Ridge", BASE, 600)
            val pins = db.pins().forSession(id)
            assertEquals(listOf(PinKind.WATER, PinKind.PARKING), pins.map { it.pinKind }.sortedBy { it.ordinal })
            val water = pins.first { it.pinKind == PinKind.WATER }
            assertEquals("Spring", water.note)
            // No time in the file: it's placed at the session's start.
            assertEquals(BASE, water.atMillis)
            assertEquals(1_799_474_400_000, pins.first { it.pinKind == PinKind.PARKING }.atMillis)
            assertEquals("Car park", pins.first { it.pinKind == PinKind.PARKING }.note)
            assertNull(water.altitude)
        } finally {
            db.close()
        }
    }

    private fun point(sessionId: Long?, i: Int, lat: Double, altitude: Double) = TrackPoint(
        sessionId = sessionId, lat = lat, lon = 121.0, altitude = altitude, accuracy = 4.0, time = BASE + i * 30_000L,
        segmentMeters = if (i == 0) 0.0 else 111.0, segmentSeconds = if (i == 0) 0.0 else 30.0, smoothedAltitude = altitude,
    )

    private fun seed(context: Context, version: Int) {
        val relative = "schemas/com.dailyactive.data.AppDatabase/$version.json"
        val file = listOf(File(relative), File("app/$relative")).first { it.isFile }
        val schema = Json.parseToJsonElement(file.readText()).jsonObject.getValue("database").jsonObject
        val callback = object : SupportSQLiteOpenHelper.Callback(version) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                schema.getValue("entities").jsonArray.forEach { item ->
                    val entity = item.jsonObject
                    val table = entity.getValue("tableName").jsonPrimitive.content
                    db.execSQL(entity.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                    entity["indices"]?.jsonArray?.forEach { index ->
                        db.execSQL(index.jsonObject.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                    }
                }
                schema.getValue("setupQueries").jsonArray.forEach { db.execSQL(it.jsonPrimitive.content) }
                db.execSQL("""INSERT INTO session (id, typeId, startAt, epochDay, durationSec, distanceM,
                    notes, effort, mood, tags, place, calories, elevationGainM, source, createdAt, updatedAt) VALUES
                    (1, 'hiking', $BASE, 0, 630, 2331, 'Kept through the upgrade', 6, 4, '', '', NULL, 21, 'gps', 0, 0)""")
                (0 until 22).forEach { i ->
                    val p = point(1, i, 14.0 + i * 0.001, 20.0 + i)
                    db.execSQL("""INSERT INTO track_point (id, sessionId, lat, lon, altitude, accuracy, time, segmentMeters,
                        segmentSeconds, smoothedAltitude) VALUES (${i + 1}, 1, ${p.lat}, ${p.lon}, ${p.altitude}, 4.0, ${p.time},
                        ${p.segmentMeters}, ${p.segmentSeconds}, ${p.smoothedAltitude})""")
                }
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = error("Unexpected upgrade")
        }
        FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context).name("daily-active.db").callback(callback).build(),
        ).use { it.writableDatabase }
    }

    private companion object {
        const val BASE = 1_700_000_000_000L
    }
}
