package com.dailyactive.data

import androidx.room.withTransaction
import com.dailyactive.domain.localizeBuiltInName
import com.dailyactive.domain.storeBuiltInName
import com.dailyactive.domain.BuiltInTypes
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.time.ZoneId

class ActivityTypeRepository(
    private val db: AppDatabase,
    /** The built-in type's name in the app language, or null to keep the stored (English) one. */
    private val builtInName: (id: String) -> String? = { null },
    languageChanges: Flow<Any> = kotlinx.coroutines.flow.flowOf(Unit),
) {
    /** Types exactly as stored. Backups, cloud sync and Health Connect use these. */
    val stored: Flow<List<ActivityType>> = db.activityTypes().observeAll()

    /** Types for display: built-ins the user hasn't renamed show their name in the app language. */
    val all: Flow<List<ActivityType>> = kotlinx.coroutines.flow.combine(stored, languageChanges) { types, _ ->
        types.map { localizeBuiltInName(it, builtInName) }
    }

    suspend fun ensureBuiltIns() = db.activityTypes().insertIgnore(BuiltInTypes.all)
    suspend fun save(type: ActivityType) = db.activityTypes().upsert(storeBuiltInName(type, builtInName))
    suspend fun delete(type: ActivityType) = db.activityTypes().delete(type)
}

class SessionRepository(
    private val db: AppDatabase,
    private val photoStore: PhotoStore,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) {
    internal var onSessionsChanged: () -> Unit = {}

    val all: Flow<List<SessionWithPhotos>> = db.sessions().observeAll()

    fun range(fromDay: Long, toDay: Long) = db.sessions().observeRange(fromDay, toDay)
    fun observe(id: Long) = db.sessions().observe(id)
    suspend fun get(id: Long) = db.sessions().get(id)

    /** Inserts or updates [session] (epochDay is derived from startAt) and replaces its photos. */
    suspend fun save(session: Session, photoPaths: List<String>): Long {
        val day = Instant.ofEpochMilli(session.startAt).atZone(zone()).toLocalDate().toEpochDay()
        val stamped = session.copy(epochDay = day, updatedAt = System.currentTimeMillis())
        val id = db.sessions().upsert(stamped).let { if (it == -1L) session.id else it }
        val old = db.sessions().get(id)?.photos.orEmpty().map { it.path }.toSet()
        db.photos().deleteForSession(id)
        db.photos().insert(photoPaths.mapIndexed { i, p -> Photo(sessionId = id, path = p, sortOrder = i) })
        (old - photoPaths.toSet()).forEach(photoStore::delete)
        onSessionsChanged()
        return id
    }

    /** Deletes the row but keeps photo files, so [restore] (undo) can put it back. */
    suspend fun delete(id: Long): SessionWithPhotos? = trash(id)?.item

    /**
     * Deletes the session and returns everything linked to it, for [untrash]. Photo files stay:
     * the caller deletes them once Undo has expired.
     */
    suspend fun trash(id: Long): DeletedSession? {
        val deleted = db.withTransaction {
            val existing = db.sessions().get(id) ?: return@withTransaction null
            val trash = db.sessionTrash()
            DeletedSession(
                item = existing,
                points = trash.points(id),
                vehicleId = db.garage().vehicleFor(id),
                gearIds = db.garage().gearFor(id),
                healthLinkIds = trash.healthLinks(id),
                pins = db.pins().forSession(id),
            ).also { db.sessions().delete(id) }
        } ?: return null
        onSessionsChanged()
        return deleted
    }

    /** Undo for [trash]: the session comes back with its own id, track, photos and links. Returns its id. */
    suspend fun untrash(deleted: DeletedSession): Long {
        val id = db.withTransaction {
            val trash = db.sessionTrash()
            val session = deleted.item.session
            // Same id, so cloud sync and anything else keyed by it still recognises the session.
            val id = trash.insertSession(session).takeIf { it != -1L } ?: db.sessions().upsert(session.copy(id = 0))
            trash.insertPhotos(deleted.item.photos.map { it.copy(id = 0, sessionId = id) })
            trash.insertPoints(deleted.points.map { it.copy(id = 0, sessionId = id) })
            deleted.vehicleId?.let { trash.vehicleExists(it) }?.let { db.garage().linkVehicle(SessionVehicle(id, it)) }
            if (deleted.gearIds.isNotEmpty()) db.garage().linkGear(trash.existingGear(deleted.gearIds).map { SessionGear(id, it) })
            if (deleted.healthLinkIds.isNotEmpty()) trash.relinkHealth(deleted.healthLinkIds, id)
            if (deleted.pins.isNotEmpty()) db.pins().insertAll(deleted.pins.map { it.copy(id = 0, sessionId = id) })
            id
        }
        onSessionsChanged()
        return id
    }

    suspend fun restore(item: SessionWithPhotos) {
        untrash(DeletedSession(item))
    }
}
