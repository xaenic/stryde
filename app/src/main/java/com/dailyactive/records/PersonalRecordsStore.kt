package com.dailyactive.records

import android.util.Log
import com.dailyactive.data.ActivityType
import com.dailyactive.data.ActivityTypeRepository
import com.dailyactive.data.AppDatabase
import com.dailyactive.data.Celebration
import com.dailyactive.data.GameMark
import com.dailyactive.data.Gamification
import com.dailyactive.data.Session
import com.dailyactive.data.SessionRepository
import com.dailyactive.data.SettingsRepository
import com.dailyactive.domain.RecordBook
import com.dailyactive.domain.SessionEfforts
import com.dailyactive.domain.newRecords
import com.dailyactive.domain.personalRecords
import com.dailyactive.domain.recordMarkKey
import com.dailyactive.domain.sessionEfforts
import com.dailyactive.domain.visibleRecordKinds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Computes personal records from existing sessions and their GPS tracks: no stored table, so
 * nothing to migrate. Per-session efforts are cached in memory, keyed by what they depend on,
 * so only new or edited sessions read their track points again.
 */
class PersonalRecordsStore(
    private val db: AppDatabase,
    private val sessions: SessionRepository,
    private val types: ActivityTypeRepository,
    private val settings: SettingsRepository,
    private val gamification: Gamification,
) {
    private data class Key(val updatedAt: Long, val typeId: String, val efforts: Boolean, val distance: Boolean, val track: Boolean)

    private val cache = HashMap<Long, Pair<Key, SessionEfforts>>()
    private val mutex = Mutex()

    /** The record book for [all] sessions. Reads track points off the main thread. */
    suspend fun book(all: List<Session>, typesById: Map<String, ActivityType>): RecordBook = withContext(Dispatchers.IO) {
        mutex.withLock {
            val tracked = db.tracks().sessionIdsWithPoints().toHashSet()
            val efforts = all.map { s ->
                val type = typesById[s.typeId]
                // Unknown types (deleted) keep their distance, duration and climb records.
                val key = Key(s.updatedAt, s.typeId, type?.countsAsActive ?: true, type?.tracksDistance ?: true, s.id in tracked)
                cache[s.id]?.takeIf { it.first == key }?.second ?: run {
                    val legs = if (key.track && key.efforts && key.distance) db.tracks().observe(s.id).first().map { it.leg } else emptyList()
                    sessionEfforts(s, legs, key.efforts, key.distance).also { cache[s.id] = key to it }
                }
            }
            val ids = all.mapTo(HashSet()) { it.id }
            cache.keys.retainAll(ids)
            personalRecords(efforts)
        }
    }

    private suspend fun current(): RecordBook = book(sessions.all.first().map { it.session }, typesById())

    private suspend fun typesById() = types.all.first().associateBy { it.id }

    /** The book before a save, for [checkSaved]. Null if it can't be read; the check then relies on marks. */
    suspend fun snapshot(): RecordBook? = try {
        current()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Could not read records before saving", e)
        null
    }

    /**
     * After [sessionId] was saved from the log form: celebrates the records it newly holds, then
     * remembers every current holder so the same record isn't celebrated twice (e.g. on re-save).
     */
    suspend fun checkSaved(sessionId: Long, before: RecordBook?) {
        try {
            val after = current()
            val miles = settings.settings.first().useMiles
            val goals = db.goals()
            val acknowledged = after.heldBy(sessionId).associate { r ->
                val key = recordMarkKey(r.typeId, r.kind)
                key to goals.mark(key)
            }.filterValues { it != null }
            val fresh = newRecords(after, before ?: after.withoutHolder(sessionId), sessionId, acknowledged, visibleRecordKinds(miles))
            after.byType.values.forEach { records ->
                records.values.forEach { goals.setMark(GameMark(recordMarkKey(it.typeId, it.kind), it.sessionId)) }
            }
            if (fresh.isNotEmpty()) {
                val typeName = typesById()[fresh.first().typeId]?.name ?: fresh.first().typeId
                gamification.celebrate(Celebration.NewRecords(sessionId, typeName, fresh, miles))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not check personal records", e)
        }
    }

    private fun RecordBook.withoutHolder(sessionId: Long) =
        copy(byType = byType.mapValues { (_, r) -> r.filterValues { it.sessionId != sessionId } })

    private companion object {
        const val TAG = "PersonalRecords"
    }
}
