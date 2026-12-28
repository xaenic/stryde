package com.dailyactive.ui.session

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.dailyactive.R
import com.dailyactive.ui.map.AnalysisMap
import com.dailyactive.ui.map.OutlineCanvas
import com.dailyactive.ui.map.RouteAnalysis
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.EnterEasing
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.ms
import com.dailyactive.ui.theme.pressClickable
import com.dailyactive.ui.theme.scaleUp

/**
 * The big map at the top of a GPS session, edge to edge under the status bar. It doesn't pan (the
 * page scrolls over it); a tap opens the full-screen map. [analysis] is null while it's computed.
 */
@Composable
internal fun SessionHeroMap(
    analysis: RouteAnalysis?,
    scrub: Double?,
    onReplay: (() -> Unit)? = null,
    pins: List<com.dailyactive.ui.pins.MapPin> = emptyList(),
    onExpand: () -> Unit,
) {
    val expand = stringResource(R.string.maps_expand_map)
    Box(Modifier.fillMaxWidth().height(340.dp).background(DA.surface2)) {
        if (analysis != null) AnalysisMap(analysis, scrub, Modifier.fillMaxSize(), interactive = false, pins = pins)
        // Fade into the page so the title below reads as part of the same hero.
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(56.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, DA.bg))),
        )
        Box(Modifier.fillMaxSize().clickable(onClickLabel = expand, role = Role.Button, onClick = onExpand)) {
            Box(
                Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 22.dp).size(36.dp)
                    .clip(CircleShape).background(DA.bg.copy(alpha = 0.8f)),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.OpenInFull, expand, tint = DA.text, modifier = Modifier.size(18.dp)) }
        }
        if (onReplay != null && analysis?.hasRoute == true) ReplayButton(Modifier.align(Alignment.BottomStart), onReplay)
    }
}

/** A pinned route preview shown while a chart is scrubbed and the hero map is out of view. */
@Composable
internal fun StickyScrubMap(analysis: RouteAnalysis?, scrub: Double?, heroHidden: Boolean) {
    val show = analysis != null && scrub != null && heroHidden
    val speed = LocalSpeed.current
    val visible by animateFloatAsState(
        if (show) 1f else 0f, tween(speed.ms(220).coerceAtLeast(1), easing = EnterEasing), label = "sticky map",
    )
    if (analysis == null || visible <= 0f) return
    Box(
        Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 60.dp).height(150.dp)
            .graphicsLayer {
                alpha = visible
                val s = 0.92f + 0.08f * visible
                scaleX = s
                scaleY = s
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
            }
            .clip(RoundedCornerShape(18.dp)).background(DA.surface),
    ) { OutlineCanvas(analysis, scrub, Modifier.fillMaxSize()) }
}

/** "Replay" on the hero map: opens the flyby of this route. */
@Composable
private fun ReplayButton(modifier: Modifier, onClick: () -> Unit) {
    val label = stringResource(R.string.replay_route)
    Row(
        modifier.padding(start = 16.dp, bottom = 22.dp).scaleUp("hero-replay").clip(CircleShape).background(DA.bg.copy(alpha = 0.85f))
            .pressClickable(onClickLabel = label, onClick = onClick).padding(start = 10.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(Icons.Rounded.PlayArrow, null, tint = DA.volt, modifier = Modifier.size(18.dp))
        Text(stringResource(R.string.replay_title), style = MaterialTheme.typography.labelLarge, color = DA.text)
    }
}
