package com.dailyactive

import com.dailyactive.data.Session
import com.dailyactive.domain.BuiltInTypes
import com.dailyactive.domain.Landmark
import com.dailyactive.domain.PersonaSignals
import com.dailyactive.domain.RecordKind
import com.dailyactive.domain.ReviewDepth
import com.dailyactive.domain.TimeOfDay
import com.dailyactive.domain.compareDistance
import com.dailyactive.domain.homeReviewYear
import com.dailyactive.domain.longestRun
import com.dailyactive.domain.persona
import com.dailyactive.domain.spreadPhotos
import com.dailyactive.domain.topPlaces
import com.dailyactive.domain.travelVerb
import com.dailyactive.domain.yearReview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class YearReviewTest {
    private val zone = ZoneOffset.UTC
    private val types = BuiltInTypes.all.associateBy { it.id }
    private var nextId = 1L

    private fun session(
        date: LocalDate,
        type: String = "jogging",
        minutes: Int = 30,
        km: Double? = null,
        hour: Int = 8,
        place: String = "",
        climb: Double? = null,
    ) = Session(
        id = nextId++, typeId = type, startAt = date.atTime(hour, 0).toInstant(zone).toEpochMilli(),
        epochDay = date.toEpochDay(), durationSec = minutes * 60, distanceM = km?.times(1000), place = place,
        elevationGainM = climb,
    )

    private fun review(sessions: List<Session>, photos: Map<Long, List<String>> = emptyMap(), badges: Map<String, Long> = emptyMap()) =
        yearReview(2027, sessions, types, activeDayMinutes = 20, photosBySession = photos, badgeUnlocks = badges, zone = zone)

    private val jan1 = LocalDate.of(2027, 1, 1)

    @Test fun emptyYearIsEmptyAndHasNoSlidesData() {
        val r = review(listOf(session(LocalDate.of(2026, 12, 31))))
        assertEquals(ReviewDepth.Empty, r.depth)
        assertEquals(0, r.sessionCount)
        assertNull(r.topActivity)
        assertNull(r.longestStreak)
        assertNull(r.distance)
        assertNull(r.busiestMonth)
        assertEquals("fresh_start", r.persona.key)
    }

    @Test fun aFewSessionsIsSparse() {
        val r = review(listOf(session(jan1), session(jan1.plusDays(1))))
        assertEquals(ReviewDepth.Sparse, r.depth)
        assertEquals("rising_star", r.persona.key)
        assertEquals(2, r.longestStreak!!.days)
    }

    @Test fun totalsCountOnlyActiveTypesForDaysHoursAndDistance() {
        val r = review(listOf(
            session(jan1, "jogging", 60, km = 10.0),
            session(jan1.plusDays(3), "motorcycle", 120, km = 150.0),
            session(jan1.plusDays(4), "jogging", 10, km = 2.0), // below the 20-minute active day
        ))
        assertEquals(3, r.sessionCount)
        assertEquals(1, r.activeDays)
        assertEquals(70 * 60, r.activeSeconds)
        assertEquals(190 * 60, r.totalSeconds)
        assertEquals(12_000.0, r.activeMeters, 0.01)
        assertEquals(150_000.0, r.rideMeters, 0.01)
    }

    @Test fun topActivityIsTheOneWithMostTime() {
        val r = review(listOf(
            session(jan1, "jogging", 30), session(jan1.plusDays(1), "jogging", 30), session(jan1.plusDays(2), "hiking", 120),
        ))
        assertEquals("hiking", r.topActivity!!.typeId)
        assertEquals(1, r.topActivity!!.sessions)
        assertEquals(120f / 180f, r.topActivity!!.share, 0.001f)
    }

    @Test fun longestStreakReportsItsDates() {
        val days = setOf(jan1, jan1.plusDays(1), jan1.plusDays(5), jan1.plusDays(6), jan1.plusDays(7))
        val run = longestRun(days)!!
        assertEquals(3, run.days)
        assertEquals(jan1.plusDays(5), run.start)
        assertEquals(jan1.plusDays(7), run.end)
        assertNull(longestRun(emptySet()))
    }

    @Test fun distanceComparesWithTheBiggestLandmarkCovered() {
        val marks = listOf(Landmark("small", 1_000.0), Landmark("big", 10_000.0, "A", "B"))
        val c = compareDistance(25_000.0, marks)!!
        assertEquals("big", c.landmark.label)
        assertEquals(2.5, c.times, 0.001)
        val tiny = compareDistance(500.0, marks)!!
        assertEquals("small", tiny.landmark.label)
        assertEquals(0.5, tiny.times, 0.001)
        assertNull(compareDistance(0.0, marks))
        assertEquals("ran", travelVerb("jogging"))
        assertEquals("walked", travelVerb(null))
    }

    @Test fun busiestMonthAndFavouriteTime() {
        val r = review(listOf(
            session(LocalDate.of(2027, 3, 2), minutes = 40, hour = 6),
            session(LocalDate.of(2027, 3, 9), minutes = 40, hour = 6),
            session(LocalDate.of(2027, 7, 1), minutes = 60, hour = 18),
            session(LocalDate.of(2027, 7, 2), minutes = 10, hour = 6),
        ))
        assertEquals(3, r.busiestMonth!!.month)
        assertEquals(80 * 60, r.busiestMonth!!.seconds)
        assertEquals(12, r.months.size)
        assertEquals(TimeOfDay.Morning, r.favouriteTime)
        assertEquals(6, r.favouriteHour)
        assertEquals(3, r.hourCounts[6])
    }

    @Test fun recordsPickTheBestOfEachKind() {
        val r = review(listOf(
            session(jan1, "jogging", 30, km = 5.0, hour = 5),
            session(jan1, "jogging", 20, km = 3.0, hour = 18),
            session(jan1.plusDays(10), "hiking", 180, km = 14.0, climb = 900.0, hour = 9),
            session(jan1.plusDays(11), "gym", 200, km = 99.0, hour = 12), // gym doesn't track distance
        ))
        val byKind = r.records.associateBy { it.kind }
        assertEquals(200.0 * 60, byKind.getValue(RecordKind.LongestSession).value, 0.1)
        assertEquals(14_000.0, byKind.getValue(RecordKind.Farthest).value, 0.1)
        assertEquals(900.0, byKind.getValue(RecordKind.BiggestClimb).value, 0.1)
        assertEquals(jan1.toEpochDay(), byKind.getValue(RecordKind.BiggestDay).epochDay)
        assertEquals(5.0 * 60, byKind.getValue(RecordKind.EarliestStart).value, 0.1)
    }

    @Test fun placesMergeSpellingsAndRankByVisits() {
        val list = listOf(
            session(jan1, place = "Ridge"), session(jan1, place = " ridge "), session(jan1, place = "Ridge"),
            session(jan1, place = "Park"), session(jan1, place = ""),
        )
        val places = topPlaces(list)
        assertEquals(listOf("Ridge", "Park"), places.map { it.name })
        assertEquals(3, places[0].sessions)
    }

    @Test fun photosAreSpreadAcrossTheYear() {
        val items = (0 until 20).toList()
        assertEquals(listOf(0, 19), spreadPhotos(items, 2))
        assertEquals(9, spreadPhotos(items, 9).size)
        assertEquals(0, spreadPhotos(items, 9).first())
        assertEquals(19, spreadPhotos(items, 9).last())
        assertEquals(listOf(1, 2), spreadPhotos(listOf(1, 2), 9))
    }

    @Test fun photosAndBadgesComeFromTheYearOnly() {
        val a = session(jan1)
        val old = session(LocalDate.of(2026, 6, 1))
        val inYear = jan1.atStartOfDay().toInstant(zone).toEpochMilli()
        val before = LocalDate.of(2026, 5, 1).atStartOfDay().toInstant(zone).toEpochMilli()
        val r = review(
            listOf(a, old),
            photos = mapOf(a.id to listOf("a.jpg"), old.id to listOf("old.jpg")),
            badges = mapOf("first_session" to before, "streak_3" to inYear + 1000, "km_10" to inYear),
        )
        assertEquals(listOf("a.jpg"), r.photos)
        assertEquals(listOf("km_10", "streak_3"), r.badgeIds)
    }

    private val base = PersonaSignals(
        sessions = 50, activeDays = 40, streak = 4, typesUsed = 2, topTypeId = "walking", topShare = 0.5f,
        earlyShare = 0f, nightShare = 0f, weekendShare = 0.3f, rideShare = 0f, activeKm = 100.0, climbM = 0.0,
        averageMinutes = 40.0,
    )

    @Test fun personaIsDeterministicFromStats() {
        assertEquals("early_bird", persona(base.copy(earlyShare = 0.7f)).key)
        assertEquals("night_owl", persona(base.copy(nightShare = 0.6f)).key)
        assertEquals("night_rider", persona(base.copy(nightShare = 0.6f, rideShare = 0.5f)).key)
        assertEquals("trailblazer", persona(base.copy(topTypeId = "hiking", topShare = 0.8f, climbM = 3000.0)).key)
        assertEquals("unbreakable", persona(base.copy(streak = 60)).key)
        assertEquals("explorer", persona(base.copy(typesUsed = 6)).key)
        assertEquals("mover", persona(base).key)
        assertEquals(persona(base.copy(earlyShare = 0.7f)), persona(base.copy(earlyShare = 0.7f)))
    }

    @Test fun fullYearGetsAPersona() {
        val sessions = (0 until 10).map { session(jan1.plusDays(it.toLong()), "hiking", 90, km = 12.0, hour = 6, climb = 600.0) }
        val r = review(sessions)
        assertEquals(ReviewDepth.Full, r.depth)
        assertEquals(10, r.longestStreak!!.days)
        assertTrue(r.persona.key in setOf("trailblazer", "early_bird"))
        assertEquals("hiking", r.distanceTypeId)
    }

    @Test fun homeCardShowsInDecemberAndJanuary() {
        assertEquals(2027, homeReviewYear(LocalDate.of(2027, 12, 1)))
        assertEquals(2027, homeReviewYear(LocalDate.of(2028, 1, 31)))
        assertNull(homeReviewYear(LocalDate.of(2027, 11, 30)))
        assertNull(homeReviewYear(LocalDate.of(2028, 2, 1)))
    }
}
