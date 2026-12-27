package com.dailyactive

import com.dailyactive.domain.EffortDistance
import com.dailyactive.domain.GeoLeg
import com.dailyactive.domain.Medal
import com.dailyactive.domain.TrackEfforts
import com.dailyactive.domain.bestEffortsApply
import com.dailyactive.domain.rankBestEfforts
import com.dailyactive.domain.trackEfforts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BestEffortsTest {
    /** A steady track: [km] kilometres at [secPerKm], in 100 m legs. */
    private fun steady(km: Double, secPerKm: Double) = List((km * 10).toInt()) { GeoLeg(100.0, secPerKm / 10) }

    private fun efforts(id: Long, start: Long, vararg times: Pair<EffortDistance, Double>) = TrackEfforts(id, start, times.toMap())

    @Test fun timesEveryDistanceTheTrackCovers() {
        val e = trackEfforts(1, 0, steady(5.0, 300.0))
        assertEquals(120.0, e.seconds[EffortDistance.M400]!!, 1e-6)
        assertEquals(300.0, e.seconds[EffortDistance.K1]!!, 1e-6)
        assertEquals(300.0 * 1.609344, e.seconds[EffortDistance.Mile]!!, 1e-6)
        assertEquals(1500.0, e.seconds[EffortDistance.K5]!!, 1e-6)
        assertNull("a 5 km track has no 10K", e.seconds[EffortDistance.K10])
        assertNull(e.seconds[EffortDistance.Marathon])
    }

    @Test fun findsTheFastestStretchInsideTheSession() {
        // Slow km, fast km, slow km: the best 1K is the fast one, the best 400 m inside it.
        val legs = steady(1.0, 400.0) + steady(1.0, 250.0) + steady(1.0, 400.0)
        val e = trackEfforts(1, 0, legs)
        assertEquals(250.0, e.seconds[EffortDistance.K1]!!, 1e-6)
        assertEquals(100.0, e.seconds[EffortDistance.M400]!!, 1e-6)
    }

    @Test fun shortOrEmptyTracksHaveNoEfforts() {
        assertTrue(trackEfforts(1, 0, emptyList()).seconds.isEmpty())
        assertTrue(trackEfforts(1, 0, steady(0.3, 300.0)).seconds.isEmpty())
        // Pauses (no distance) add no time.
        val paused = steady(0.5, 300.0) + GeoLeg(0.0, 600.0)
        assertEquals(120.0, trackEfforts(1, 0, paused).seconds[EffortDistance.M400]!!, 1e-6)
    }

    @Test fun ranksAgainstEarlierSessionsOnly() {
        val current = efforts(3, 3_000, EffortDistance.K1 to 280.0)
        val others = listOf(
            efforts(1, 1_000, EffortDistance.K1 to 300.0),
            efforts(2, 2_000, EffortDistance.K1 to 290.0),
            // Later, and faster: it didn't exist yet when this session was run.
            efforts(4, 4_000, EffortDistance.K1 to 200.0),
        )
        val ranked = rankBestEfforts(current, others).single()
        assertEquals(1, ranked.rank)
        assertEquals(3, ranked.of)
        assertEquals(Medal.Gold, ranked.medal)
    }

    @Test fun medalsGoToTheTopThreeThenAQuietRank() {
        val others = listOf(200.0, 210.0, 220.0, 230.0).mapIndexed { i, t -> efforts(i + 1L, i * 1000L, EffortDistance.K1 to t) }
        fun rankOf(time: Double) = rankBestEfforts(efforts(99, 99_000, EffortDistance.K1 to time), others).single()
        assertEquals(Medal.Gold, rankOf(190.0).medal)
        assertEquals(Medal.Silver, rankOf(205.0).medal)
        assertEquals(Medal.Bronze, rankOf(215.0).medal)
        val fourth = rankOf(225.0)
        assertEquals(4, fourth.rank)
        assertEquals(5, fourth.of)
        assertNull(fourth.medal)
    }

    @Test fun aTieGoesToTheEarlierSession() {
        val earlier = efforts(1, 1_000, EffortDistance.K5 to 1500.0)
        val later = efforts(2, 2_000, EffortDistance.K5 to 1500.0)
        assertEquals(2, rankBestEfforts(later, listOf(earlier)).single().rank)
        assertEquals(1, rankBestEfforts(earlier, listOf(later)).single().rank)
        // Same start: the lower id was saved first.
        val twin = efforts(5, 2_000, EffortDistance.K5 to 1500.0)
        assertEquals(2, rankBestEfforts(twin, listOf(later)).single().rank)
        assertEquals(1, rankBestEfforts(later, listOf(twin)).single().rank)
    }

    @Test fun sessionsShorterThanADistanceDontCountForIt() {
        val current = efforts(3, 3_000, EffortDistance.K1 to 300.0, EffortDistance.K5 to 1600.0)
        val shortRun = efforts(1, 1_000, EffortDistance.K1 to 250.0) // no 5K in it
        val ranked = rankBestEfforts(current, listOf(shortRun)).associateBy { it.distance }
        assertEquals(2, ranked.getValue(EffortDistance.K1).rank)
        assertEquals(Medal.Silver, ranked.getValue(EffortDistance.K1).medal)
        val fiveK = ranked.getValue(EffortDistance.K5)
        assertEquals(1, fiveK.rank)
        assertEquals(1, fiveK.of)
        assertNull("a first effort at a distance has nothing to beat", fiveK.medal)
        // Distances the current session doesn't cover aren't listed at all.
        assertFalse(EffortDistance.K10 in ranked)
    }

    @Test fun theSessionItselfIsNotItsOwnRival() {
        val current = efforts(1, 1_000, EffortDistance.K1 to 300.0)
        val ranked = rankBestEfforts(current, listOf(current)).single()
        assertEquals(1, ranked.of)
    }

    @Test fun paceIsPerKmOrPerMile() {
        val r = rankBestEfforts(efforts(1, 0, EffortDistance.K5 to 1500.0), emptyList()).single()
        assertEquals(300.0, r.pace(miles = false), 1e-6)
        assertEquals(300.0 * 1.609344, r.pace(miles = true), 1e-3)
    }

    @Test fun ridesHaveNoBestEfforts() {
        assertTrue(bestEffortsApply("jogging", countsAsActive = true, tracksDistance = true))
        assertTrue(bestEffortsApply("hiking", countsAsActive = true, tracksDistance = true))
        assertFalse(bestEffortsApply("cycling", countsAsActive = true, tracksDistance = true))
        assertFalse(bestEffortsApply("motorcycle", countsAsActive = false, tracksDistance = true))
        assertFalse(bestEffortsApply("gym", countsAsActive = true, tracksDistance = false))
    }
}
