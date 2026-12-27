package com.dailyactive.ui.nav

import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDeepLink
import androidx.navigation.NavDestination
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable as navComposable
import com.dailyactive.domain.NavSlide
import com.dailyactive.domain.navSlide
import com.dailyactive.ui.theme.MoveEasing
import com.dailyactive.ui.theme.appBackground
import com.dailyactive.ui.theme.ms
import kotlin.reflect.KType

/*
 * Screen transitions move, they never fade (see Motion.kt):
 *  - forward: the new screen slides in from the right over the old one, which shifts left a little;
 *  - back: the reverse, and during a predictive back gesture it follows the finger;
 *  - tabs: the two tabs push each other sideways, in the direction of the tab that was tapped.
 * With motion off (speed 0) screens swap at once.
 */
internal class NavMotion(private val speed: Float, private val tabIndex: (NavDestination) -> Int) {
    private fun AnimatedContentTransitionScope<NavBackStackEntry>.slide(pop: Boolean): NavSlide =
        navSlide(tabIndex(initialState.destination), tabIndex(targetState.destination), pop)

    private fun duration(slide: NavSlide) = speed.ms(if (slide == NavSlide.TabLeft || slide == NavSlide.TabRight) 340 else 380)

    private fun enter(slide: NavSlide, easing: Easing): EnterTransition {
        if (speed == 0f) return EnterTransition.None
        val spec = tween<androidx.compose.ui.unit.IntOffset>(duration(slide), easing = easing)
        return when (slide) {
            NavSlide.Forward -> slideInHorizontally(spec) { it }
            NavSlide.Back -> slideInHorizontally(spec) { -it / 4 }
            NavSlide.TabRight -> slideInHorizontally(spec) { it }
            NavSlide.TabLeft -> slideInHorizontally(spec) { -it }
        }
    }

    private fun exit(slide: NavSlide, easing: Easing): ExitTransition {
        if (speed == 0f) return ExitTransition.None
        val spec = tween<androidx.compose.ui.unit.IntOffset>(duration(slide), easing = easing)
        return when (slide) {
            NavSlide.Forward -> slideOutHorizontally(spec) { -it / 4 }
            NavSlide.Back -> slideOutHorizontally(spec) { it }
            NavSlide.TabRight -> slideOutHorizontally(spec) { -it }
            NavSlide.TabLeft -> slideOutHorizontally(spec) { it }
        }
    }

    val enterTransition: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = { enter(slide(pop = false), MoveEasing) }
    val exitTransition: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = { exit(slide(pop = false), MoveEasing) }
    val popEnterTransition: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = { enter(slide(pop = true), MoveEasing) }
    val popExitTransition: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = { exit(slide(pop = true), MoveEasing) }

    // Linear, so the screen tracks the finger 1:1 while the back gesture is being dragged.
    val predictivePopEnterTransition: AnimatedContentTransitionScope<NavBackStackEntry>.(Int) -> EnterTransition = { enter(slide(pop = true), LinearEasing) }
    val predictivePopExitTransition: AnimatedContentTransitionScope<NavBackStackEntry>.(Int) -> ExitTransition = { exit(slide(pop = true), LinearEasing) }
}

/**
 * Every destination draws the app background, so a screen sliding over another covers it fully
 * instead of showing both at once. Shadows navigation-compose's `composable` for AppNav.kt.
 */
internal inline fun <reified T : Any> NavGraphBuilder.composable(
    typeMap: Map<KType, @JvmSuppressWildcards NavType<*>> = emptyMap(),
    deepLinks: List<NavDeepLink> = emptyList(),
    noinline content: @Composable AnimatedContentScope.(NavBackStackEntry) -> Unit,
) {
    navComposable<T>(typeMap = typeMap, deepLinks = deepLinks) { entry ->
        Box(Modifier.fillMaxSize().appBackground()) { content(entry) }
    }
}
