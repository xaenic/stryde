package com.dailyactive.ui.track

import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.border
import com.dailyactive.ui.theme.pressClickable
import com.dailyactive.ui.components.tint
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.coach.LivePaceBand
import com.dailyactive.coach.PaceTargetCard
import com.dailyactive.coach.StartCountdown
import com.dailyactive.coach.parseTarget
import com.dailyactive.coach.rememberCoachStore
import com.dailyactive.domain.MAX_TRACK_ACCURACY_METERS
import com.dailyactive.domain.formatDistance
import com.dailyactive.domain.formatElevation
import com.dailyactive.platform.tracking.LiveTrack
import com.dailyactive.platform.tracking.Tracking
import com.dailyactive.platform.tracking.trackingClock
import com.dailyactive.platform.tracking.trackingRate
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.StatTile
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.nav.Routes
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.MoveEasing
import com.dailyactive.ui.theme.ms
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideIn
import com.dailyactive.ui.theme.slideUp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import com.dailyactive.ui.map.LiveRouteMap
import com.dailyactive.ui.map.observeTrail
import com.dailyactive.ui.map.trailGuide

@Composable
fun StartTrackingButton(nav: Nav, typeId: String? = null, inHeader: Boolean = false) {
    val live by Tracking.live.collectAsStateWithLifecycle()
    val label = if (live != null) stringResource(R.string.track_view_tracking) else stringResource(R.string.track_start_tracking)
    val open = { nav.track(typeId) }
    if (inHeader) {
        TextButton(open) { Text(label) }
    } else {
        DACard(Modifier.fillMaxWidth().scaleUp("start-tracking"), onClick = open) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Rounded.MyLocation, contentDescription = null, tint = DA.volt)
                Column {
                    Text(label, style = MaterialTheme.typography.titleMedium)
                    live?.let { Text(it.name, style = MaterialTheme.typography.bodySmall, color = DA.text2) }
                }
            }
        }
    }
}

@Composable
fun TrackScreen(nav: Nav, route: Routes.Track) = TrackScreen(nav, route, null)

@Composable
fun TrackScreen(nav: Nav, route: Routes.Track, trailId: Long?) {
    val context = LocalContext.current
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    val live by Tracking.live.collectAsStateWithLifecycle()
    val error by Tracking.error.collectAsStateWithLifecycle()
    val types = overview.types.filter { it.tracksDistance && (it.enabled || it.id == route.typeId) }
    var chosen by rememberSaveable(route.typeId) { mutableStateOf(route.typeId) }
    var autoPause by rememberSaveable { mutableStateOf(true) }
    var backBy by rememberSaveable { mutableStateOf<Int?>(null) }
    val type = types.firstOrNull { it.id == chosen } ?: types.firstOrNull()
    val track = live
    val miles = overview.settings.useMiles
    val trail = observeTrail(track?.trailId ?: trailId)
    val guide = trailGuide(trail, track)
    // The map is the main recording view, as in Strava; "Stats" is the full-screen numbers view.
    var showMap by rememberSaveable { mutableStateOf(true) }
    val coachStore = rememberCoachStore()
    val coachSettings by coachStore.preferences.collectAsStateWithLifecycle(initialValue = null)
    var countdown by rememberSaveable { mutableStateOf(false) }
    var targetEnabled by rememberSaveable { mutableStateOf(false) }
    var targetText by rememberSaveable(miles) { mutableStateOf(if (miles) "9:40" else "6:00") }
    val offersPace = type != null && type.id !in setOf("motorcycle", "cycling")
    val target = if (offersPace && targetEnabled) parseTarget(targetText, miles) else null
    fun start() {
        type?.let {
            com.dailyactive.ui.ghost.GhostRace.arm(context)
            Tracking.start(context, it.id, it.name, autoPause, miles, trailId = trail?.id, target = target)
            com.dailyactive.safety.SafetyCheckIn.arm(context, backBy?.let { minute -> com.dailyactive.domain.timeOfMinute(minute) })
        }
    }

    DiscardRecordingHost(nav, track)
    if (track != null && showMap) {
        LiveRecordingScreen(nav, track, guide, miles, onShowStats = { showMap = false })
        return
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton({ nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back)) }
            Text(track?.name ?: stringResource(R.string.track_gps_tracking), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            if (track == null && trailId == null) {
                TextButton({ nav.to(Routes.Trails) }) { Text(stringResource(R.string.track_trails)) }
            }
        }
        LazyColumn(
            Modifier.weight(1f).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (track != null) item("motion-offer") { MotionOffer(track) }
            if (track == null) {
                if (trail != null) item("trail-preview") { LiveRouteMap(null, guide, miles) }
                item("type") {
                    Column(Modifier.slideUp("track-type")) {
                        Text(stringResource(R.string.track_activity_eyebrow), style = Eyebrow)
                        if (types.isEmpty()) {
                            Text(stringResource(R.string.track_no_distance_types), color = DA.text2)
                        } else {
                            Spacer(Modifier.height(8.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(types, key = { it.id }) { option ->
                                    TypeOption(option, option.id == type?.id, Modifier.slideIn(option.id)) { chosen = option.id }
                                }
                            }
                        }
                    }
                }
                // Start sits right under the activity; everything optional folds away below it.
                item("permissions") {
                    TrackPermissions(
                        enabled = type != null && coachSettings != null && (!offersPace || !targetEnabled || target != null),
                    ) {
                        if (coachSettings?.countdown == true) countdown = true else start()
                    }
                }
                item("options") {
                    StartOptions(
                        summary = listOfNotNull(
                            stringResource(if (autoPause) R.string.track_options_auto_pause_on else R.string.track_options_auto_pause_off),
                            if (offersPace && targetEnabled) stringResource(R.string.track_options_pace, targetText) else null,
                            com.dailyactive.ui.ghost.ghostOptionsSummary(),
                            backBy?.let { stringResource(R.string.safety_options_back_by, com.dailyactive.ui.safety.backByLabel(it)) },
                        ).joinToString(" · "),
                    ) {
                        AutoPauseCard(autoPause, true) { autoPause = !autoPause }
                        com.dailyactive.ui.garage.TrackGaragePicker(type?.id)
                        if (offersPace) PaceTargetCard(targetEnabled, targetText, miles, { targetEnabled = it }, { targetText = it.take(5) })
                        com.dailyactive.ui.ghost.GhostStartOption(type?.id)
                        com.dailyactive.ui.safety.BackByOption(backBy) { backBy = it }
                    }
                }
                error?.let { item("startup-error") { Text(it, color = DA.bad) } }
            } else {
                item("mode") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(!showMap, { showMap = false }, { Text(stringResource(R.string.tab_stats)) }, Modifier.pop(!showMap))
                        FilterChip(showMap, { showMap = true }, { Text(stringResource(R.string.track_live_map)) }, Modifier.pop(showMap))
                    }
                }
                item("timer") { ActivityDial(track, miles) }
                item("stats") { TrackTiles(track, miles) }
                item("ghost") { com.dailyactive.ui.ghost.GhostPill() }
                if (track.targetPace != null) item("pace-band") { LivePaceBand(track) }
                item("auto-pause") {
                    AutoPauseCard(track.autoPause, !track.saving) { Tracking.toggleAutoPause(context) }
                }
                track.error?.let { item("recording-error") { Text(it, color = DA.bad) } }
                item("actions") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            { Tracking.togglePause(context) }, Modifier.weight(1f).height(58.dp),
                            enabled = !track.saving,
                        ) { Text(if (track.paused || track.stats.autoPaused) stringResource(R.string.action_resume) else stringResource(R.string.action_pause)) }
                        HoldStopButton(Modifier.weight(1f), !track.saving) { Tracking.stop(context) }
                    }
                }
                item("discard") { DiscardRecordingButton(track) }
            }
            item("bottom") { Spacer(Modifier.height(12.dp)) }
        }
    }
    if (countdown && track == null) {
        StartCountdown(cancel = { countdown = false }, start = { countdown = false; start() })
    }
}

@Composable
internal fun AutoPauseCard(checked: Boolean, enabled: Boolean, toggle: () -> Unit) {
    DACard(Modifier.fillMaxWidth().scaleUp("track-auto-pause")) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.track_auto_pause), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.track_auto_pause_body), style = MaterialTheme.typography.bodySmall, color = DA.text2)
            }
            Switch(checked, onCheckedChange = { toggle() }, enabled = enabled, modifier = Modifier.pop(checked), colors = com.dailyactive.ui.theme.daSwitchColors())
        }
    }
}

@Composable
private fun ActivityDial(track: LiveTrack, miles: Boolean) {
    val stats = track.stats
    val active = !track.paused && !stats.autoPaused && !track.saving
    val speed = LocalSpeed.current
    val rotation = if (active && speed > 0f) {
        val infinite = rememberInfiniteTransition(label = "tracking dial")
        infinite.animateFloat(
            0f, 360f, infiniteRepeatable(tween(speed.ms(7000).coerceAtLeast(1), easing = LinearEasing)),
            label = "tracking dial rotation",
        )
    } else null
    val state = when {
        track.saving -> "SAVING"
        track.paused -> "PAUSED"
        stats.autoPaused -> stringResource(R.string.track_auto_paused)
        else -> "RECORDING"
    }
    val tint = if (active) DA.volt else DA.sunrise
    DACard(Modifier.fillMaxWidth().scaleUp("track-dial")) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            GpsAccuracy(track)
            Spacer(Modifier.height(12.dp))
            Box(Modifier.size(232.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize().padding(6.dp)) {
                    val stroke = Stroke(7.dp.toPx(), cap = StrokeCap.Round)
                    drawArc(DA.surface3, 0f, 360f, false, style = stroke)
                    drawArc(tint, (rotation?.value ?: 0f) - 90f, if (active) 255f else 82f, false, style = stroke)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(state, style = Eyebrow, color = tint)
                    Text(trackingClock(stats.elapsedMs), style = MaterialTheme.typography.displaySmall)
                    Text(formatDistance(stats.meters, miles), color = DA.text2, style = MaterialTheme.typography.titleLarge)
                }
            }
        }
    }
}

@Composable
internal fun GpsAccuracy(track: LiveTrack) {
    val accuracy = track.accuracy
    val speed = LocalSpeed.current
    val tint = if (accuracy != null && accuracy <= MAX_TRACK_ACCURACY_METERS) DA.good else DA.sunrise
    val strength = if (!track.paused && !track.saving && speed > 0f) {
        val infinite = rememberInfiniteTransition(label = stringResource(R.string.track_gps_accuracy))
        infinite.animateFloat(
            0.35f, 1f, infiniteRepeatable(tween(speed.ms(850).coerceAtLeast(1)), RepeatMode.Reverse),
            label = stringResource(R.string.track_gps_pulse),
        )
    } else null
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(9.dp).graphicsLayer { alpha = strength?.value ?: 1f }.background(tint, CircleShape))
        val label = when {
            accuracy == null -> stringResource(R.string.track_searching_for_gps)
            accuracy > MAX_TRACK_ACCURACY_METERS -> stringResource(R.string.track_weak_gps, accuracy.roundToInt())
            else -> stringResource(R.string.track_gps_accuracy_value, accuracy.roundToInt())
        }
        Text(label, style = MaterialTheme.typography.labelMedium, color = DA.text2)
    }
}

@Composable
private fun TrackTiles(track: LiveTrack, miles: Boolean) {
    val stats = track.stats
    val ride = track.typeId in setOf("motorcycle", "cycling")
    val rate = if (ride) "speed" else "pace"
    Column(Modifier.fillMaxWidth().slideUp("track-stats"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile(trackingRate(stats.currentSpeed, miles, ride), stringResource(R.string.track_current, rate), Modifier.weight(1f), DA.sky)
            StatTile(trackingRate(stats.averageSpeed, miles, ride), stringResource(R.string.track_average, rate), Modifier.weight(1f), DA.volt)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile(trackingClock((stats.movingSeconds * 1000).toLong()), stringResource(R.string.track_moving_time), Modifier.weight(1f))
            StatTile(stats.elevationGain?.let { formatElevation(it, miles) } ?: "—", stringResource(R.string.track_elevation_gain), Modifier.weight(1f), DA.good)
        }
    }
}

private const val STOP_HOLD_MS = 1200

@Composable
internal fun HoldStopButton(modifier: Modifier, enabled: Boolean, label: String? = null, stop: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val progress = remember { Animatable(0f) }
    val currentStop by rememberUpdatedState(stop)
    val speed = LocalSpeed.current
    var confirm by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(pressed, enabled, speed) {
        progress.snapTo(0f)
        if (pressed && enabled) {
            if (speed > 0f) launch {
                // The arc tracks the actual hold threshold regardless of decorative motion speed.
                progress.animateTo(1f, tween(STOP_HOLD_MS, easing = LinearEasing))
            }
            delay(STOP_HOLD_MS.toLong())
            currentStop()
        }
    }
    Button(
        onClick = {},
        modifier = modifier.height(58.dp).semantics {
            if (enabled) customActions = listOf(CustomAccessibilityAction(appString(R.string.track_confirm_stop)) {
                confirm = true
                true
            })
        },
        enabled = enabled,
        interactionSource = interactions,
        colors = ButtonDefaults.buttonColors(containerColor = DA.surface3, contentColor = DA.bad),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Canvas(Modifier.size(18.dp)) {
                val stroke = Stroke(2.dp.toPx(), cap = StrokeCap.Round)
                drawArc(DA.muted, 0f, 360f, false, style = stroke)
                drawArc(DA.bad, -90f, 360f * progress.value, false, style = stroke)
            }
            Text(if (enabled) label ?: stringResource(R.string.track_hold_to_stop) else stringResource(R.string.track_saving))
        }
    }
    if (enabled && confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.track_stop_tracking)) },
            text = { Text(stringResource(R.string.track_stop_body)) },
            confirmButton = { TextButton({ confirm = false; stop() }) { Text(stringResource(R.string.track_stop_and_save)) } },
            dismissButton = { TextButton({ confirm = false }) { Text(stringResource(R.string.track_keep_tracking)) } },
        )
    }
}

/** One big, tappable activity: its badge and name, outlined in its colour when chosen. */
@Composable
private fun TypeOption(type: com.dailyactive.data.ActivityType, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val tint = type.tint
    val duration = LocalSpeed.current.ms(190)
    val fill = if (selected) tint.copy(alpha = 0.14f).compositeOver(DA.bg) else DA.surface
    val stroke = if (selected) tint else DA.line
    val background = if (duration == 0) fill else animateColorAsState(
        fill, tween(duration, easing = MoveEasing), label = "Activity fill",
    ).value
    val border = if (duration == 0) stroke else animateColorAsState(
        stroke, tween(duration, easing = MoveEasing), label = "Activity border",
    ).value
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp)
    Column(
        modifier.pop(selected, active = selected).width(88.dp).clip(shape)
            .background(background)
            .border(if (selected) 2.dp else 1.dp, border, shape)
            .pressClickable(onClickLabel = type.name, onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        com.dailyactive.ui.components.ActivityBadge(type, size = 44.dp)
        Spacer(Modifier.height(8.dp))
        Text(
            type.name, style = MaterialTheme.typography.labelLarge, maxLines = 2,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            color = if (selected) DA.text else DA.text2,
        )
    }
}

/** The settings most people never change, folded into one quiet row that says what they're set to. */
@Composable
private fun StartOptions(summary: String, content: @Composable () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val duration = LocalSpeed.current.ms(220)
    val target = if (open) 180f else 0f
    val angle = if (duration == 0) null else animateFloatAsState(
        target, tween(duration, easing = MoveEasing), label = "Options chevron",
    )
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .pressClickable(onClickLabel = stringResource(R.string.track_options), onClick = { open = !open }),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.track_options), style = MaterialTheme.typography.titleSmall)
                Text(summary, style = MaterialTheme.typography.bodySmall, color = DA.muted)
            }
            Icon(
                Icons.Rounded.ExpandMore, null, tint = DA.text2,
                modifier = Modifier.graphicsLayer { rotationZ = angle?.value ?: target },
            )
        }
        if (open) Column(Modifier.slideUp("track-options"), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
    }
}
