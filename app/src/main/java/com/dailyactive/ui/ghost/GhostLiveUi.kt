package com.dailyactive.ui.ghost

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.R
import com.dailyactive.domain.GhostReading
import com.dailyactive.domain.GhostStatus
import com.dailyactive.domain.RouteVertex
import com.dailyactive.domain.formatElapsed
import com.dailyactive.domain.formatTimeDelta
import com.dailyactive.ui.components.tabular
import com.dailyactive.ui.map.MapMarker
import com.dailyactive.ui.map.MapTrace
import com.dailyactive.ui.map.MarkerKind
import com.dailyactive.ui.map.TraceStyle
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideUp

/** "+0:23 behind" or "−0:41 ahead"; level when there's no gap. */
@Composable
internal fun ghostGapText(deltaSec: Int): String = when {
    deltaSec > 0 -> stringResource(R.string.ghost_behind, formatTimeDelta(deltaSec))
    deltaSec < 0 -> stringResource(R.string.ghost_ahead, formatTimeDelta(deltaSec))
    else -> stringResource(R.string.ghost_level)
}

@Composable
private fun GhostReading.label(): String {
    val gap = deltaSec
    return when (status) {
        GhostStatus.WAITING -> stringResource(R.string.ghost_waiting)
        GhostStatus.OFF_ROUTE -> stringResource(R.string.ghost_off_route)
        GhostStatus.PAUSED -> stringResource(R.string.ghost_paused)
        GhostStatus.RACING -> if (gap == null) stringResource(R.string.ghost_waiting) else ghostGapText(gap)
        GhostStatus.FINISHED -> when {
            gap == null -> stringResource(R.string.ghost_level)
            gap <= 0 -> stringResource(R.string.ghost_finished_ahead, formatElapsed(-gap))
            else -> stringResource(R.string.ghost_finished_behind, formatElapsed(gap))
        }
    }
}

private fun GhostReading.tint(): Color = when {
    status == GhostStatus.OFF_ROUTE -> DA.sunrise
    status == GhostStatus.WAITING || status == GhostStatus.PAUSED || deltaSec == null -> DA.text2
    deltaSec <= 0 -> DA.good
    else -> DA.sunrise
}

/**
 * The small race pill on the live recording screen: the gap to your past self, good when ahead
 * and warm when behind. It pops when you move from behind to ahead.
 */
@Composable
internal fun GhostPill(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { GhostRace.start(context) }
    val race by GhostRace.live.collectAsStateWithLifecycle()
    val reading = race?.reading ?: return
    val tint = reading.tint()
    val ahead = reading.ahead
    Row(
        modifier.slideUp("ghost-pill").pop(ahead, active = ahead)
            .clip(CircleShape).background(DA.bg.copy(alpha = 0.85f))
            .padding(horizontal = 12.dp, vertical = 7.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        GhostDot()
        Text(reading.label(), style = MaterialTheme.typography.labelLarge.tabular(), color = tint, maxLines = 1)
    }
}

/** The ghost's mark, as on the map: a pale disc ringed in sky. */
@Composable
private fun GhostDot() {
    Box(Modifier.size(10.dp).clip(CircleShape).background(DA.sky).padding(2.dp).clip(CircleShape).background(DA.ivory))
}

/** "Race your best here?" when the recording started where a past route did and nothing was chosen. */
@Composable
internal fun GhostOffer(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { GhostRace.start(context) }
    val offer by GhostRace.offer.collectAsStateWithLifecycle()
    val opponent = offer ?: return
    Row(
        modifier.scaleUp("ghost-offer-${opponent.sessionId}").clip(RoundedCornerShape(20.dp)).background(DA.bg.copy(alpha = 0.9f))
            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        GhostDot()
        androidx.compose.foundation.layout.Column {
            Text(stringResource(R.string.ghost_offer), style = MaterialTheme.typography.labelLarge, color = DA.text)
            Text(
                stringResource(R.string.ghost_offer_time, formatElapsed(opponent.durationSec)),
                style = Eyebrow.tabular(), color = DA.text2,
            )
        }
        TextButton({ GhostRace.declineOffer() }) { Text(stringResource(R.string.ghost_offer_dismiss), color = DA.text2) }
        TextButton({ GhostRace.acceptOffer() }) { Text(stringResource(R.string.ghost_offer_accept), color = DA.volt) }
    }
}

/** The ghost's route as a guide line (when no trail draws one) and the ghost dot for the live map. */
internal data class GhostMap(val trace: MapTrace?, val marker: MapMarker?)

@Composable
internal fun rememberGhostMap(): GhostMap {
    val race by GhostRace.live.collectAsStateWithLifecycle()
    val route = race?.route
    val trace = remember(route) { route?.map { RouteVertex(it, connects = true) }?.let { MapTrace(it, TraceStyle.GUIDE) } }
    val ghost = race?.reading?.ghost
    val marker = remember(ghost) { ghost?.let { MapMarker(it, MarkerKind.GHOST) } }
    return GhostMap(trace, marker)
}
