package com.dailyactive

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dailyactive.data.AppDatabase
import com.dailyactive.data.Session
import com.dailyactive.domain.LinkKind
import com.dailyactive.domain.exportClientId
import com.dailyactive.health.HealthLink
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * 1.0.0 users have a version 1 database, and users of the previous update have version 3. This
 * builds each from its committed schema, fills it, and opens it with the current AppDatabase through
 * every migration (1→2 cloud, 2→3 trails, 3→4 health_link): the sessions must survive and
 * health_link must exist.
 * Then it checks the health_link queries the sync relies on.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HealthMigrationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val name = "health-migration-test.db"
    private var db: AppDatabase? = null

    @After fun close() {
        db?.close()
        context.deleteDatabase(name)
    }

    private fun createVersion(version: Int) {
        val schema = Json.parseToJsonElement(File("schemas/com.dailyactive.data.AppDatabase/$version.json").readText())
            .jsonObject["database"]!!.jsonObject
        val file = context.getDatabasePath(name).apply { parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { sql ->
            for (entity in schema["entities"]!!.jsonArray.map { it.jsonObject }) {
                val table = entity.str("tableName")
                sql.execSQL(entity.str("createSql").replace("\${TABLE_NAME}", table))
                entity["indices"]?.jsonArray?.forEach { sql.execSQL(it.jsonObject.str("createSql").replace("\${TABLE_NAME}", table)) }
            }
            schema["setupQueries"]!!.jsonArray.forEach { sql.execSQL(it.jsonPrimitive.content) }
            sql.execSQL("INSERT INTO activity_type (id, name, icon, color, tracksDistance, countsAsActive, enabled, builtIn, sortOrder) VALUES ('jogging', 'Jogging', 'jogging', 0, 1, 1, 1, 1, 1)")
            sql.execSQL(
                "INSERT INTO session (id, typeId, startAt, epochDay, durationSec, distanceM, notes, tags, place, source, createdAt, updatedAt) " +
                    "VALUES (1, 'jogging', 1000, 0, 1800, 5000.0, 'Kept through the update', '', '', 'manual', 1, 1)",
            )
            sql.version = version
        }
    }

    private fun JsonObject.str(key: String) = this[key]!!.jsonPrimitive.content

    private fun open(): AppDatabase = Room.databaseBuilder(context, AppDatabase::class.java, name)
        .addMigrations(com.dailyactive.cloud.CloudMigration)
        .addMigrations(com.dailyactive.data.TrailMigration)
        .addMigrations(com.dailyactive.data.GarageMigration)
        .addMigrations(com.dailyactive.data.RecoveryMigration)
        .addMigrations(com.dailyactive.data.SegmentMigration)
        .addMigrations(com.dailyactive.data.PinMigration)
        .addMigrations(com.dailyactive.data.CustomChallengeMigration)
        .allowMainThreadQueries().build().also { db = it }

    @Test fun version1DataSurvivesAllMigrations() = runBlocking {
        createVersion(1)
        checkSurvivedAndLinksWork()
    }

    @Test fun version3DataSurvivesHealthMigration() = runBlocking {
        createVersion(3)
        checkSurvivedAndLinksWork()
    }

    private suspend fun checkSurvivedAndLinksWork() {
        val db = open()
        val kept = db.sessions().get(1)
        assertNotNull("session lost in migration", kept)
        assertEquals("Kept through the update", kept!!.session.notes)

        val links = db.healthLinks()
        // A fresh session is waiting to be exported.
        assertEquals(listOf(1L), links.sessionsToExport(10).map { it.id })
        links.put(HealthLink(recordId = exportClientId(1), sessionId = 1, kind = LinkKind.EXPORT, sourcePackage = "me", version = 1))
        assertTrue(links.sessionsToExport(10).isEmpty())
        // Edited after the export: it goes out again.
        db.sessions().upsert(kept.session.copy(updatedAt = 50))
        assertEquals(1, links.sessionsToExport(10).size)

        // An imported session is never exported, and a merged one neither.
        db.sessions().upsert(Session(id = 2, typeId = "jogging", startAt = 5000, epochDay = 0, durationSec = 600, source = "health"))
        db.sessions().upsert(Session(id = 3, typeId = "jogging", startAt = 9000, epochDay = 0, durationSec = 600))
        links.put(HealthLink(recordId = "hc-2", sessionId = 2, kind = LinkKind.IMPORT, sourcePackage = "zepp", version = 1))
        links.put(HealthLink(recordId = "hc-3", sessionId = 3, kind = LinkKind.MERGE, sourcePackage = "zepp", version = 1))
        assertEquals(listOf(1L), links.sessionsToExport(10).map { it.id })
        assertEquals(1, links.observeImportedCount().first())
        assertEquals(2, links.observeSources().first().single().sessions)

        // Deleting sessions keeps the links as tombstones / pending deletions.
        db.sessions().delete(2)
        db.sessions().delete(1)
        assertNull(links.byRecord("hc-2")!!.sessionId)
        assertEquals(listOf(exportClientId(1)), links.orphanExports().map { it.recordId })
        assertEquals(0, links.observeImportedCount().first())
    }

    @Test fun sessionsNearFindsOverlapCandidates() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build().also { this@HealthMigrationTest.db = it }
        db.activityTypes().insertIgnore(com.dailyactive.domain.BuiltInTypes.all)
        val hour = 3_600_000L
        db.sessions().upsert(Session(id = 1, typeId = "jogging", startAt = 10 * hour, epochDay = 0, durationSec = 1800))
        db.sessions().upsert(Session(id = 2, typeId = "jogging", startAt = 100 * hour, epochDay = 0, durationSec = 1800))
        assertEquals(listOf(1L), db.healthLinks().sessionsNear(10 * hour, 11 * hour).map { it.id })
    }
}
