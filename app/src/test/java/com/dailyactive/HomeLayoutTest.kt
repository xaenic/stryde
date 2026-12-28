package com.dailyactive

import com.dailyactive.domain.HomeCard
import com.dailyactive.domain.HomeGroup
import com.dailyactive.domain.HomeLayout
import com.dailyactive.domain.NavSlide
import com.dailyactive.domain.navSlide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLayoutTest {
    @Test fun nothingStoredStartsMinimalInTheDefaultOrder() {
        val layout = HomeLayout.decode(null, null)
        assertEquals(HomeCard.entries, layout.order)
        // Only quick log and the year goal; every other card is switched off but keeps its place.
        assertEquals(HomeCard.entries.filter { it !in setOf(HomeCard.Quick, HomeCard.Year) }.toSet(), layout.hidden)
        assertEquals(listOf(HomeCard.Quick), layout.visible(HomeGroup.Shortcuts))
        assertEquals(listOf(HomeCard.Year), layout.visible(HomeGroup.Goals))
        assertTrue(layout.visible(HomeGroup.Today).isEmpty())
        assertEquals(HomeLayout.Default, HomeLayout.decode("", null))
        // Saved with nothing hidden means everything shows.
        assertTrue(HomeLayout.decode("", "").hidden.isEmpty())
    }

    @Test fun encodeAndDecodeRoundTrip() {
        val layout = HomeLayout(hidden = emptySet()).move(HomeCard.Sleep, -1).toggle(HomeCard.Tip, shown = false).toggle(HomeCard.Garage, shown = false)
        val back = HomeLayout.decode(layout.encodeOrder(), layout.encodeHidden())
        assertEquals(layout, back)
        assertEquals(setOf(HomeCard.Tip, HomeCard.Garage), back.hidden)
    }

    @Test fun movingSwapsNeighboursInsideTheGroupOnly() {
        val moved = HomeLayout.Default.move(HomeCard.Steps, -1)
        assertEquals(listOf(HomeCard.Steps, HomeCard.Timeline, HomeCard.Readiness, HomeCard.Water, HomeCard.Sleep), moved.inGroup(HomeGroup.Today))
        // Other groups don't move.
        assertEquals(HomeLayout.Default.inGroup(HomeGroup.Goals), moved.inGroup(HomeGroup.Goals))
        // The first card of a group can't go up into the group above, nor the last one down.
        val first = HomeLayout.Default.inGroup(HomeGroup.Today).first()
        assertFalse(HomeLayout.Default.canMove(first, -1))
        assertEquals(HomeLayout.Default, HomeLayout.Default.move(first, -1))
        val last = HomeLayout.Default.inGroup(HomeGroup.More).last()
        assertFalse(HomeLayout.Default.canMove(last, 1))
        assertEquals(HomeLayout.Default, HomeLayout.Default.move(last, 1))
        assertTrue(HomeLayout.Default.canMove(HomeCard.Steps, 1))
    }

    @Test fun hiddenCardsLeaveTheGroupAndComeBack() {
        val all = HomeLayout(hidden = emptySet())
        val hidden = all.toggle(HomeCard.Water, shown = false)
        assertFalse(HomeCard.Water in hidden.visible(HomeGroup.Today))
        assertFalse(hidden.isShown(HomeCard.Water))
        // Hidden cards still keep their place in the sheet.
        assertTrue(HomeCard.Water in hidden.inGroup(HomeGroup.Today))
        assertEquals(all, hidden.toggle(HomeCard.Water, shown = true))
    }

    @Test fun unknownIdsAreDroppedAndNewCardsTakeTheirDefaultPlace() {
        // An older version stored fewer cards (no "sleep", no "water") plus one that no longer exists.
        val stored = "steps,today,gone-card,readiness,intervals,quick"
        val layout = HomeLayout.decode(stored, "tip,gone-card")
        assertEquals(HomeCard.entries.size, layout.order.size)
        assertEquals(HomeCard.entries.toSet(), layout.order.toSet())
        assertEquals(setOf(HomeCard.Tip), layout.hidden)
        // The user's order holds; the new cards slot in after their default predecessor.
        assertEquals(listOf(HomeCard.Steps, HomeCard.Timeline, HomeCard.Readiness, HomeCard.Water, HomeCard.Sleep), layout.inGroup(HomeGroup.Today))
        assertEquals(listOf(HomeCard.Intervals, HomeCard.Quick, HomeCard.Templates, HomeCard.Stretch), layout.inGroup(HomeGroup.Shortcuts))
        // Duplicates and spaces don't break anything.
        assertEquals(HomeLayout.Default, HomeLayout.decode(" intervals ,intervals", null))
    }

    @Test fun cardIdsAreUniqueAndStable() {
        assertEquals(HomeCard.entries.size, HomeCard.entries.map { it.id }.toSet().size)
        // These ids are LazyColumn keys that tests and saved layouts rely on.
        assertEquals("readiness", HomeCard.Readiness.id)
        assertEquals("garage", HomeCard.Garage.id)
        assertEquals("intervals", HomeCard.Intervals.id)
        assertEquals(HomeCard.Water, HomeCard.of("water"))
    }

    @Test fun tabsSlideTowardTheTabThatWasTapped() {
        assertEquals(NavSlide.TabRight, navSlide(0, 2, pop = false))
        assertEquals(NavSlide.TabLeft, navSlide(3, 1, pop = false))
        // Back from a tab to Today is a pop, but still a sideways tab move.
        assertEquals(NavSlide.TabLeft, navSlide(1, 0, pop = true))
        assertEquals(NavSlide.Forward, navSlide(0, -1, pop = false))
        assertEquals(NavSlide.Back, navSlide(-1, 2, pop = true))
        assertEquals(NavSlide.Forward, navSlide(-1, -1, pop = false))
        assertEquals(NavSlide.Back, navSlide(-1, -1, pop = true))
    }
}
