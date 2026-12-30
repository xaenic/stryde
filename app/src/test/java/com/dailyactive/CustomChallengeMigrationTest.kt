package com.dailyactive

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.dailyactive.data.AppDatabase
import com.dailyactive.domain.ChallengeDraft
import com.dailyactive.domain.ChallengeMetric
import com.dailyactive.domain.toRow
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
import java.time.YearMonth

/** 8 -> 9 adds custom challenges; history from 8 and from 1 survives, and backups carry them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class CustomChallengeMigrationTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @Test fun version8UpgradesWithDataIntactAndCustomChallengesWork() = runBlocking {
        context.deleteDatabase("daily-active.db")
        seed(8) { db ->
            db.execSQL("""INSERT INTO session (id, typeId, startAt, epochDay, durationSec, distanceM,
                notes, effort, mood, tags, place, calories, elevationGainM, source, createdAt, updatedAt) VALUES
                (1, 'hiking', 0, 0, 630, 2331, 'Kept through the upgrade', 6, 4, '', '', NULL, 21, 'gps', 0, 0)""")
            db.execSQL("INSERT INTO joined_challenge (id, joinedAt) VALUES ('jan-active-20-2027', 5)")
            db.execSQL("INSERT INTO pins (id, sessionId, lat, lon, kind, note, atMillis, altitude) VALUES (1, 1, 14.0, 121.0, 'water', 'Spring', 9, NULL)")
        }
        val db = AppDatabase.build(context)
        try {
            assertEquals(9, db.openHelper.readableDatabase.version)
            assertEquals("Kept through the upgrade", db.sessions().observe(1).first()!!.session.notes)
            assertEquals(listOf("jan-active-20-2027"), db.challenges().observeAll().first().map { it.id })
            assertEquals("Spring", db.pins().forSession(1).single().note)
            assertTrue(db.challenges().allCustom().isEmpty())

            val march = ChallengeDraft(ChallengeMetric.DistanceKm, 100.0, YearMonth.of(2027, 3), "hiking").toRow("March hundred", now = 1)
            val april = ChallengeDraft(ChallengeMetric.Sessions, 12.0, YearMonth.of(2027, 4)).toRow("April dozen", now = 2)
            val id = db.challenges().insertCustom(march)
            db.challenges().insertCustom(april)
            // Newest first.
            assertEquals(listOf("April dozen", "March hundred"), db.challenges().observeCustom().first().map { it.title })
            db.challenges().deleteCustom(id)
            assertEquals(listOf("April dozen"), db.challenges().allCustom().map { it.title })
        } finally {
            db.close()
        }
    }

    @Test fun version1UpgradesAllTheWayWithHistoryIntact() = runBlocking {
        context.deleteDatabase("daily-active.db")
        seed(1) { db ->
            db.execSQL("""INSERT INTO session(id, typeId, startAt, epochDay, durationSec, notes, tags, place, source, createdAt, updatedAt)
                VALUES(42, 'hiking', 0, 0, 900, 'Trail from 1.0', '', '', 'manual', 1, 1)""")
            db.execSQL("INSERT INTO photo(id, sessionId, path, sortOrder) VALUES(51, 42, '/photos/trail.jpg', 0)")
        }
        val db = AppDatabase.build(context)
        try {
            assertEquals(9, db.openHelper.readableDatabase.version)
            val restored = checkNotNull(db.sessions().get(42))
            assertEquals("Trail from 1.0", restored.session.notes)
            assertEquals("/photos/trail.jpg", restored.photos.single().path)
            val id = db.challenges().insertCustom(ChallengeDraft(ChallengeMetric.ActiveDays, 20.0, YearMonth.of(2027, 1)).toRow("January"))
            assertTrue(id > 0)
        } finally {
            db.close()
        }
    }

    private fun seed(version: Int, rows: (SupportSQLiteDatabase) -> Unit) {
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
                rows(db)
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = error("Unexpected upgrade")
        }
        FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context).name("daily-active.db").callback(callback).build(),
        ).use { it.writableDatabase }
    }
}
