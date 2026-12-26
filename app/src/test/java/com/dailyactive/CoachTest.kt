package com.dailyactive

import com.dailyactive.domain.PaceAlerts
import com.dailyactive.domain.PaceBand
import com.dailyactive.domain.PaceTarget
import com.dailyactive.domain.SplitCoach
import com.dailyactive.domain.TrackStats
import com.dailyactive.domain.coachUnitMeters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class CoachTest {
    @Test fun distanceSplitsKeepOvershootAndComparePaces() {
        val coach = SplitCoach(1000.0, 5)
        assertNull(coach.update(TrackStats(elapsedMs = 299_000, movingSeconds = 299.0, meters = 990.0), false))
        val first = coach.update(TrackStats(elapsedMs = 301_000, movingSeconds = 301.0, meters = 1010.0), false)!!
        assertEquals(1000.0, first.totals.meters, 0.0)
        assertEquals(300_000L, first.totals.elapsedMs)
        assertNull(first.paceChangeSeconds)
        val next = coach.update(TrackStats(elapsedMs = 601_000, movingSeconds = 601.0, meters = 2010.0), false)!!
        assertEquals(2000.0, next.totals.meters, 0.0)
        assertEquals(598_000L, next.totals.elapsedMs)
        assertEquals(-2.0, next.paceChangeSeconds!!, 0.01)
        assertNull(coach.update(next.totals, false))
    }

    @Test fun timeSplitsCanOccurWithoutGpsDistance() {
        val coach = SplitCoach(null, 3)
        assertNull(coach.update(TrackStats(elapsedMs = 179_999), true))
        val split = coach.update(TrackStats(elapsedMs = 180_000), true)!!
        assertEquals(180_000L, split.totals.elapsedMs)
        assertNull(split.paceChangeSeconds)
        assertNull(coach.update(TrackStats(elapsedMs = 180_000), true))
    }

    @Test fun mileSplitsUseTheSameBoundaryAsThePaceTarget() {
        val mile = coachUnitMeters(true)
        val coach = SplitCoach(mile, 5)
        assertNull(coach.update(TrackStats(elapsedMs = 599_000, meters = 1600.0), true))
        assertNotNull(coach.update(TrackStats(elapsedMs = 600_000, meters = mile), true))
        val target = PaceTarget(600, miles = true)
        assertEquals(PaceBand.ON_TARGET, target.band(mile / 600))
        assertEquals(PaceBand.FAST, target.band(mile / 580))
        assertEquals(PaceBand.SLOW, target.band(mile / 620))
        assertEquals(PaceBand.WAITING, target.band(Double.NaN))
        assertEquals(PaceBand.WAITING, target.band(0.0))
    }

    @Test fun alertsRequireSustainedPaceAndShareCooldown() {
        val alerts = PaceAlerts()
        assertNull(alerts.update(PaceBand.FAST, 0))
        assertNull(alerts.update(PaceBand.WAITING, 7_900))
        assertNull(alerts.update(PaceBand.FAST, 8_000))
        assertNull(alerts.update(PaceBand.FAST, 15_999))
        assertEquals(PaceBand.FAST, alerts.update(PaceBand.FAST, 16_000))
        assertNull(alerts.update(PaceBand.SLOW, 17_000))
        assertNull(alerts.update(PaceBand.SLOW, 45_999))
        assertEquals(PaceBand.SLOW, alerts.update(PaceBand.SLOW, 46_000))
    }
}
