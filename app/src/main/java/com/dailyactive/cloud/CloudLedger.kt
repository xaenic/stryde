package com.dailyactive.cloud

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Query
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/** Each row is a local snapshot and its stable cross-device identity, committed with any Room writes. */
@Entity(tableName = "cloud_revision", primaryKeys = ["account", "recordKey"])
data class CloudRevision(
    val account: String,
    val recordKey: String,
    val encoded: String,
    val localSessionId: Long?,
    val localSessionCreatedAt: Long?,
)

@Dao
interface CloudLedger {
    @Query("SELECT * FROM cloud_revision WHERE account = :account")
    suspend fun records(account: String): List<CloudRevision>

    @Upsert
    suspend fun save(rows: List<CloudRevision>)

    @Query("DELETE FROM cloud_revision WHERE account = :account")
    suspend fun clear(account: String)

    @Query("SELECT value FROM game_mark WHERE `key` = :key")
    fun observePrivacy(key: String): Flow<Long?>

    @Query("DELETE FROM game_mark WHERE `key` = :key")
    suspend fun clearPrivacy(key: String)
}

val CloudMigration = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS cloud_revision (
                account TEXT NOT NULL,
                recordKey TEXT NOT NULL,
                encoded TEXT NOT NULL,
                localSessionId INTEGER,
                localSessionCreatedAt INTEGER,
                PRIMARY KEY(account, recordKey)
            )""".trimIndent(),
        )
    }
}
