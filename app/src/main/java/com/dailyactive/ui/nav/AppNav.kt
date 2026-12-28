package com.dailyactive.ui.nav

import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.runtime.LaunchedEffect
import com.dailyactive.platform.LocalLogRequest
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import androidx.navigation.navDeepLink
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.platform.LocalContext
import com.dailyactive.platform.tracking.TRACK_LOG_URI
import com.dailyactive.platform.tracking.TRACK_URI
import com.dailyactive.coach.INTERVAL_URI
import com.dailyactive.ui.intervals.IntervalScreen
import com.dailyactive.platform.tracking.Tracking
import com.dailyactive.ui.achievements.AchievementsScreen
import com.dailyactive.ui.celebrate.CelebrationHost
import com.dailyactive.ui.challenges.ChallengesScreen
import com.dailyactive.ui.goals.GoalsScreen
import com.dailyactive.ui.calendar.CalendarScreen
import com.dailyactive.ui.history.HistoryScreen
import com.dailyactive.ui.home.HomeScreen
import com.dailyactive.ui.log.LogSessionScreen
import com.dailyactive.ui.settings.SettingsScreen
import com.dailyactive.ui.stats.StatsScreen
import com.dailyactive.ui.session.SessionDetailScreen
import com.dailyactive.ui.session.SessionSnackbarHost
import com.dailyactive.ui.session.TemplatesScreen
import com.dailyactive.ui.timer.TimerScreen
import com.dailyactive.ui.track.TrackScreen
import com.dailyactive.ui.types.ActivityTypesScreen
import com.dailyactive.ui.types.EditActivityTypeScreen
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.MoveEasing
import com.dailyactive.ui.theme.ms
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.pressClickable
import com.dailyactive.ui.wellness.WeightScreen
import com.dailyactive.ui.wellness.rememberHaptics
import kotlinx.serialization.Serializable
import kotlinx.coroutines.flow.filterNotNull
import kotlin.reflect.KClass

/*
 * Type-safe routes (navigation-compose 2.8+). Tabs push sideways; everything else slides in from
 * the right and back out on Back (NavMotion.kt). To add a screen: add a route here and a composable<Route> entry below.
 */
object Routes {
    @Serializable data object Home
    @Serializable data object History
    @Serializable data object Stats
    @Serializable data object Settings

    /** Create (sessionId = 0) or edit a session. [typeId] preselects a type for quick log. */
    @Serializable data class LogSession(val sessionId: Long = 0, val typeId: String? = null)

    /** One logged session, read-only, with edit / log again / template / delete actions. */
    @Serializable data class SessionDetail(val id: Long)

    /** A new-session form prefilled from a template, or from the stopwatch (start time + duration). */
    @Serializable data class LogPrefill(val templateId: Long = 0, val startAt: Long = 0, val durationSec: Int = 0)

    @Serializable data object Timer
    @Serializable data object Templates
    @Serializable data object ActivityTypes

    /** Edit a type, or create one when [id] is empty. */
    @Serializable data class EditActivityType(val id: String = "")
    @Serializable data object Achievements
    @Serializable data object Challenges

    /** Weekly plan and per-activity goals. */
    @Serializable data object Goals
    @Serializable data class Calendar(val year: Int)
    @Serializable data object Intervals
    @Serializable data class Track(val typeId: String? = null)

    /** Body weight log: trend chart and weigh-ins. */
    @Serializable data object Weight
    @Serializable data class FullRouteMap(val sessionId: Long)
    @Serializable data object RouteHeatmap
    @Serializable data object Trails
    @Serializable data class TrailTrack(val trailId: Long, val typeId: String)
    /** OpenStreetMap trails near the user or a searched place (ui/discover/); [typeId] picks the starting category. */
    @Serializable data class DiscoverTrails(val typeId: String? = null)
    @Serializable data class Cloud(val invite: String? = null)

    /** The Wrapped-style story of one year (ui/review/). */
    @Serializable data class YearReview(val year: Int)
    /** Health Connect: connect, sync status, sources and sharing. */
    @Serializable data object HealthConnect

    /** Garage: vehicles, fuel, maintenance, gear and ride stats. */
    @Serializable data object Garage
    @Serializable data class Vehicle(val id: Long)

    /** Edit a vehicle or gear, or add one when [id] is 0. */
    @Serializable data class EditVehicle(val id: Long = 0)
    @Serializable data class EditGear(val id: Long = 0)

    /** Water goal, history and reminders (ui/recovery/). */
    @Serializable data object Hydration
    @Serializable data object Sleep

    /** Readiness detail: factors and the training load chart. */
    @Serializable data object Recovery

    /** A new-session form dated [epochDay], from a History calendar day (ui/yearcalendar/). */
    @Serializable data class LogOnDate(val epochDay: Long)
    /** All-time personal records by activity type (ui/records/). */
    @Serializable data object Records
    @Serializable data class RouteReplay(val sessionId: Long)

    /** The tracking notification's Discard action: the recording screen with the confirmation open. */
    @Serializable data object TrackDiscard

    /** Plan a route on the map (ui/routes/), or reopen the planned trail [trailId] to adjust it. */
    @Serializable data class PlanRoute(val trailId: Long = 0)
    /** Every session over the same route as [sessionId] (ui/matched/). */
    @Serializable data class Matched(val sessionId: Long)
    /** This year's running totals against last year's, week by week (ui/progress/). */
    @Serializable data object Progress
    /** Segments (ui/segments/): the list, one segment's leaderboard, and picking one from a session's route. */
    @Serializable data object Segments
    @Serializable data class Segment(val id: Long)
    @Serializable data class CreateSegment(val sessionId: Long)
    /** Guided stretching and mobility routines with a timer (ui/stretch/). */
    @Serializable data object Stretch
    /** A GPS session's elevation profile, splits and pace chart (ui/analysis/). */
    @Serializable data class SessionAnalysis(val sessionId: Long)

    /** Settings → Safety: contacts, check-in and emergency info. */
    @Serializable data object Safety
}

private data class Tab(val route: Any, val cls: KClass<*>, @androidx.annotation.StringRes val label: Int, val icon: ImageVector)

private val tabs = listOf(
    Tab(Routes.Home, Routes.Home::class, R.string.tab_today, Icons.Rounded.Home),
    Tab(Routes.History, Routes.History::class, R.string.tab_history, Icons.Rounded.History),
    Tab(Routes.Stats, Routes.Stats::class, R.string.tab_stats, Icons.Rounded.BarChart),
    Tab(Routes.Settings, Routes.Settings::class, R.string.tab_settings, Icons.Rounded.Settings),
)

/** Navigation actions screens may call. Keeps screens free of NavController. */
class Nav(private val controller: NavHostController) {
    fun back() = controller.popBackStack()
    fun logSession(typeId: String? = null) = controller.navigate(Routes.LogSession(typeId = typeId))
    fun editSession(id: Long) = controller.navigate(Routes.LogSession(sessionId = id))
    fun to(route: Any) = controller.navigate(route)
    fun tab(route: Any) = controller.navigate(route) {
        popUpTo(Routes.Home) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }

    fun sessionDetail(id: Long) = controller.navigate(Routes.SessionDetail(id))

    /** Swaps the current screen for another session's detail (after "Log again"). */
    fun replaceSessionDetail(id: Long) {
        controller.popBackStack()
        controller.navigate(Routes.SessionDetail(id))
    }

    fun logFromTemplate(templateId: Long) = controller.navigate(Routes.LogPrefill(templateId = templateId))
    fun timer() = controller.navigate(Routes.Timer) { launchSingleTop = true }

    /** Leaves the stopwatch for a prefilled form, dropping the blank form the timer was opened from. */
    fun finishTimer(startAt: Long, durationSec: Int) {
        val fromBlankForm = controller.previousBackStackEntry?.let {
            it.destination.hasRoute(Routes.LogSession::class) && it.toRoute<Routes.LogSession>().sessionId == 0L
        } == true
        controller.popBackStack()
        if (fromBlankForm) controller.popBackStack()
        controller.navigate(Routes.LogPrefill(startAt = startAt, durationSec = durationSec))
    }

    fun templates() = controller.navigate(Routes.Templates)
    fun activityTypes() = controller.navigate(Routes.ActivityTypes)
    fun editActivityType(id: String = "") = controller.navigate(Routes.EditActivityType(id))
    fun intervals() = controller.navigate(Routes.Intervals) { launchSingleTop = true }
    fun stretch() = controller.navigate(Routes.Stretch) { launchSingleTop = true }
    fun track(typeId: String?) = controller.navigate(Routes.Track(typeId)) { launchSingleTop = true }

    fun finishTracking(id: Long) {
        val entry = controller.currentBackStackEntry
        if (entry?.destination?.hasRoute(Routes.LogSession::class) == true &&
            entry.toRoute<Routes.LogSession>().sessionId == id
        ) return
        if (entry?.destination?.hasRoute(Routes.Track::class) == true) controller.popBackStack()
        if (entry?.destination?.hasRoute(Routes.TrailTrack::class) == true) controller.popBackStack()
        if (entry?.destination?.hasRoute(Routes.TrackDiscard::class) == true) controller.popBackStack()
        editSession(id)
    }
}

@Composable
fun AppNav() {
    val controller = rememberNavController()
    val nav = remember(controller) { Nav(controller) }
    val speed = LocalSpeed.current
    val entry by controller.currentBackStackEntryAsState()
    val destination = entry?.destination
    val onTab = tabs.any { destination?.hasRoute(it.cls) == true }
    val cloud = com.dailyactive.ui.appGraph().cloud
    val googleReturn by cloud.googleReturn.collectAsStateWithLifecycle()
    LaunchedEffect(googleReturn, destination != null) {
        if (googleReturn && destination != null) {
            if (!destination.hasRoute(Routes.Cloud::class)) nav.to(Routes.Cloud())
            cloud.consumeGoogleReturn()
        }
    }
    val logRequest = LocalLogRequest.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val context = LocalContext.current
    LaunchedEffect(lifecycleOwner, destination != null) {
        if (destination != null) lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            Tracking.completed.filterNotNull().collect { id ->
                nav.finishTracking(id)
                Tracking.consumeCompletion(context, id)
            }
        }
    }
    val haptics = rememberHaptics()
    LaunchedEffect(logRequest, destination != null) {
        if (logRequest != null && destination != null) {
            nav.logSession(logRequest.typeId)
            logRequest.consume()
        }
    }

    val motion = remember(speed) {
        NavMotion(speed) { destination -> tabs.indexOfFirst { destination.hasRoute(it.cls) } }
    }

    Box(Modifier.fillMaxSize()) {
        NavHost(
            controller,
            startDestination = Routes.Home,
            enterTransition = motion.enterTransition,
            exitTransition = motion.exitTransition,
            popEnterTransition = motion.popEnterTransition,
            popExitTransition = motion.popExitTransition,
            predictivePopEnterTransition = motion.predictivePopEnterTransition,
            predictivePopExitTransition = motion.predictivePopExitTransition,
        ) {
            composable<Routes.Home> { HomeScreen(nav) }
            composable<Routes.History> { HistoryScreen(nav) }
            composable<Routes.Stats> { StatsScreen(nav) }
            composable<Routes.Settings> { SettingsScreen(nav) }
            composable<Routes.LogSession>(deepLinks = listOf(navDeepLink { uriPattern = "$TRACK_LOG_URI/{sessionId}" })) {
                LogSessionScreen(nav, it.toRoute<Routes.LogSession>())
            }
            composable<Routes.Intervals>(deepLinks = listOf(navDeepLink { uriPattern = INTERVAL_URI })) {
                IntervalScreen(nav)
            }
            composable<Routes.Track>(deepLinks = listOf(navDeepLink { uriPattern = TRACK_URI })) {
                TrackScreen(nav, it.toRoute<Routes.Track>())
            }
            composable<Routes.SessionDetail> { SessionDetailScreen(nav, it.toRoute<Routes.SessionDetail>().id) }
            composable<Routes.LogPrefill> { LogSessionScreen(nav, Routes.LogSession(), prefill = it.toRoute<Routes.LogPrefill>()) }
            composable<Routes.Timer> { TimerScreen(nav) }
            composable<Routes.Stretch> { com.dailyactive.ui.stretch.StretchScreen(nav) }
            composable<Routes.SessionAnalysis> { com.dailyactive.ui.analysis.SessionAnalysisScreen(nav, it.toRoute<Routes.SessionAnalysis>().sessionId) }
            composable<Routes.Templates> { TemplatesScreen(nav) }
            composable<Routes.ActivityTypes> { ActivityTypesScreen(nav) }
            composable<Routes.EditActivityType> { EditActivityTypeScreen(nav, it.toRoute<Routes.EditActivityType>().id) }
            composable<Routes.Achievements> { AchievementsScreen(nav) }
            composable<Routes.Challenges> { ChallengesScreen(nav) }
            composable<Routes.Goals> { GoalsScreen(nav) }
            composable<Routes.Calendar> { CalendarScreen(nav, it.toRoute<Routes.Calendar>().year) }
            composable<Routes.LogOnDate> { com.dailyactive.ui.yearcalendar.LogOnDateScreen(nav, it.toRoute<Routes.LogOnDate>().epochDay) }
            composable<Routes.Weight> { WeightScreen(nav) }
            composable<Routes.FullRouteMap> { com.dailyactive.ui.map.FullRouteMapScreen(nav, it.toRoute<Routes.FullRouteMap>().sessionId) }
            composable<Routes.RouteHeatmap> { com.dailyactive.ui.map.RouteHeatmapScreen(nav) }
            composable<Routes.Trails> { com.dailyactive.ui.trails.TrailsScreen(nav) }
            composable<Routes.DiscoverTrails> { com.dailyactive.ui.discover.DiscoverTrailsScreen(nav, it.toRoute<Routes.DiscoverTrails>().typeId) }
            composable<Routes.TrailTrack> {
                val route = it.toRoute<Routes.TrailTrack>()
                TrackScreen(nav, Routes.Track(route.typeId), route.trailId)
            }
            composable<Routes.Cloud>(deepLinks = listOf(navDeepLink { uriPattern = "stryde://friend/{invite}" })) {
                com.dailyactive.ui.social.SocialScreen(nav, it.toRoute<Routes.Cloud>().invite)
            }
            composable<Routes.YearReview> { com.dailyactive.ui.review.YearReviewScreen(nav, it.toRoute<Routes.YearReview>().year) }
            composable<Routes.HealthConnect> { com.dailyactive.ui.health.HealthConnectScreen(nav) }
            composable<Routes.Garage>(deepLinks = listOf(navDeepLink { uriPattern = com.dailyactive.garage.GARAGE_URI })) {
                com.dailyactive.ui.garage.GarageScreen(nav)
            }
            composable<Routes.Vehicle> { com.dailyactive.ui.garage.VehicleScreen(nav, it.toRoute<Routes.Vehicle>().id) }
            composable<Routes.EditVehicle> { com.dailyactive.ui.garage.EditVehicleScreen(nav, it.toRoute<Routes.EditVehicle>().id) }
            composable<Routes.EditGear> { com.dailyactive.ui.garage.EditGearScreen(nav, it.toRoute<Routes.EditGear>().id) }
            composable<Routes.Hydration> { com.dailyactive.ui.recovery.HydrationScreen(nav) }
            composable<Routes.Sleep> { com.dailyactive.ui.recovery.SleepScreen(nav) }
            composable<Routes.Recovery> { com.dailyactive.ui.recovery.RecoveryScreen(nav) }
            composable<Routes.Records> { com.dailyactive.ui.records.RecordsScreen(nav) }
            composable<Routes.RouteReplay> { com.dailyactive.ui.replay.RouteReplayScreen(nav, it.toRoute<Routes.RouteReplay>().sessionId) }
            composable<Routes.Segments> { com.dailyactive.ui.segments.SegmentsScreen(nav) }
            composable<Routes.Segment> { com.dailyactive.ui.segments.SegmentScreen(nav, it.toRoute<Routes.Segment>().id) }
            composable<Routes.CreateSegment> { com.dailyactive.ui.segments.CreateSegmentScreen(nav, it.toRoute<Routes.CreateSegment>().sessionId) }
            composable<Routes.TrackDiscard>(
                deepLinks = listOf(navDeepLink { uriPattern = com.dailyactive.platform.tracking.TRACK_DISCARD_URI }),
            ) { com.dailyactive.ui.track.TrackDiscardEntry(nav) }
            composable<Routes.PlanRoute> { com.dailyactive.ui.routes.RouteBuilderScreen(nav, it.toRoute<Routes.PlanRoute>().trailId) }
            composable<Routes.Matched> { com.dailyactive.ui.matched.MatchedScreen(nav, it.toRoute<Routes.Matched>().sessionId) }
            composable<Routes.Progress> { com.dailyactive.ui.progress.ProgressScreen(nav) }
            composable<Routes.Safety> { com.dailyactive.ui.safety.SafetyScreen(nav) }
        }

        com.dailyactive.ui.theme.StatusBarScrim(Modifier.align(Alignment.TopCenter))

        AnimatedVisibility(
            visible = onTab,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(tween(speed.ms(320), easing = MoveEasing)) { it },
            exit = slideOutVertically(tween(speed.ms(260), easing = MoveEasing)) { it },
        ) {
            BottomBar(
                selected = tabs.indexOfFirst { destination?.hasRoute(it.cls) == true }.coerceAtLeast(0),
                onSelect = { i ->
                    if (tabs.getOrNull(i)?.cls?.let { destination?.hasRoute(it) } != true) haptics.tick()
                    nav.tab(tabs[i].route)
                },
                onAdd = { haptics.press(); nav.logSession() },
            )
        }

        SessionSnackbarHost(onTab, Modifier.align(Alignment.BottomCenter))
        // Above the tabs and the bar: badge unlocks, week goal, streak milestones, level-ups.
        CelebrationHost()
    }
}

/** Floating pill bar: four tabs around a raised volt "+" button. The highlight slides between tabs. */
@Composable
private fun BottomBar(selected: Int, onSelect: (Int) -> Unit, onAdd: () -> Unit) {
    val speed = LocalSpeed.current
    val slot = 64.dp
    val addSlot = 72.dp
    // Slots: tab0 tab1 [+] tab2 tab3
    val x = slot * selected + (if (selected >= 2) addSlot else 0.dp)
    val highlight by animateDpAsState(x, tween(speed.ms(280).coerceAtLeast(1), easing = MoveEasing), label = "highlight")
    val shape = RoundedCornerShape(32.dp)
    Box(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.shadow(18.dp, shape).clip(shape).background(DA.surface2).border(1.dp, DA.line, shape).padding(6.dp),
        ) {
            Box(Modifier.offset(x = highlight).size(slot, 52.dp).clip(RoundedCornerShape(26.dp)).background(DA.volt.copy(alpha = 0.14f)))
            Row(horizontalArrangement = Arrangement.Start, verticalAlignment = Alignment.CenterVertically) {
                tabs.forEachIndexed { i, tab ->
                    if (i == 2) {
                        Box(Modifier.width(addSlot), contentAlignment = Alignment.Center) {
                            Box(
                                Modifier.pressClickable(onClickLabel = stringResource(R.string.log_activity_shortcut), pressed = 0.88f, onClick = onAdd)
                                    .size(52.dp).clip(CircleShape).background(DA.volt),
                                contentAlignment = Alignment.Center,
                            ) { Icon(Icons.Rounded.Add, stringResource(R.string.log_activity_shortcut), tint = DA.voltInk, modifier = Modifier.size(28.dp)) }
                        }
                    }
                    val active = i == selected
                    Box(
                        Modifier.pressClickable(onClickLabel = stringResource(tab.label), pressed = 0.92f) { onSelect(i) }
                            .size(slot, 52.dp).clip(RoundedCornerShape(26.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                tab.icon, stringResource(tab.label),
                                tint = if (active) DA.volt else DA.muted,
                                modifier = Modifier.size(22.dp).pop(active, active),
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(stringResource(tab.label), style = MaterialTheme.typography.labelSmall, color = if (active) DA.text else DA.muted)
                        }
                    }
                }
            }
        }
    }
}
