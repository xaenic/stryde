package com.dailyactive.ui.analysis

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.R
import com.dailyactive.domain.formatAltitude
import com.dailyactive.domain.formatDistance
import com.dailyactive.domain.formatElevation
import com.dailyactive.domain.formatScrubGrade
import com.dailyactive.domain.formatLoss
import com.dailyactive.domain.scrubFraction
import com.dailyactive.platform.tracking.trackingRate
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.tabular
import com.dailyactive.ui.map.AnalysisMap
import com.dailyactive.ui.map.MapMessage
import com.dailyactive.ui.map.MapPage
import com.dailyactive.ui.map.rememberRouteAnalysis
import com.dailyactive.ui.map.ridesType
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideUp

/**
 * A recorded session's elevation profile, splits and pace (or speed) chart. Dragging along either
 * chart moves a cursor on both and a dot on the map pinned above them, so the map stays in view.
 */
@Composable
fun SessionAnalysisScreen(nav: Nav, sessionId: Long) {
    val graph = appGraph()
    val dao = graph.db.tracks()
    val points by remember(dao, sessionId) { dao.observe(sessionId) }.collectAsStateWithLifecycle(null)
    val session by remember(graph, sessionId) { graph.sessions.observe(sessionId) }.collectAsStateWithLifecycle(null)
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    val miles = overview.settings.useMiles
    val ride = ridesType(session?.session?.typeId)
    val state = rememberInsights(points, miles)
    val map = rememberRouteAnalysis(points, miles)
    var scrub by rememberSaveable(sessionId) { mutableStateOf<Double?>(null) }

    MapPage(nav, stringResource(R.string.analysis_title)) {
        val insights = state.insights
        when {
            !state.done -> MapMessage(stringResource(R.string.analysis_loading))
            insights == null -> MapMessage(stringResource(R.string.analysis_too_short))
            else -> {
                Box(
                    Modifier.fillMaxWidth().height(190.dp).padding(horizontal = 16.dp)
                        .scaleUp("analysis-map").clip(RoundedCornerShape(16.dp)).background(DA.surface2),
                ) {
                    if (map != null) AnalysisMap(map, scrub, Modifier.fillMaxSize(), interactive = false)
                }
                Readout(insights, ride, scrub) { scrub = null }
                AnalysisList(insights, ride, scrub, { scrub = it }, Modifier.weight(1f))
            }
        }
    }
}

/** The values under the cursor, or a hint before the first drag. */
@Composable
private fun Readout(insights: SessionInsights, ride: Boolean, scrub: Double?, clear: () -> Unit) {
    val miles = insights.miles
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 20.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (scrub == null) {
            Text(stringResource(R.string.analysis_scrub_hint), style = MaterialTheme.typography.bodySmall, color = DA.muted)
            return@Row
        }
        val elevation = insights.elevation
        val parts = listOfNotNull(
            formatDistance(scrub, miles),
            elevation?.let { formatAltitude(it.altitudeAt(scrub), miles) },
            elevation?.gradeAt(scrub)?.let { stringResource(R.string.analysis_grade, formatScrubGrade(it)) },
            speedAt(insights.speed, scrubFraction(scrub, insights.totalMeters))?.let { trackingRate(it, miles, ride) },
        )
        Text(
            parts.joinToString(" · "), Modifier.weight(1f),
            style = MaterialTheme.typography.titleSmall.tabular(), color = DA.ivory,
        )
        IconButton(clear) { Icon(Icons.Rounded.Close, stringResource(R.string.maps_clear_marker), tint = DA.text2) }
    }
}

@Composable
private fun AnalysisList(
    insights: SessionInsights,
    ride: Boolean,
    scrub: Double?,
    onScrub: (Double) -> Unit,
    modifier: Modifier,
) {
    val miles = insights.miles
    val total = formatDistance(insights.totalMeters, miles)
    LazyColumn(
        modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        insights.elevation?.let { profile ->
            item("analysis-elevation") {
                DACard(Modifier.fillMaxWidth().scaleUp("analysis-elevation")) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(R.string.session_elevation), style = MaterialTheme.typography.titleLarge)
                        Row(Modifier.fillMaxWidth()) {
                            MiniStat(stringResource(R.string.analysis_gain), formatElevation(profile.gain, miles), DA.good, Modifier.weight(1f))
                            MiniStat(stringResource(R.string.analysis_loss), formatLoss(profile.loss, miles), DA.sunrise, Modifier.weight(1f))
                            MiniStat(stringResource(R.string.analysis_highest), formatAltitude(profile.max, miles), DA.text, Modifier.weight(1f))
                            MiniStat(stringResource(R.string.analysis_lowest), formatAltitude(profile.min, miles), DA.text, Modifier.weight(1f))
                        }
                        ElevationChart(profile, scrub, onScrub)
                        DistanceAxis(total)
                    }
                }
            }
        }
        if (insights.splits.isNotEmpty()) item("analysis-splits") {
            DACard(Modifier.fillMaxWidth().scaleUp("analysis-splits")) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.track_splits), style = MaterialTheme.typography.titleLarge, modifier = Modifier.slideUp("analysis-splits-title"))
                    SplitBars(
                        insights.splits, insights.fastest, miles, ride,
                        unitLabel = unitEyebrow(miles),
                        timeLabel = stringResource(R.string.analysis_time_eyebrow),
                        rateLabel = stringResource(if (ride) R.string.maps_speed_eyebrow else R.string.track_pace_eyebrow),
                        elevLabel = stringResource(R.string.maps_elev_eyebrow),
                        showElevation = insights.elevation != null,
                    )
                }
            }
        }
        val range = insights.speedRange
        if (range != null) item("analysis-pace") {
            DACard(Modifier.fillMaxWidth().scaleUp("analysis-pace")) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                        Text(
                            stringResource(if (ride) R.string.maps_speed else R.string.session_pace),
                            Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            stringResource(R.string.maps_average, trackingRate(insights.averageSpeed, miles, ride)),
                            style = MaterialTheme.typography.labelLarge.tabular(), color = DA.text2,
                        )
                    }
                    SpeedChart(insights.speed, range, insights.averageSpeed, insights.totalMeters, scrub, onScrub)
                    DistanceAxis(total)
                }
            }
        }
    }
}
