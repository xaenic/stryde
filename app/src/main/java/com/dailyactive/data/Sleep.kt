package com.dailyactive.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.dailyactive.domain.SleepSpan
import com.dailyactive.domain.validSleepSpan
import com.dailyactive.domain.wakeDayOf
import kotlinx.coroutines.flow.Flow
import java.time.ZoneId

/**
 * One stretch of sleep. [wakeDay] is the local date of [wakeAt]: a night belongs to the morning it
 * ended on. [externalId] is set for imported records (Health Connect) so a re-import never duplicates.
 */
@Entity(
    tableName = "sleep_entry",
    indices = [Index("wakeDay"), Index(value = ["externalId"], unique = true)],
)
data class SleepEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bedAt: Long,
    val wakeAt: Long,
    val wakeDay: Long,
    /** 1–5, null when not rated. */
    val quality: Int? = null,
    /** "manual" or "health". */
    val source: String = "manual",
    val externalId: String? = null,
) {
    fun span() = SleepSpan(bedAt, wakeAt, quality)
}

@Dao
interface SleepDao {
    @Query("SELECT * FROM sleep_entry ORDER BY wakeAt DESC")
    fun observeAll(): Flow<List<SleepEntry>>

    @Query("SELECT * FROM sleep_entry WHERE externalId = :externalId LIMIT 1")
    suspend fun byExternalId(externalId: String): SleepEntry?

    @Upsert
    suspend fun upsert(entry: SleepEntry): Long

    @Query("DELETE FROM sleep_entry WHERE id = :id")
    suspend fun delete(id: Long)
}

/**
 * The hook for reading sleep from elsewhere. When a Health Connect client lands (a `health/`
 * package), implement this with `SleepSessionRecord`s and call [SleepRepository.import]: records are
 * keyed by their id, so importing the same range twice is harmless.
 */
fun interface SleepSource {
    /** Sleep that ended after [sinceMillis]: (external id, bedAt, wakeAt). */
    suspend fun read(sinceMillis: Long): List<ImportedSleep>
}

data class ImportedSleep(val externalId: String, val bedAt: Long, val wakeAt: Long)

class SleepRepository(private val db: AppDatabase) {
    /** Newest first. */
    val all: Flow<List<SleepEntry>> = db.sleep().observeAll()

    suspend fun save(bedAt: Long, wakeAt: Long, quality: Int?, id: Long = 0): Long {
        require(validSleepSpan(bedAt, wakeAt)) { "Sleep must be between 15 minutes and 16 hours" }
        return db.sleep().upsert(
            SleepEntry(id = id, bedAt = bedAt, wakeAt = wakeAt, wakeDay = wakeDay(wakeAt), quality = quality?.coerceIn(1, 5)),
        )
    }

    /** Adds what [source] returns, skipping records already imported and spans that make no sense. Returns how many were new. */
    suspend fun import(source: SleepSource, sinceMillis: Long): Int {
        var added = 0
        for (record in source.read(sinceMillis)) {
            if (!validSleepSpan(record.bedAt, record.wakeAt)) continue
            if (db.sleep().byExternalId(record.externalId) != null) continue
            db.sleep().upsert(
                SleepEntry(
                    bedAt = record.bedAt, wakeAt = record.wakeAt, wakeDay = wakeDay(record.wakeAt),
                    source = "health", externalId = record.externalId,
                ),
            )
            added++
        }
        return added
    }

    suspend fun restore(entry: SleepEntry) = db.sleep().upsert(entry)
    suspend fun delete(id: Long) = db.sleep().delete(id)

    private fun wakeDay(wakeAt: Long) = wakeDayOf(wakeAt, ZoneId.systemDefault()).toEpochDay()
}

/**
 * Adds water and sleep logs. Written 3 → 5 because a parallel branch takes 4; the coordinator
 * renumbers it to (4, 5) at merge. It only creates tables, so existing data is untouched.
 */
val RecoveryMigration = object : Migration(3, 5) {
    override fun migrate(db: SupportSQLiteDatabase) = createRecoveryTables(db)
}

fun createRecoveryTables(db: SupportSQLiteDatabase) {
    db.execSQL(
        "CREATE TABLE IF NOT EXISTS `water_entry` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
            "`at` INTEGER NOT NULL, `epochDay` INTEGER NOT NULL, `ml` INTEGER NOT NULL)",
    )
    db.execSQL("CREATE INDEX IF NOT EXISTS `index_water_entry_epochDay` ON `water_entry` (`epochDay`)")
    db.execSQL(
        "CREATE TABLE IF NOT EXISTS `sleep_entry` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
            "`bedAt` INTEGER NOT NULL, `wakeAt` INTEGER NOT NULL, `wakeDay` INTEGER NOT NULL, `quality` INTEGER, " +
            "`source` TEXT NOT NULL, `externalId` TEXT)",
    )
    db.execSQL("CREATE INDEX IF NOT EXISTS `index_sleep_entry_wakeDay` ON `sleep_entry` (`wakeDay`)")
    db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_sleep_entry_externalId` ON `sleep_entry` (`externalId`)")
}
