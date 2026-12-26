package com.dailyactive

import com.dailyactive.domain.SyncRecord
import com.dailyactive.domain.friendHandle
import com.dailyactive.domain.mergeSyncRecords
import com.dailyactive.domain.nextSyncRevision
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncMergeTest {
    private val base = SyncRecord("session/one", 10, "a", value = JsonPrimitive("base"))

    @Test fun newerChangeWinsRegardlessOfPushAndPullOrder() {
        val latest = base.copy(updatedAt = 11, value = JsonPrimitive("edited"))
        assertEquals(listOf(latest), mergeSyncRecords(listOf(base), listOf(latest)))
        assertEquals(listOf(latest), mergeSyncRecords(listOf(latest), listOf(base)))
        assertEquals(listOf(latest), mergeSyncRecords(listOf(latest), listOf(latest)))
    }

    @Test fun deletionWinsTimestampTieAndSurvivesStaleUpload() {
        val deleted = base.copy(revision = "0", deleted = true, value = JsonNull)
        val latest = base.copy(revision = "z")
        assertEquals(listOf(deleted), mergeSyncRecords(listOf(deleted), listOf(latest)))
        assertEquals(listOf(deleted), mergeSyncRecords(listOf(latest), listOf(deleted)))
        assertEquals(listOf(deleted), mergeSyncRecords(listOf(deleted), listOf(latest.copy(updatedAt = 9))))
    }

    @Test fun revisionsBreakTiesDeterministicallyAndDifferentKeysDoNotCollide() {
        val other = base.copy(key = "session/two")
        val edit = base.copy(revision = "b", value = JsonPrimitive("edited"))
        val local = listOf(base, other)
        assertEquals(listOf(edit, other), mergeSyncRecords(local, listOf(edit)))
        assertEquals(listOf(edit, other), mergeSyncRecords(listOf(edit), local))
    }

    @Test fun unchangedCaptureKeepsRevisionAndRegressedClockDoesNotMaskEdits() {
        assertSame(base, nextSyncRevision(base.key, base, base.value, 500) { error("Unchanged") })
        val edit = nextSyncRevision(base.key, base, JsonPrimitive("edit"), 2) { "b" }
        assertEquals(11L, edit.updatedAt)
        assertFalse(edit.deleted)
        val deleted = nextSyncRevision(base.key, edit, JsonNull, 2) { "c" }
        assertTrue(deleted.deleted)
        assertEquals(12L, deleted.updatedAt)
    }

    @Test fun acceptsHandleAndInviteLinkWithoutTreatingArbitraryUrlsAsHandles() {
        assertEquals("trail_42", friendHandle(" @TRAIL_42 "))
        assertEquals("trail_42", friendHandle("stryde://friend/trail_42"))
        assertNull(friendHandle("https://example.com/trail_42"))
        assertNull(friendHandle("stryde://friend/trail_42?admin=true"))
    }
}
