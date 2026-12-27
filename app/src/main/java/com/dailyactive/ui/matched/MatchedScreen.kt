package com.dailyactive.ui.matched

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.R
import com.dailyactive.domain.MatchedEffort
import com.dailyactive.domain.formatDistance
import com.dailyactive.domain.formatPace
import com.dailyactive.domain.formatSpeedDelta
import com.dailyactive.domain.formatTimeDelta
import com.dailyactive.domain.matchDelta
import com.dailyactive.domain.matchRank
import com.dailyactive.domain.rankEfforts
import com.dailyactive.platform.tracking.trackingRate
import com.dailyactive.ui.components.CardTone
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.EmptyState
import com.dailyactive.ui.components.tabular
import com.dailyactive.ui.goals.BackTopBar
import com.dailyactive.ui.home.BottomBarClearance
import com.dailyactive.ui.i18n.localDate
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideUp
import java.time.Instant
import java.time.ZoneId

/** Every session over the same route as [sessionId], newest first, each against this one. */
@Composable
fun MatchedScreen(nav: Nav, sessionId: Long) {
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    val state by matchedViewModel(sessionId).state.collectAsStateWithLifecycle()
    val miles = overview.settings.useMiles

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        BackTopBar(stringResource(R.string.matched_title), onBack = { nav.back() })
        val target = state.target
        when {
            !state.loaded -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = DA.volt)
            }
            target == null || state.sessions.size < 2 -> EmptyState(
                Icons.Rounded.Route, stringResource(R.string.matched_empty_title), stringResource(R.string.matched_empty_body),
                Modifier.padding(top = 64.dp).slideUp("matched-empty"),
            )
            else -> {
                val bySpeed = comparesBySpeed(target.typeId)
                val efforts = state.efforts
                val reference = efforts.first { it.sessionId == sessionId }
                val rank = matchRank(efforts, sessionId, bySpeed)
                val places = remember(efforts, bySpeed) {
                    rankEfforts(efforts, bySpeed).withIndex().associate { (i, e) -> e.sessionId to i + 1 }
                }
                val type = overview.typesById[target.typeId]
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = BottomBarClearance),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item("summary") {
                        DACard(Modifier.fillMaxWidth().scaleUp("matched-summary"), tone = CardTone.Quiet) {
                            Text(
                                listOfNotNull(type?.name, target.distanceM?.let { formatDistance(it, miles) }).joinToString(" · ").uppercase(),
                                style = Eyebrow,
                            )
                            Spacer(Modifier.height(4.dp))
                            if (rank != null) Text(rankText(rank.place, rank.of), style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(12.dp))
                            EffortChart(
                                efforts.map { if (bySpeed) it.speed else it.durationSec.toDouble() },
                                efforts.indexOf(reference), higherIsBetter = bySpeed, chartKey = "matched-screen-$sessionId",
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(stringResource(R.string.matched_intro), style = MaterialTheme.typography.bodySmall, color = DA.text2)
                        }
                    }
                    items(efforts.reversed(), key = { it.sessionId }) { effort ->
                        val session = state.sessions.first { it.id == effort.sessionId }
                        EffortRow(
                            effort, reference, places[effort.sessionId] ?: 0, bySpeed, miles,
                            pace = formatPace(session.durationSec, session.distanceM, miles),
                            modifier = Modifier.scaleUp("matched-row-${effort.sessionId}"),
                        ) { if (effort.sessionId != sessionId) nav.sessionDetail(effort.sessionId) }
                    }
                }
            }
        }
    }
}

@Composable
private fun EffortRow(
    effort: MatchedEffort,
    reference: MatchedEffort,
    place: Int,
    bySpeed: Boolean,
    miles: Boolean,
    pace: String?,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val isThis = effort.sessionId == reference.sessionId
    val start = Instant.ofEpochMilli(effort.startAt).atZone(ZoneId.systemDefault())
    val detail = listOfNotNull(
        start.format(localDate("d MMM yyyy · HH:mm")),
        if (bySpeed) trackingRate(effort.speed, miles, rides = true) else pace,
    ).joinToString("  ·  ")
    DACard(modifier.fillMaxWidth(), onClick = onClick, padding = 14.dp, tone = if (isThis) CardTone.Normal else CardTone.Quiet) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.size(34.dp).clip(CircleShape).background(if (isThis) DA.volt.copy(alpha = 0.18f) else DA.surface2),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "$place", style = MaterialTheme.typography.labelLarge.tabular(), color = if (isThis) DA.volt else DA.text2,
                    textAlign = TextAlign.Center,
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    if (isThis) stringResource(R.string.matched_this_one) else effortValue(effort, false, miles),
                    style = MaterialTheme.typography.titleSmall.tabular(),
                    color = if (isThis) DA.volt else DA.text,
                )
                Text(
                    if (isThis) "${effortValue(effort, false, miles)}  ·  $detail" else detail,
                    style = MaterialTheme.typography.labelSmall.tabular(), color = DA.text2,
                )
            }
            if (!isThis) {
                val delta = matchDelta(effort, reference, bySpeed)
                Text(
                    if (bySpeed) formatSpeedDelta(delta.value, miles) else formatTimeDelta(delta.value.toInt()),
                    style = MaterialTheme.typography.titleSmall.tabular(),
                    color = when {
                        delta.same -> DA.muted
                        delta.faster -> DA.good
                        else -> DA.bad
                    },
                )
            }
        }
    }
}
