package com.dailyactive

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.dailyactive.data.AppDatabase
import com.dailyactive.data.SegmentRepository
import com.dailyactive.data.Session
import com.dailyactive.data.TrackPoint
import com.dailyactive.data.timed
import com.dailyactive.domain.routeDistances
import com.dailyactive.domain.selectRoute
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** 6 -> 7 adds segments and their efforts; everything already there survives. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class SegmentMigrationTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @Test fun version6UpgradesWithDataIntactAndSegmentsWork() = runBlocking {
        context.deleteDatabase("daily-active.db")
        seed(context, 6)
        val db = AppDatabase.build(context)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            assertEquals(9, db.openHelper.readableDatabase.version)
            assertEquals("Kept through the upgrade", db.sessions().observe(1).first()!!.session.notes)
            assertEquals(22, db.tracks().observe(1).first().size)
            assertTrue(db.segments().all().isEmpty())

            val segments = SegmentRepository(context, db, scope)
            val session = db.sessions().observe(1).first()!!.session
            val track = db.tracks().observe(1).first().map { it.timed() }
            val picked = selectRoute(track, routeDistances(track), 300.0, 1_500.0)!!
            val id = segments.create("  Seawall  ", session, picked)
            segments.matchSegment(id)
            val segment = db.segments().get(id)!!
            assertEquals("Seawall", segment.name)
            assertEquals("jogging", segment.typeId)
            assertEquals(1_200.0, segment.distanceM, 1e-6)
            assertEquals(picked.points, segment.polyline())
            val first = db.segments().observeEfforts(id).first().single()
            assertEquals(1L, first.sessionId)
            // 1.2 km at 111 m every 30 s.
            assertEquals(1_200 / 111.0 * 30, first.elapsedSec, 2.0)

            // A new session on the same route, then matching it the way the watcher does.
            val second = insertSession(db, 2, "jogging", secondsPerPoint = 25)
            segments.matchSessions(listOf(second))
            assertEquals(2, db.segments().observeEfforts(id).first().size)
            assertEquals(2, db.segments().observeBoardsFor(1).first().size)
            // Another activity type on the same road doesn't join this leaderboard.
            val ride = insertSession(db, 3, "cycling", secondsPerPoint = 10)
            segments.matchSessions(listOf(ride))
            assertEquals(2, db.segments().observeEfforts(id).first().size)
            // Matching twice replaces rather than duplicates.
            segments.matchSessions(listOf(second))
            segments.matchSegment(id)
            assertEquals(2, db.segments().observeEfforts(id).first().size)

            segments.rename(id, "Seawall sprint")
            assertEquals("Seawall sprint", db.segments().get(id)!!.name)
            segments.rename(id, "   ")
            assertEquals("Seawall sprint", db.segments().get(id)!!.name)

            // Efforts go with their session...
            db.sessions().delete(second)
            assertEquals(listOf(1L), db.segments().observeEfforts(id).first().map { it.sessionId })
            assertEquals(1, db.segments().observeSummaries().first().single().efforts)
            // ...and with their segment.
            segments.delete(id)
            assertTrue(db.segments().observeEfforts(id).first().isEmpty())
            assertEquals("Kept through the upgrade", db.sessions().observe(1).first()!!.session.notes)
        } finally {
            scope.cancel()
            db.close()
        }
    }

    @Test fun savedGpsSessionsAreMatchedInTheBackground() = runBlocking {
        context.deleteDatabase("daily-active.db")
        seed(context, 6)
        val db = AppDatabase.build(context)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val segments = SegmentRepository(context, db, scope)
            val session = db.sessions().observe(1).first()!!.session
            val track = db.tracks().observe(1).first().map { it.timed() }
            val id = segments.create("Seawall", session, selectRoute(track, routeDistances(track), 0.0, 2_000.0)!!)
            segments.install()
            val later = insertSession(db, 4, "jogging", secondsPerPoint = 20)
            var efforts = 0
            repeat(100) {
                efforts = db.segments().observeEfforts(id).first().size
                if (efforts == 2) return@repeat
                delay(100)
            }
            assertEquals(2, efforts)
            assertTrue(db.segments().observeEfforts(id).first().any { it.sessionId == later })
        } finally {
            scope.cancel()
            db.close()
        }
    }

    private suspend fun insertSession(db: AppDatabase, id: Long, typeId: String, secondsPerPoint: Int): Long {
        db.sessions().upsert(
            Session(id = id, typeId = typeId, startAt = BASE + id * 86_400_000, epochDay = id, durationSec = 21 * secondsPerPoint,
                distanceM = 2_331.0, source = "gps"),
        )
        db.tracks().insert(route(id, BASE + id * 86_400_000, secondsPerPoint))
        return id
    }

    private fun route(sessionId: Long, start: Long, secondsPerPoint: Int) = (0 until 22).map { i ->
        TrackPoint(sessionId = sessionId, lat = 14.0 + i * 0.001, lon = 121.0, altitude = 20.0 + i, accuracy = 4.0,
            time = start + i * secondsPerPoint * 1_000L, segmentMeters = if (i == 0) 0.0 else 111.0,
            segmentSeconds = if (i == 0) 0.0 else secondsPerPoint.toDouble(), smoothedAltitude = 20.0 + i)
    }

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
                    (1, 'jogging', $BASE, 0, 630, 2331, 'Kept through the upgrade', 6, 4, '', '', NULL, 21, 'gps', 0, 0)""")
                route(1, BASE, 30).forEachIndexed { i, p ->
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
