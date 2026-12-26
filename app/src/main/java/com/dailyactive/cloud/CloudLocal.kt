package com.dailyactive.cloud

import androidx.room.withTransaction
import com.dailyactive.AppGraph
import com.dailyactive.data.ActivityType
import com.dailyactive.data.AppSettings
import com.dailyactive.data.GameMark
import com.dailyactive.data.PlannedDay
import com.dailyactive.data.Session
import com.dailyactive.data.TypeWeeklyGoal
import com.dailyactive.domain.BuiltInTypes
import com.dailyactive.domain.SyncRecord
import com.dailyactive.domain.mergeSyncRecords
import com.dailyactive.domain.nextSyncRevision
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import java.util.UUID

@Serializable
internal data class BackedSession(val session: Session, val shared: Boolean, val active: Boolean)

internal fun privacyKey(session: Session) = "cloud-sharing:${session.id}:${session.createdAt}"

internal class CloudLocal(private val graph: AppGraph) {
    private val ledger get() = graph.db.cloudLedger()
    private val defaultSettings = settingsFields(AppSettings())
    private val builtIns = BuiltInTypes.all.associateBy { it.id }

    suspend fun collect(account: String): List<SyncRecord> = graph.db.withTransaction {
        capture(account, graph.settings.settings.first()).values.map { it.record }
    }

    suspend fun apply(account: String, remote: List<SyncRecord>): Boolean = graph.db.withTransaction {
        val settings = graph.settings.settings.first()
        val local = capture(account, settings)
        val merged = mergeSyncRecords(local.values.map { it.record }, remote)
        val incoming = merged.filter { local[it.key]?.record != it }
        val settingsEdits = incoming.filter { it.key.startsWith("setting/") }.associate { record ->
            val field = record.key.substringAfter('/')
            field to if (record.deleted) defaultSettings[field] else record.value
        }.filterValues { it != null }
        if (settingsEdits.isNotEmpty()) {
            val values = settingsFields(settings).toMutableMap()
            settingsEdits.forEach { (key, value) -> values[key] = checkNotNull(value) }
            val updated = cloudJson.decodeFromJsonElement<AppSettings>(JsonObject(values)).copy(onboardingDone = settings.onboardingDone)
            var applied = false
            graph.settings.update { current ->
                if (current != settings) current else updated.also { applied = true }
            }
            if (!applied) return@withTransaction false
        }
        val rows = incoming.mapNotNull { record ->
            val previous = local[record.key]?.row
            val updated = when (record.key.substringBefore('/')) {
                "session" -> applySession(record, previous)
                "type" -> {
                    val id = record.key.substringAfter('/')
                    if (record.deleted) graph.types.stored.first().find { it.id == id && !it.builtIn }?.let { graph.types.delete(it) }
                    else graph.types.save(cloudJson.decodeFromJsonElement<ActivityType>(record.value).copy(id = id))
                    null
                }
                "goal" -> {
                    val id = record.key.substringAfter('/')
                    if (record.deleted) graph.db.goals().deleteTypeGoal(id)
                    else graph.db.goals().upsertTypeGoal(cloudJson.decodeFromJsonElement<TypeWeeklyGoal>(record.value).copy(typeId = id))
                    null
                }
                "plan" -> {
                    val day = record.key.substringAfter('/').toInt()
                    require(day in 1..7)
                    if (record.deleted) graph.db.goals().deletePlannedDay(day)
                    else graph.db.goals().upsertPlannedDay(cloudJson.decodeFromJsonElement<PlannedDay>(record.value).copy(dayOfWeek = day))
                    null
                }
                "setting" -> null
                else -> return@mapNotNull null
            }
            row(account, record, updated)
        }
        ledger.save(rows)
        true
    }

    private suspend fun capture(account: String, settings: AppSettings): Map<String, Captured> {
        val previous = ledger.records(account).associate { it.recordKey to Captured(cloudJson.decodeFromString(it.encoded), it) }
        val sessionKeys = previous.values.filter { !it.record.deleted && it.row.localSessionId != null }
            .associate { (it.row.localSessionId to it.row.localSessionCreatedAt) to it.record.key }
        val captured = mutableMapOf<String, Captured>()
        val now = System.currentTimeMillis()
        fun add(key: String, value: JsonElement, at: Long = now, session: Session? = null) {
            val record = nextSyncRevision(key, previous[key]?.record, value, at) { UUID.randomUUID().toString() }
            captured[key] = Captured(record, row(account, record, session))
        }

        val types = graph.types.stored.first().associateBy { it.id }
        val goals = graph.db.goals()
        for ((session) in graph.sessions.all.first()) {
            val key = sessionKeys[session.id to session.createdAt] ?: "session/${UUID.randomUUID()}"
            val shared = (goals.mark(privacyKey(session)) ?: 1L) != 0L
            val old = previous[key]?.record?.value?.let { cloudJson.decodeFromJsonElement<BackedSession>(it) }
            val at = when {
                old == null -> (goals.mark(privacyKey(session))?.let { now } ?: session.updatedAt)
                old.shared != shared || old.active != (types[session.typeId]?.countsAsActive ?: true) -> now
                else -> session.updatedAt
            }
            val backup = BackedSession(session.copy(id = 0), shared, types[session.typeId]?.countsAsActive ?: true)
            add(key, cloudJson.encodeToJsonElement(backup), at, session)
        }
        types.values.forEach {
            val key = "type/${it.id}"
            add(key, cloudJson.encodeToJsonElement(it), if (key !in previous && it == builtIns[it.id]) 0 else now)
        }
        goals.observeTypeGoals().first().forEach { add("goal/${it.typeId}", cloudJson.encodeToJsonElement(it)) }
        goals.observePlan().first().forEach { add("plan/${it.dayOfWeek}", cloudJson.encodeToJsonElement(it)) }
        settingsFields(settings).forEach { (field, value) ->
            // Defaults on a clean install have no edits to sync. A reset after an edit does.
            val key = "setting/$field"
            if (value != defaultSettings[field] || key in previous) add(key, value)
        }
        previous.forEach { (key, old) ->
            if (key !in captured) {
                if (old.record.deleted || key.startsWith("setting/") || key.substringBefore('/') !in knownKinds) captured[key] = old
                else add(key, JsonNull)
            }
        }
        ledger.save(captured.values.filter { previous[it.record.key] != it }.map { it.row })
        return captured
    }

    private suspend fun applySession(record: SyncRecord, previous: CloudRevision?): Session? {
        val dao = graph.db.sessions()
        val existing = previous?.localSessionId?.let { dao.get(it)?.session }
            ?.takeIf { it.createdAt == previous.localSessionCreatedAt }
        if (record.deleted) {
            if (existing != null) {
                dao.delete(existing.id)
                ledger.clearPrivacy(privacyKey(existing))
            }
            return null
        }
        val incoming = cloudJson.decodeFromJsonElement<BackedSession>(record.value)
        val session = incoming.session.copy(id = existing?.id ?: 0)
        require(session.durationSec > 0 && session.typeId.isNotBlank())
        val id = if (session == existing) session.id else dao.upsert(session).let { if (it == -1L) session.id else it }
        return session.copy(id = id).also {
            graph.db.goals().setMark(GameMark(privacyKey(it), if (incoming.shared) 1L else 0L))
        }
    }

    private fun row(account: String, record: SyncRecord, session: Session?) =
        CloudRevision(account, record.key, cloudJson.encodeToString(record), session?.id, session?.createdAt)

    private fun settingsFields(settings: AppSettings) =
        (cloudJson.encodeToJsonElement(settings) as JsonObject).filterKeys { it != "onboardingDone" }

    private data class Captured(val record: SyncRecord, val row: CloudRevision)

    private companion object {
        val knownKinds = setOf("session", "type", "goal", "plan", "setting")
    }
}
