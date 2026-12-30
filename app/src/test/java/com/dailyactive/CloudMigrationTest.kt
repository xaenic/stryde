package com.dailyactive

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dailyactive.cloud.CloudMigration
import com.dailyactive.data.AppDatabase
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CloudMigrationTest {
    @Test fun versionOneHistoryAndPhotoMetadataSurviveUpgrade() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<DailyActiveApp>()
        val name = "cloud-migration.db"
        val dbFile = context.getDatabasePath(name)
        dbFile.parentFile?.mkdirs()
        val exportedSchema = File("schemas/com.dailyactive.data.AppDatabase/1.json")
        val schema = Json.parseToJsonElement(exportedSchema.readText()).jsonObject.getValue("database").jsonObject
        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
            for (entry in schema.getValue("entities").jsonArray) {
                val entity = entry.jsonObject
                val nameInSchema = entity.getValue("tableName").jsonPrimitive.content
                val statements = listOf(entity.getValue("createSql")) +
                    entity["indices"]?.jsonArray.orEmpty().map { it.jsonObject.getValue("createSql") }
                for (statement in statements) db.execSQL(statement.jsonPrimitive.content.replace("${'$'}{TABLE_NAME}", nameInSchema))
            }
            for (setup in schema.getValue("setupQueries").jsonArray) db.execSQL(setup.jsonPrimitive.content)
            db.execSQL("""
                INSERT INTO session(id, typeId, startAt, epochDay, durationSec, notes, tags, place, source, createdAt, updatedAt)
                VALUES(42, 'hiking', 0, 0, 900, 'Trail', '', '', 'manual', 1, 1)
            """.trimIndent())
            db.execSQL("INSERT INTO photo(id, sessionId, path, sortOrder) VALUES(51, 42, '/photos/trail.jpg', 0)")
            db.version = 1
        }

        val db = Room.databaseBuilder(context, AppDatabase::class.java, name)
            .addMigrations(CloudMigration)
            .addMigrations(com.dailyactive.data.TrailMigration)
            .addMigrations(com.dailyactive.data.GarageMigration)
            .addMigrations(com.dailyactive.data.RecoveryMigration)
            .addMigrations(com.dailyactive.data.SegmentMigration)
            .addMigrations(com.dailyactive.data.PinMigration)
            .addMigrations(com.dailyactive.data.CustomChallengeMigration)
            .build()
        try {
            val restored = checkNotNull(db.sessions().get(42))
            assertEquals("Trail", restored.session.notes)
            assertEquals("/photos/trail.jpg", restored.photos.single().path)
            assertTrue(db.cloudLedger().records("new-cloud-account").isEmpty())
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }
}
