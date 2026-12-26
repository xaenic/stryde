package com.dailyactive.wear.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.TimeText
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import com.dailyactive.wear.StrydeWearApp
import com.dailyactive.wear.data.WatchHome
import com.dailyactive.wear.data.WearWorkout
import com.dailyactive.wear.data.watchHome
import java.time.Instant
import java.time.ZoneId

private object Routes {
    const val HOME = "home"
    const val TYPES = "types"
    const val WORKOUT = "workout"
    const val SUMMARY = "summary"
}

/**
 * Screens read the app's flows themselves: the nav graph is built once, so values captured when it
 * was built would go stale.
 */
@Composable
fun WearNav(
    app: StrydeWearApp,
    ambient: Boolean,
    ambientTick: Int,
    startRequests: Int,
    withPermissions: (tracksDistance: Boolean, then: () -> Unit) -> Unit,
) {
    val nav = rememberSwipeDismissableNavController()
    val engine = app.workouts
    val start = remember { if (engine.state.value != null) Routes.WORKOUT else Routes.HOME }
    var finished by remember { mutableStateOf<Pair<String, WearWorkout?>?>(null) }

    LaunchedEffect(startRequests) {
        if (startRequests > 0 && engine.state.value == null) nav.navigate(Routes.TYPES) { launchSingleTop = true }
    }

    AppScaffold(timeText = { if (!ambient) TimeText() }) {
        SwipeDismissableNavHost(navController = nav, startDestination = start) {
            composable(Routes.HOME) {
                HomeScreen(rememberHome(app, ambientTick), ambient, onStart = { nav.navigate(Routes.TYPES) })
            }
            composable(Routes.TYPES) {
                val summary by app.store.summary.collectAsStateWithLifecycle()
                TypesScreen(summary?.types?.takeIf { it.isNotEmpty() } ?: fallbackTypes) { type ->
                    withPermissions(type.tracksDistance) {
                        engine.start(type)
                        nav.navigate(Routes.WORKOUT) { popUpTo(Routes.HOME) }
                    }
                }
            }
            composable(Routes.WORKOUT) {
                val live by engine.state.collectAsStateWithLifecycle()
                val summary by app.store.summary.collectAsStateWithLifecycle()
                val current = live
                if (current == null) {
                    // Ended elsewhere (or restored after it ended): nothing to show here.
                    LaunchedEffect(Unit) { if (finished == null) nav.popBackStack(Routes.HOME, inclusive = false) }
                    return@composable
                }
                val color = summary?.types?.firstOrNull { it.id == current.workout.typeId }?.color
                    ?: fallbackTypes.firstOrNull { it.id == current.workout.typeId }?.color
                    ?: 0xC4F24A
                WorkoutScreen(
                    live = current,
                    home = rememberHome(app, ambientTick),
                    useMiles = summary?.useMiles ?: false,
                    ringColor = DA.type(color),
                    ambient = ambient,
                    ambientTick = ambientTick,
                    onPause = { engine.pause() },
                    onResume = { engine.resume() },
                    onFinish = {
                        val name = current.workout.typeName
                        finished = name to engine.finish()
                        nav.navigate(Routes.SUMMARY) { popUpTo(Routes.HOME) }
                    },
                )
            }
            composable(Routes.SUMMARY) {
                val summary by app.store.summary.collectAsStateWithLifecycle()
                val (name, workout) = finished ?: ("" to null)
                // Leaving the summary any way but Discard (Save, a swipe, the activity closing) saves:
                // a recorded workout is never lost by accident.
                DisposableEffect(Unit) {
                    onDispose {
                        finished?.second?.let(app::save)
                        finished = null
                    }
                }
                SummaryScreen(
                    workout = workout,
                    typeName = name,
                    useMiles = summary?.useMiles ?: false,
                    onSave = { nav.popBackStack(Routes.HOME, inclusive = false) },
                    onDiscard = {
                        finished = null
                        nav.popBackStack(Routes.HOME, inclusive = false)
                    },
                )
            }
        }
    }
}

/** Recomputed on each ambient tick too, so a new day resets the ring without the phone. */
@Composable
private fun rememberHome(app: StrydeWearApp, tick: Int): WatchHome {
    val summary by app.store.summary.collectAsStateWithLifecycle()
    val pending by app.store.pending.collectAsStateWithLifecycle()
    return remember(summary, pending, tick) { watchHome(summary, pending, Instant.now(), ZoneId.systemDefault()) }
}
