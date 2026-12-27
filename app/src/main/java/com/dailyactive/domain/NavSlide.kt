package com.dailyactive.domain

/** Which way a screen change moves. */
enum class NavSlide { Forward, Back, TabLeft, TabRight }

/**
 * The slide for a change from [fromTab] to [toTab] (tab indexes, -1 for a screen that isn't a tab).
 * Between two tabs the new tab comes from the side it sits on in the bar, whether the change is a
 * navigate or a pop (Back from a tab returns to Today); any other change is forward or back.
 */
fun navSlide(fromTab: Int, toTab: Int, pop: Boolean): NavSlide = when {
    fromTab >= 0 && toTab >= 0 && fromTab != toTab -> if (toTab > fromTab) NavSlide.TabRight else NavSlide.TabLeft
    pop -> NavSlide.Back
    else -> NavSlide.Forward
}
