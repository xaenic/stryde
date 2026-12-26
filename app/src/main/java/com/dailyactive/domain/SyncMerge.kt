package com.dailyactive.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull

/** Full revisions make deletes durable and retries idempotent across devices. */
@Serializable
data class SyncRecord(
    val key: String,
    val updatedAt: Long,
    val revision: String,
    val deleted: Boolean = false,
    val value: JsonElement = JsonNull,
)

private val revisionOrder = compareBy<SyncRecord>({ it.updatedAt }, { it.deleted }, { it.revision })

fun mergeSyncRecords(local: List<SyncRecord>, remote: List<SyncRecord>): List<SyncRecord> =
    (local + remote).groupingBy { it.key }.reduce { _, current, candidate ->
        if (revisionOrder.compare(candidate, current) > 0) candidate else current
    }.values.sortedBy { it.key }

/** Keep an observed change newer than its own base, even if the device clock moved backwards. */
fun nextSyncRevision(
    key: String,
    previous: SyncRecord?,
    value: JsonElement,
    observedAt: Long,
    revision: () -> String,
): SyncRecord {
    val deleted = value == JsonNull
    if (previous != null && previous.value == value && previous.deleted == deleted) return previous
    return SyncRecord(key, maxOf(observedAt, (previous?.updatedAt ?: -1) + 1), revision(), deleted, value)
}

private val handlePattern = Regex("[a-z0-9_]{3,24}")

fun friendHandle(input: String): String? {
    val handle = input.trim().lowercase().removePrefix("stryde://friend/").removePrefix("@")
    return handle.takeIf(handlePattern::matches)
}
