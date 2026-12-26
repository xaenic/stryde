package com.dailyactive.ui.recovery

import com.dailyactive.ui.i18n.tr
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dailyactive.domain.clockOf
import com.dailyactive.domain.formatSleep
import com.dailyactive.domain.weeklyAverageSleep
import com.dailyactive.ui.Overview
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.nav.Routes
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.EnterEasing
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.ms
import com.dailyactive.ui.theme.pop

/** Home card: today's readiness on a gauge with one line of advice. Opens the detail screen. */
@Composable
fun ReadinessCard(overview: Overview, nav: Nav, modifier: Modifier = Modifier) {
    val sleep = rememberSleep(overview.today)
    val readiness = rememberReadiness(overview, sleep) ?: return
    val speed = LocalSpeed.current
    val shown by animateIntAsState(readiness.score, tween(speed.ms(800).coerceAtLeast(1), easing = EnterEasing), label = "readiness")
    DACard(modifier.fillMaxWidth(), onClick = { nav.to(Routes.Recovery) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ReadinessGauge(readiness.score, size = 104.dp, stroke = 10.dp) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("$shown", style = MaterialTheme.typography.headlineMedium, color = readinessColor(readiness.score))
                    Text(stringResource(R.string.rec_of_100), style = MaterialTheme.typography.labelSmall, color = DA.muted)
                }
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.rec_readiness_eyebrow), style = Eyebrow)
                Text(
                    tr(readiness.recommendation.title), style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.pop(readiness.recommendation.advice),
                )
                Spacer(Modifier.height(2.dp))
                Text(tr(readiness.recommendation.body), style = MaterialTheme.typography.bodySmall, color = DA.text2, maxLines = 3)
                if (readiness.lowConfidence) {
                    Spacer(Modifier.height(4.dp))
                    Text(stringResource(R.string.rec_sharpen_hint), style = MaterialTheme.typography.labelSmall, color = DA.muted)
                }
            }
        }
    }
}

/** Home card: last night's sleep and the weekly average, with a quick log button. */
@Composable
fun SleepCard(overview: Overview, nav: Nav, modifier: Modifier = Modifier) {
    val data = rememberSleep(overview.today) ?: return
    var adding by rememberSaveable { mutableStateOf(false) }
    val last = data.lastNight
    val average = weeklyAverageSleep(data.nights, overview.today)
    DACard(modifier.fillMaxWidth(), onClick = { nav.to(Routes.Sleep) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Bedtime, null, tint = DA.sky, modifier = Modifier.size(30.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.rec_sleep_eyebrow), style = Eyebrow)
                if (last == null) {
                    Text(stringResource(R.string.rec_how_did_you_sleep), style = MaterialTheme.typography.titleLarge)
                    Text(
                        average?.let { stringResource(R.string.rec_week_average, formatSleep(it)) } ?: stringResource(R.string.rec_log_last_night_hint),
                        style = MaterialTheme.typography.bodySmall, color = DA.text2,
                    )
                } else {
                    Text(formatSleep(last.minutes), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.pop(last.minutes))
                    val quality = last.quality?.let { " · ${QualityLabels[(it.toInt() - 1).coerceIn(0, 4)]}" } ?: ""
                    Text(
                        stringResource(R.string.rec_last_night_quality, quality) + (average?.let { stringResource(R.string.rec_avg_suffix, formatSleep(it)) } ?: ""),
                        style = MaterialTheme.typography.labelMedium, color = DA.muted,
                    )
                }
            }
            FilledIconButton(
                { adding = true },
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = DA.volt, contentColor = DA.voltInk),
                modifier = Modifier.size(44.dp),
            ) { Icon(Icons.Rounded.Add, stringResource(R.string.rec_log_sleep)) }
        }
    }
    val previous = data.nights.firstOrNull()
    if (adding) SleepSheet(
        { adding = false },
        lastBed = previous?.let { clockOf(it.bedMinute) }, lastWake = previous?.let { clockOf(it.wakeMinute) },
    )
}
