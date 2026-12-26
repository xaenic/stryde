package com.dailyactive

import androidx.test.core.app.ApplicationProvider
import com.dailyactive.cloud.BackedSession
import com.dailyactive.cloud.CloudLocal
import com.dailyactive.cloud.cloudJson
import com.dailyactive.data.Session
import com.dailyactive.domain.SyncRecord
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.encodeToJsonElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CloudLocalTest {
    @Test fun remoteSessionsUseLocalIdsAndTombstonesKeepUnrelatedHistory() = runBlocking {
        val graph = ApplicationProvider.getApplicationContext<DailyActiveApp>().graph
        val local = CloudLocal(graph)
        val account = "cloud-local-test"
        val id = graph.db.sessions().upsert(Session(
            typeId = "hiking", startAt = 100, epochDay = 0, durationSec = 120, createdAt = 100, updatedAt = 101,
        ))
        val captured = local.collect(account).first { it.key.startsWith("session/") }
        val anotherDevice = Session(
            id = id, typeId = "hiking", startAt = 200, epochDay = 0, durationSec = 300, createdAt = 200, updatedAt = 201,
        )
        val remote = SyncRecord(
            "session/remote", 201, "00000000-0000-4000-8000-000000000001",
            value = cloudJson.encodeToJsonElement(BackedSession(anotherDevice.copy(id = 0), shared = false, active = true)),
        )
        assertTrue(local.apply(account, listOf(remote)))
        val restored = graph.sessions.all.first().single { it.session.createdAt == 200L }.session
        assertFalse(restored.id == id)
        assertEquals(0L, graph.db.goals().mark(com.dailyactive.cloud.privacyKey(restored)))
        assertTrue(local.apply(account, listOf(remote.copy(updatedAt = 500, deleted = true, value = JsonNull))))
        assertTrue(local.apply(account, listOf(remote)))
        assertEquals(listOf(id), graph.sessions.all.first().map { it.session.id })
        assertFalse(local.collect(account).single { it.key == captured.key }.deleted)
        assertTrue(local.collect(account).single { it.key == remote.key }.deleted)
    }

    @Test fun remoteSettingUpdatesOneFieldAndPreservesDeviceOnboarding() = runBlocking {
        val graph = ApplicationProvider.getApplicationContext<DailyActiveApp>().graph
        val local = CloudLocal(graph)
        graph.settings.update { it.copy(onboardingDone = true, name = "Local") }
        val remote = SyncRecord("setting/weeklyGoalDays", 50, "00000000-0000-4000-8000-000000000001", value = JsonPrimitive(5))
        assertTrue(local.apply("cloud-settings-test", listOf(remote)))
        val settings = graph.settings.settings.first()
        assertEquals(5, settings.weeklyGoalDays)
        assertEquals("Local", settings.name)
        assertTrue(settings.onboardingDone)
    }
}
