package com.dailyactive.ui.matched

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.R
import com.dailyactive.domain.MatchedEffort
import com.dailyactive.domain.englishOrdinal
import com.dailyactive.domain.formatElapsed
import com.dailyactive.domain.matchRank
import com.dailyactive.platform.tracking.trackingRate
import com.dailyactive.ui.components.CardTone
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.tabular
import com.dailyactive.ui.graphViewModel
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.nav.Routes
import com.dailyactive.ui.progress.rememberGrowIn
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.scaleUp
import java.util.Locale

/** Rides compare by average speed; everything on foot compares by time. */
internal fun comparesBySpeed(typeId: String) = com.dailyactive.ui.map.ridesType(typeId)

@Composable
internal fun matchedViewModel(sessionId: Long) = graphViewModel(key = "matched-$sessionId") { MatchedViewModel(it, sessionId) }

/** "3rd" in English, "3.º" in Spanish, "ika-3" in Filipino. */
internal fun localOrdinal(n: Int): String = when (Locale.getDefault().language) {
    "es" -> "$n.º"
    "fil", "tl" -> "ika-$n"
    else -> englishOrdinal(n)
}

@Composable
internal fun rankText(place: Int, of: Int): String =
    if (place == 1) stringResource(R.string.matched_rank_first, of) else stringResource(R.string.matched_rank, localOrdinal(place), of)

/** What a matched effort is measured by, as shown: a stopwatch time or an average speed. */
internal fun effortValue(effort: MatchedEffort, bySpeed: Boolean, miles: Boolean): String =
    if (bySpeed) trackingRate(effort.speed, miles, rides = true) else formatElapsed(effort.durationSec)

/**
 * Session detail's quiet "Matched activities" section: a small chart of every effort on this
 * route with this one highlighted, its place, and a link to the full list. Shows nothing until
 * there are at least two efforts (this one included), so manual sessions never see it.
 */
@Composable
fun MatchedActivitiesSection(nav: Nav, sessionId: Long, miles: Boolean, modifier: Modifier = Modifier) {
    val state by matchedViewModel(sessionId).state.collectAsStateWithLifecycle()
    val target = state.target ?: return
    if (state.sessions.size < 2) return
    val bySpeed = comparesBySpeed(target.typeId)
    val efforts = state.efforts
    val rank = matchRank(efforts, sessionId, bySpeed) ?: return
    val values = efforts.map { if (bySpeed) it.speed else it.durationSec.toDouble() }
    val best = if (bySpeed) efforts.maxBy { it.speed } else efforts.minBy { it.durationSec }
    val worst = if (bySpeed) efforts.minBy { it.speed } else efforts.maxBy { it.durationSec }
    DACard(modifier.fillMaxWidth().scaleUp("matched-$sessionId"), tone = CardTone.Quiet, onClick = { nav.to(Routes.Matched(sessionId)) }) {
        Text(stringResource(R.string.matched_title).uppercase(), style = Eyebrow)
        Spacer(Modifier.height(4.dp))
        Text(rankText(rank.place, rank.of), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.heightIn(min = 72.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Text(effortValue(best, bySpeed, miles), style = MaterialTheme.typography.labelSmall.tabular(), color = DA.text2)
                Spacer(Modifier.height(40.dp))
                Text(effortValue(worst, bySpeed, miles), style = MaterialTheme.typography.labelSmall.tabular(), color = DA.muted)
            }
            Spacer(Modifier.width(10.dp))
            EffortChart(values, efforts.indexOfFirst { it.sessionId == sessionId }, higherIsBetter = bySpeed, chartKey = "matched-chart-$sessionId", modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.matched_see_all, efforts.size), style = MaterialTheme.typography.labelLarge, color = DA.volt,
                modifier = Modifier.weight(1f),
            )
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = DA.volt)
        }
    }
}

/**
 * Efforts oldest to newest. Faster is always drawn higher, so for times the axis runs upside
 * down; [highlight] gets a large volt dot.
 */
@Composable
internal fun EffortChart(values: List<Double>, highlight: Int, higherIsBetter: Boolean, chartKey: String, modifier: Modifier = Modifier) {
    val reveal by rememberGrowIn(chartKey, duration = 700)
    val muted = DA.muted
    val line = DA.line
    val volt = DA.volt
    val bg = DA.bg
    Canvas(modifier.height(88.dp)) {
        if (values.isEmpty()) return@Canvas
        val inset = 8.dp.toPx()
        val low = values.min()
        val high = values.max()
        val range = (high - low).takeIf { it > 0 } ?: 1.0
        fun at(i: Int): Offset {
            val x = if (values.size == 1) size.width / 2 else inset + i * (size.width - inset * 2) / (values.size - 1)
            val norm = if (high == low) 0.5 else (values[i] - low) / range
            val score = if (higherIsBetter) norm else 1 - norm
            return Offset(x, size.height - inset - score.toFloat() * (size.height - inset * 2))
        }
        drawLine(line, Offset(inset, inset), Offset(size.width - inset, inset), 1.dp.toPx())
        drawLine(line, Offset(inset, size.height - inset), Offset(size.width - inset, size.height - inset), 1.dp.toPx())
        val shown = (reveal * values.size).toInt().coerceIn(1, values.size)
        val path = Path().apply {
            moveTo(at(0).x, at(0).y)
            for (i in 1 until shown) lineTo(at(i).x, at(i).y)
        }
        drawPath(path, muted.copy(alpha = 0.8f), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        for (i in 0 until shown) {
            if (i == highlight) continue
            drawCircle(muted, 3.dp.toPx(), at(i))
        }
        if (highlight in 0 until shown) {
            drawCircle(bg, 7.5.dp.toPx(), at(highlight))
            drawCircle(volt, 6.dp.toPx(), at(highlight))
        }
    }
}

