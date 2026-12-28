package com.dailyactive.domain

/**
 * Which optional cards Today shows, and in what order. The greeting, the streak hero, the start
 * button and recent sessions are always there; everything else lives in a [HomeGroup] and can be
 * reordered inside it or hidden from Settings → Customize Today.
 *
 * Card ids double as the LazyColumn keys on Today, so they're stable: never rename one.
 */
enum class HomeGroup { Shortcuts, Today, Goals, More }

enum class HomeCard(val id: String, val group: HomeGroup) {
    Intervals("intervals", HomeGroup.Shortcuts),
    Quick("quick", HomeGroup.Shortcuts),
    Templates("templates", HomeGroup.Shortcuts),
    Stretch("stretch", HomeGroup.Shortcuts),
    Timeline("today", HomeGroup.Today),
    Steps("steps", HomeGroup.Today),
    Readiness("readiness", HomeGroup.Today),
    Water("water", HomeGroup.Today),
    Sleep("sleep", HomeGroup.Today),
    Plan("plan", HomeGroup.Goals),
    YearReview("year-review", HomeGroup.Goals),
    Year("year", HomeGroup.Goals),
    Level("level", HomeGroup.Goals),
    Challenges("challenges", HomeGroup.Goals),
    Achievements("achievements", HomeGroup.Goals),
    OnThisDay("on-this-day", HomeGroup.More),
    Weight("weight", HomeGroup.More),
    Garage("garage", HomeGroup.More),
    Tip("tip", HomeGroup.More);

    companion object {
        private val byId = entries.associateBy { it.id }
        fun of(id: String): HomeCard? = byId[id]
    }
}

/** [order] holds every card exactly once; [hidden] the ones switched off. */
data class HomeLayout(val order: List<HomeCard> = HomeCard.entries, val hidden: Set<HomeCard> = MinimalHidden) {
    /** Visible cards of [group], in the user's order. */
    fun visible(group: HomeGroup): List<HomeCard> = order.filter { it.group == group && it !in hidden }

    fun inGroup(group: HomeGroup): List<HomeCard> = order.filter { it.group == group }

    fun isShown(card: HomeCard) = card !in hidden

    fun toggle(card: HomeCard, shown: Boolean) = copy(hidden = if (shown) hidden - card else hidden + card)

    /** Swaps [card] with its neighbour inside its group ([by] = -1 up, +1 down); no-op at the ends. */
    fun move(card: HomeCard, by: Int): HomeLayout {
        val group = inGroup(card.group)
        val at = group.indexOf(card)
        val target = at + by
        if (at < 0 || target !in group.indices) return this
        val other = group[target]
        val next = order.toMutableList()
        val i = next.indexOf(card)
        val j = next.indexOf(other)
        next[i] = other
        next[j] = card
        return copy(order = next)
    }

    fun canMove(card: HomeCard, by: Int): Boolean = (inGroup(card.group).indexOf(card) + by) in inGroup(card.group).indices

    /** "id,id,id" and "id,id" for DataStore. */
    fun encodeOrder(): String = order.joinToString(",") { it.id }
    fun encodeHidden(): String = hidden.joinToString(",") { it.id }

    companion object {
        /** Today starts calm: quick log and the year goal. Everything else is one switch away in Customize. */
        val MinimalShown = setOf(HomeCard.Quick, HomeCard.Year)
        val MinimalHidden: Set<HomeCard> = HomeCard.entries.toSet() - MinimalShown
        val Default = HomeLayout()

        /**
         * Reads what DataStore holds. Unknown ids (from a newer or older version) are dropped, and
         * cards missing from the stored order, because they're new, take their default place:
         * right after the card that comes before them by default. Nothing stored means the default.
         */
        fun decode(order: String?, hidden: String?): HomeLayout {
            val stored = order.orEmpty().split(',').mapNotNull { HomeCard.of(it.trim()) }.distinct()
            val merged = stored.toMutableList()
            HomeCard.entries.forEachIndexed { index, card ->
                if (card in merged) return@forEachIndexed
                val before = HomeCard.entries.take(index).lastOrNull { it in merged }
                merged.add(if (before == null) 0 else merged.indexOf(before) + 1, card)
            }
            // Nothing stored yet means the minimal default, not "show everything".
            val off = hidden?.split(',')?.mapNotNull { HomeCard.of(it.trim()) }?.toSet() ?: MinimalHidden
            return HomeLayout(merged, off)
        }
    }
}
