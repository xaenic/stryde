package com.dailyactive.data

import com.dailyactive.domain.BuiltInTypes
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.time.ZoneId

class ActivityTypeRepository(private val db: AppDatabase) {
    val all: Flow<List<ActivityType>> = db.activityTypes().observeAll()

    suspend fun ensureBuiltIns() = db.activityTypes().insertIgnore(BuiltInTypes.all)
    suspend fun save(type: ActivityType) = db.activityTypes().upsert(type)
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
    suspend fun delete(id: Long): SessionWithPhotos? {
        val existing = db.sessions().get(id) ?: return null
        db.sessions().delete(id)
        onSessionsChanged()
        return existing
    }

    suspend fun restore(item: SessionWithPhotos) {
        save(item.session.copy(id = 0), item.photos.map { it.path })
    }
}
