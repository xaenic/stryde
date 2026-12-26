package com.dailyactive

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.dailyactive.data.AppDatabase
import com.dailyactive.data.Session
import com.dailyactive.data.TrackPoint
import com.dailyactive.data.savedTrail
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class TrailMigrationTest {
    @Test fun publicAndCloudDatabasesUpgradeAndTrailSurvivesDeletionOfSource() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        for (version in listOf(1, 2)) {
            context.deleteDatabase("daily-active.db")
            seedDatabase(context, version)
            val database = AppDatabase.build(context)
            try {
                val session = database.sessions().observe(1).first()!!.session
                val points = database.tracks().observe(1).first()
                assertEquals("Preserved session", session.notes)
                assertEquals(2, points.size)
                if (version == 2) {
                    assertEquals("test", database.cloudLedger().records("account").single().encoded)
                }
                database.trails().insert(savedTrail(" Ridge ", session, points))
                database.sessions().delete(session.id)
                assertTrue(database.tracks().observe(1).first().isEmpty())
                val trail = database.trails().observeAll().first().single()
                assertEquals("Ridge", trail.name)
                assertEquals(100.0, trail.distanceM, 0.0)
                assertEquals(12.0, trail.elevationGainM!!, 0.0)
                assertEquals(listOf(false, true), trail.route().map { it.connects })
            } finally {
                database.close()
            }
        }
    }

    private fun seedDatabase(context: Context, version: Int) {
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
                    (1, 'hiking', 0, 0, 90, 100, 'Preserved session', NULL, NULL, '', '', NULL, 12, 'gps', 0, 0)""")
                db.execSQL("""INSERT INTO track_point VALUES
                    (1, 1, 14, 121, NULL, 4, 0, 0, 0, NULL),
                    (2, 1, 14.001, 121, NULL, 4, 1, 100, 10, NULL)""")
                if (version == 2) db.execSQL("INSERT INTO cloud_revision VALUES ('account', 'key', 'test', 1, 0)")
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = error("Unexpected upgrade")
        }
        FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context).name("daily-active.db").callback(callback).build(),
        ).use { it.writableDatabase }
    }
}
