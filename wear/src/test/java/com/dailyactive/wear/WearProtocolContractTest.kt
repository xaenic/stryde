package com.dailyactive.wear

import com.dailyactive.wear.data.WatchSummary
import com.dailyactive.wear.data.WearCodec
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** The same fixture is decoded by app/src/test/.../WearProtocolTest: both sides read one format. */
class WearProtocolContractTest {
    private val root = WearCodec.json.parseToJsonElement(
        javaClass.classLoader!!.getResource("wear-contract.json")!!.readText(),
    ).jsonObject

    @Test fun decodesThePhoneSummary() {
        val summary = WearCodec.json.decodeFromJsonElement(WatchSummary.serializer(), root["summary"]!!)
        assertEquals(12, summary.streak)
        assertEquals(18, summary.today.minutes)
        assertEquals(3, summary.week.todayIndex)
        assertEquals(false, summary.types[1].countsAsActive)
        assertEquals(summary, WearCodec.summary(WearCodec.encode(summary)))
    }

    @Test fun workoutRoundTrips() {
        val w = WearCodec.workout(root["workout"].toString())
        assertNotNull(w)
        assertEquals(w, WearCodec.workout(WearCodec.encode(w!!)))
        assertEquals(listOf(w), WearCodec.workoutList(WearCodec.encodeList(listOf(w))))
    }

    @Test fun unreadableValuesAreNull() {
        assertNull(WearCodec.summary("{broken"))
        assertNull(WearCodec.summary(null))
        assertEquals(emptyList<Any>(), WearCodec.workoutList("nope"))
    }
}
