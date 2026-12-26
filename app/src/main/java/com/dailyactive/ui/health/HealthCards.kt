package com.dailyactive.ui.health

import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.contracts.ExerciseRouteRequestContract
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.domain.LinkKind
import com.dailyactive.domain.syncedAgo
import com.dailyactive.health.HeartSummary
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.nav.Routes
import com.dailyactive.ui.session.SessionSnacks
import com.dailyactive.ui.settings.Group
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.EnterEasing
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.ms
import com.dailyactive.ui.theme.scaleUp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Settings entry: connection status at a glance and the way into the Health Connect screen. */
@Composable
fun HealthConnectSettings(nav: Nav, modifier: Modifier = Modifier) {
    val graph = appGraph()
    val prefs by graph.health.store.prefs.collectAsStateWithLifecycle(null)
    val imported by remember(graph) { graph.db.healthLinks().observeImportedCount() }.collectAsStateWithLifecycle(0)
    val p = prefs ?: return
    Group(stringResource(R.string.health_health_connect), modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Badge(Icons.Rounded.Watch, if (p.connected) DA.sky else DA.muted, 40)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(if (p.connected) stringResource(R.string.health_connected) else stringResource(R.string.health_not_connected), style = MaterialTheme.typography.titleSmall)
                Text(
                    if (p.connected) stringResource(R.string.health_synced_imported, syncedAgo(p.lastSyncAt, System.currentTimeMillis()).lowercase(), imported)
                    else stringResource(R.string.health_card_body),
                    style = MaterialTheme.typography.bodySmall, color = DA.muted,
                )
            }
        }
        TextButton({ nav.to(Routes.HealthConnect) }, modifier = Modifier.fillMaxWidth()) {
            Text(if (p.connected) stringResource(R.string.health_health_connect_sync) else stringResource(R.string.health_set_up_health_connect), color = DA.volt)
        }
    }
}

/**
 * Today's steps from Health Connect while the screen is resumed, refreshed every minute; null when
 * it isn't connected, steps aren't allowed or nothing has recorded steps today.
 */
@Composable
fun rememberHealthSteps(): Long? {
    val health = appGraph().health
    var steps by remember { mutableStateOf<Long?>(null) }
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(health) {
        val job = scope.launch {
            while (isActive) {
                steps = health.todaySteps()
                if (!health.store.current().connected) break
                delay(60_000)
            }
        }
        onPauseOrDispose { job.cancel() }
    }
    return steps
}

/** Session detail: where a synced workout came from, its heart rate, and its route on request. */
@Composable
fun SessionHealthCard(sessionId: Long) {
    val graph = appGraph()
    val health = graph.health
    val links by remember(sessionId) { graph.db.healthLinks().observeForSession(sessionId) }.collectAsStateWithLifecycle(emptyList())
    val item by remember(sessionId) { graph.sessions.observe(sessionId) }.collectAsStateWithLifecycle(null)
    val points by remember(sessionId) { graph.db.tracks().observe(sessionId) }.collectAsStateWithLifecycle(null)
    val prefs by health.store.prefs.collectAsStateWithLifecycle(null)
    val session = item?.session ?: return
    val connected = prefs?.connected == true
    val origin = links.firstOrNull { it.kind == LinkKind.IMPORT || it.kind == LinkKind.MERGE }
    val shared = links.any { it.kind == LinkKind.EXPORT }

    var live by remember(sessionId) { mutableStateOf<HeartSummary?>(null) }
    LaunchedEffect(sessionId, connected, session.startAt, session.durationSec) {
        live = if (connected) health.heartAround(session.startAt, session.startAt + session.durationSec * 1000L) else null
    }
    val heart = HeartSummary(
        avg = origin?.avgHr ?: live?.avg,
        min = origin?.minHr ?: live?.min,
        max = origin?.maxHr ?: live?.max,
        resting = live?.resting,
    )

    val scope = rememberCoroutineScope()
    val routeLauncher = rememberLauncherForActivityResult(ExerciseRouteRequestContract()) { route ->
        if (route == null || route.route.size < 2) SessionSnacks.message(appString(R.string.health_no_route))
        else scope.launch { health.saveRoute(sessionId, route) }
    }
    // Only workouts that cover ground have a route worth asking for.
    val canAskRoute = connected && origin != null && points?.isEmpty() == true && session.distanceM != null

    if (origin == null && !shared && heart.isEmpty) return
    DACard(Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp).fillMaxWidth().scaleUp("detail-health-$sessionId")) {
        when {
            origin != null -> SourceLine(Icons.Rounded.Watch, stringResource(R.string.health_from, health.sourceName(origin.sourcePackage)), stringResource(R.string.health_via_hc))
            shared -> SourceLine(Icons.Rounded.Sync, stringResource(R.string.health_shared_to_hc), stringResource(R.string.health_shared_to_hc_body))
        }
        if (!heart.isEmpty) {
            if (origin != null || shared) Spacer(Modifier.height(14.dp))
            HeartRate(heart)
        }
        if (canAskRoute) {
            TextButton({
                try {
                    routeLauncher.launch(origin!!.recordId)
                } catch (_: Exception) {
                    SessionSnacks.message(appString(R.string.health_cant_share_routes))
                }
            }) { Text(stringResource(R.string.health_load_route), color = DA.volt) }
        }
    }
}

@Composable
private fun SourceLine(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, body: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Badge(icon, DA.sky, 36)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(body, style = MaterialTheme.typography.bodySmall, color = DA.muted)
        }
    }
}

private const val HR_SCALE_MIN = 40f
private const val HR_SCALE_MAX = 200f

/** Average, max and resting heart rate, with a small range bar from min to max that grows in. */
@Composable
private fun HeartRate(heart: HeartSummary) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Badge(Icons.Rounded.Favorite, DA.ember, 36)
        Spacer(Modifier.width(12.dp))
        Text(stringResource(R.string.health_heart_rate_eyebrow), style = Eyebrow, modifier = Modifier.weight(1f))
    }
    Spacer(Modifier.height(10.dp))
    Row(Modifier.fillMaxWidth()) {
        HrValue(heart.avg, stringResource(R.string.health_average), Modifier.weight(1f))
        HrValue(heart.max, stringResource(R.string.health_max), Modifier.weight(1f))
        HrValue(heart.resting, stringResource(R.string.health_resting), Modifier.weight(1f))
    }
    val min = heart.min
    val max = heart.max
    if (min != null && max != null && max > min) {
        Spacer(Modifier.height(12.dp))
        val speed = LocalSpeed.current
        val grow = remember { Animatable(if (speed == 0f) 1f else 0f) }
        LaunchedEffect(Unit) { if (speed > 0f) grow.animateTo(1f, tween(speed.ms(700), easing = EnterEasing)) }
        val track = DA.surface3
        val range = DA.ember
        val avgColor = DA.text
        Canvas(Modifier.fillMaxWidth().height(10.dp)) {
            fun x(bpm: Int) = ((bpm - HR_SCALE_MIN) / (HR_SCALE_MAX - HR_SCALE_MIN)).coerceIn(0f, 1f) * size.width
            val r = CornerRadius(size.height / 2)
            drawRoundRect(track, cornerRadius = r)
            val from = x(min)
            val to = from + (x(max) - from) * grow.value
            drawRoundRect(range.copy(alpha = 0.8f), Offset(from, 0f), Size((to - from).coerceAtLeast(size.height), size.height), r)
            heart.avg?.let { avg ->
                drawCircle(avgColor.copy(alpha = grow.value), radius = size.height * 0.7f, center = Offset(x(avg), size.height / 2))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text("$min", style = MaterialTheme.typography.labelSmall, color = DA.muted, modifier = Modifier.weight(1f))
            Text(stringResource(R.string.health_bpm, max), style = MaterialTheme.typography.labelSmall, color = DA.muted)
        }
    }
}

@Composable
private fun HrValue(bpm: Int?, label: String, modifier: Modifier) {
    Column(modifier) {
        Text(bpm?.let { "$it" } ?: "–", style = MaterialTheme.typography.headlineSmall, color = if (bpm != null) DA.text else DA.muted)
        Text(if (bpm != null) stringResource(R.string.health_bpm_label, label) else label, style = MaterialTheme.typography.labelMedium, color = DA.muted)
    }
}
