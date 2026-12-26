package com.dailyactive.health

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.dailyactive.data.Session
import com.dailyactive.domain.LinkState
import kotlinx.coroutines.flow.Flow

/**
 * Ties a Health Connect record to a Stryde session (see domain/HealthMapping.kt LinkKind).
 * Deleting the session sets [sessionId] to null instead of dropping the row: for an import that is
 * a tombstone, so a deleted workout is never imported again; for an export it means "delete our
 * record from Health Connect on the next sync".
 */
@Entity(
    tableName = "health_link",
    foreignKeys = [ForeignKey(Session::class, ["id"], ["sessionId"], onDelete = ForeignKey.SET_NULL)],
    indices = [Index("sessionId"), Index(value = ["recordId"], unique = true)],
)
data class HealthLink(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Health Connect's record id for imports and merges; our client record id for exports. */
    val recordId: String,
    val sessionId: Long?,
    val kind: String,
    /** The app that wrote the record (our own package for exports). */
    val sourcePackage: String,
    val avgHr: Int? = null,
    val minHr: Int? = null,
    val maxHr: Int? = null,
    /** Imports: the record's last-modified time. Exports: the session's updatedAt that was written. */
    val version: Long,
    val linkedAt: Long = System.currentTimeMillis(),
) {
    val state get() = LinkState(sessionId, kind, version, linkedAt)
}

data class SourceCount(val sourcePackage: String, val sessions: Int)

@Dao
interface HealthLinkDao {
    @Query("SELECT * FROM health_link WHERE recordId = :recordId")
    suspend fun byRecord(recordId: String): HealthLink?

    @Query("SELECT * FROM health_link WHERE sessionId = :sessionId ORDER BY linkedAt DESC")
    fun observeForSession(sessionId: Long): Flow<List<HealthLink>>

    @Query("SELECT * FROM health_link WHERE sessionId = :sessionId AND kind = 'export'")
    suspend fun exportFor(sessionId: Long): HealthLink?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(link: HealthLink)

    @Delete
    suspend fun delete(link: HealthLink)

    /** Exports whose session was deleted in Stryde. */
    @Query("SELECT * FROM health_link WHERE kind = 'export' AND sessionId IS NULL")
    suspend fun orphanExports(): List<HealthLink>

    /**
     * Sessions to write to Health Connect: not imported or merged from it, and new or changed since
     * their last export.
     */
    @Query(
        """
        SELECT s.* FROM session s
        LEFT JOIN health_link e ON e.sessionId = s.id AND e.kind = 'export'
        WHERE s.source != 'health'
          AND NOT EXISTS (SELECT 1 FROM health_link m WHERE m.sessionId = s.id AND m.kind IN ('import', 'merge'))
          AND (e.id IS NULL OR e.version < s.updatedAt)
        ORDER BY s.startAt LIMIT :limit
        """,
    )
    suspend fun sessionsToExport(limit: Int): List<Session>

    /** Sessions that may overlap [startMs, endMs]: anything that starts up to a day before it ends. */
    @Query("SELECT * FROM session WHERE startAt < :endMs AND startAt > :startMs - 86400000")
    suspend fun sessionsNear(startMs: Long, endMs: Long): List<Session>

    @Query(
        """
        SELECT sourcePackage, COUNT(sessionId) AS sessions FROM health_link
        WHERE kind IN ('import', 'merge') GROUP BY sourcePackage ORDER BY sessions DESC
        """,
    )
    fun observeSources(): Flow<List<SourceCount>>

    @Query("SELECT COUNT(*) FROM health_link WHERE kind = 'import' AND sessionId IS NOT NULL")
    fun observeImportedCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM health_link WHERE kind = 'export' AND sessionId IS NOT NULL")
    fun observeExportedCount(): Flow<Int>
}
