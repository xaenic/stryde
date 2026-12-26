package com.dailyactive.domain

import com.dailyactive.data.Session

/** What importing a backup does with one of its sessions. */
data class SessionMergeStep(
    /** The session's id in the backup file. */
    val backupId: Long,
    /** The row to write (id 0 = give it a new local id), or null to leave local data as it is. */
    val write: Session?,
    /** The local id it ends up with when that's already known: kept as is, or a copy already here. */
    val localId: Long?,
)

/**
 * Plans a merge that preserves unrelated local sessions when two devices allocated the same
 * numeric ID, and says where each backed-up session lands so its garage links can follow it.
 */
fun planSessionMerge(local: List<Session>, incoming: List<Session>): List<SessionMergeStep> {
    val byId = local.associateBy { it.id }
    val content = local.associateTo(mutableMapOf<Session, Long?>()) { it.copy(id = 0, updatedAt = 0) to it.id }
    return incoming.map { session ->
        val existing = byId[session.id]
        val key = session.copy(id = 0, updatedAt = 0)
        when {
            existing == null && key !in content -> SessionMergeStep(session.id, session, session.id).also { content[key] = session.id }
            existing == null -> SessionMergeStep(session.id, null, content[key])
            existing.createdAt == session.createdAt ->
                SessionMergeStep(session.id, session.takeIf { it.updatedAt > existing.updatedAt }, session.id)
            key !in content -> SessionMergeStep(session.id, session.copy(id = 0), null).also { content[key] = null }
            else -> SessionMergeStep(session.id, null, content[key])
        }
    }
}

/**
 * Merges rows that have no identity shared across devices (fuel fills, drinks, nights…): a row
 * equal to a local one by [identity] maps to it, anything else goes through [insert] with a new id.
 * Returns backup id → local id for every row, so child rows can follow their parent.
 */
suspend fun <T> mergeRows(
    local: List<T>,
    incoming: List<T>,
    id: (T) -> Long,
    identity: (T) -> Any?,
    insert: suspend (T) -> Long,
): Map<Long, Long> {
    val known = local.associateTo(mutableMapOf()) { identity(it) to id(it) }
    return incoming.associate { row ->
        val key = identity(row)
        id(row) to (known[key] ?: insert(row).also { known[key] = it })
    }
}
