package com.dailyactive

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.dailyactive.data.AppDatabase
import com.dailyactive.data.ImportedSleep
import com.dailyactive.data.SleepRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Upgrading from the last shipped schema keeps every session and adds the water and sleep logs. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class RecoveryMigrationTest {
    @Test fun version5UpgradesWithDataIntactAndRecoveryTablesWork() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase("daily-active.db")
        seed(context, 5)
        val db = AppDatabase.build(context)
        try {
            val session = db.sessions().observe(1).first()!!.session
            assertEquals("Kept through the upgrade", session.notes)
            assertEquals("Ridge", db.trails().observeAll().first().single().name)

            db.water().upsert(com.dailyactive.data.WaterEntry(at = 1_000, epochDay = 0, ml = 250))
            db.water().upsert(com.dailyactive.data.WaterEntry(at = 2_000, epochDay = 0, ml = 500))
            assertEquals(750, db.water().totalOn(0))

            val sleep = SleepRepository(db)
            val hour = 3_600_000L
            sleep.save(bedAt = 0, wakeAt = 8 * hour, quality = 4)
            val source = com.dailyactive.data.SleepSource { listOf(ImportedSleep("hc-1", 24 * hour, 31 * hour), ImportedSleep("bad", 5, 4)) }
            assertEquals(1, sleep.import(source, 0))
            assertEquals(0, sleep.import(source, 0))
            val nights = sleep.all.first()
            assertEquals(2, nights.size)
            assertEquals("health", nights.first().source)
            assertEquals(4, nights.last().quality)
        } finally {
            db.close()
        }
    }

    /** A 1.0.0 database goes through cloud, trails, Health Connect, garage and then water and sleep. */
    @Test fun version1UpgradesAllTheWayToRecoveryTables() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase("daily-active.db")
        seed(context, 1)
        val db = AppDatabase.build(context)
        try {
            val session = db.sessions().observe(1).first()!!.session
            assertEquals("Kept through the upgrade", session.notes)
            assertEquals(6, session.effort)
            assertEquals(0, db.water().totalOn(0))
            db.water().upsert(com.dailyactive.data.WaterEntry(at = 1_000, epochDay = 0, ml = 330))
            assertEquals(330, db.water().totalOn(0))
            SleepRepository(db).save(bedAt = 0, wakeAt = 7 * 3_600_000L, quality = null)
            assertEquals(1, db.sleep().observeAll().first().size)
            assertEquals(6, db.openHelper.readableDatabase.version)
        } finally {
            db.close()
        }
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
                    (1, 'hiking', 0, 0, 90, 100, 'Kept through the upgrade', 6, 4, '', '', NULL, 12, 'manual', 0, 0)""")
                if (version >= 3) db.execSQL("INSERT INTO saved_trail (id, name, typeId, distanceM, elevationGainM, routeJson) VALUES (1, 'Ridge', 'hiking', 100, NULL, '[]')")
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = error("Unexpected upgrade")
        }
        FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context).name("daily-active.db").callback(callback).build(),
        ).use { it.writableDatabase }
    }
}
