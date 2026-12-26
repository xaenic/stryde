package com.dailyactive.ui.recovery

import com.dailyactive.ui.i18n.tr
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Mood
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.domain.FactorKind
import com.dailyactive.domain.ReadinessFactor
import com.dailyactive.domain.loadSeries
import com.dailyactive.domain.loadZone
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.ProgressBar
import com.dailyactive.ui.components.SectionHeader
import com.dailyactive.ui.goals.BackTopBar
import com.dailyactive.ui.home.BottomBarClearance
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.nav.Routes
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideUp
import kotlin.math.roundToInt

/** Readiness in detail: the score, what went into it, six weeks of training load and how it works. */
@Composable
fun RecoveryScreen(nav: Nav) {
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    val sleep = rememberSleep(overview.today)
    val readiness = rememberReadiness(overview, sleep)
    val series = remember(overview) { if (overview.loaded) loadSeries(overview.loadSessions(), overview.today) else emptyList() }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        BackTopBar(stringResource(R.string.rec_readiness), onBack = { nav.back() })
        if (readiness == null) return@Column
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = BottomBarClearance),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item("score") {
                DACard(Modifier.fillMaxWidth().scaleUp("readiness-score")) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        ReadinessGauge(readiness.score, size = 180.dp, stroke = 14.dp) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("${readiness.score}", style = MaterialTheme.typography.displayMedium, color = readinessColor(readiness.score))
                                Text(stringResource(R.string.rec_readiness_eyebrow), style = Eyebrow)
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(tr(readiness.recommendation.title), style = MaterialTheme.typography.headlineSmall)
                        Spacer(Modifier.height(4.dp))
                        Text(tr(readiness.recommendation.body), style = MaterialTheme.typography.bodyMedium, color = DA.text2)
                        if (readiness.lowConfidence) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                stringResource(R.string.rec_little_data),
                                style = MaterialTheme.typography.labelMedium, color = DA.muted,
                            )
                        }
                    }
                }
            }
            item("factors-h") { SectionHeader(stringResource(R.string.rec_what_went_into_it), modifier = Modifier.slideUp("factors-h")) }
            items(readiness.factors, key = { it.kind.name }) { factor ->
                FactorRow(factor, readiness.factors, Modifier.scaleUp("factor-${factor.kind}"), onClick = when (factor.kind) {
                    FactorKind.Sleep -> ({ nav.to(Routes.Sleep) })
                    else -> null
                })
            }
            item("load") {
                DACard(Modifier.fillMaxWidth().scaleUp("training-load")) {
                    val ratio = readiness.load.ratio
                    SectionHeader(stringResource(R.string.rec_training_load), ratio?.let { tr(loadZone(it).label) } ?: stringResource(R.string.rec_building_your_baseline))
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.rec_load_explained),
                        style = MaterialTheme.typography.bodySmall, color = DA.muted,
                    )
                    Spacer(Modifier.height(12.dp))
                    TrainingLoadChart(series)
                    Spacer(Modifier.height(10.dp))
                    LoadLegend()
                }
            }
            item("how") {
                DACard(Modifier.fillMaxWidth().scaleUp("readiness-how")) {
                    SectionHeader(stringResource(R.string.rec_how_it_works))
                    Spacer(Modifier.height(6.dp))
                    listOf(
                        stringResource(R.string.rec_how_load),
                        stringResource(R.string.rec_how_sleep),
                        stringResource(R.string.rec_how_days),
                        stringResource(R.string.rec_how_mood),
                        stringResource(R.string.rec_how_missing),
                    ).forEach {
                        Text("• $it", style = MaterialTheme.typography.bodyMedium, color = DA.text2)
                        Spacer(Modifier.height(6.dp))
                    }
                }
            }
            item("water-link") {
                DACard(Modifier.fillMaxWidth().scaleUp("readiness-water"), onClick = { nav.to(Routes.Hydration) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.WaterDrop, null, tint = DA.sky)
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(R.string.rec_water_log_and_reminders), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}

private fun FactorKind.icon(): ImageVector = when (this) {
    FactorKind.Load -> Icons.Rounded.Timeline
    FactorKind.Sleep -> Icons.Rounded.Bedtime
    FactorKind.Consecutive -> Icons.Rounded.LocalFireDepartment
    FactorKind.Mood -> Icons.Rounded.Mood
}

@Composable
private fun FactorRow(factor: ReadinessFactor, all: List<ReadinessFactor>, modifier: Modifier, onClick: (() -> Unit)?) {
    val used = all.filter { it.score != null }.sumOf { it.weight }
    val share = if (factor.score != null && used > 0) (factor.weight / used * 100).roundToInt() else 0
    DACard(modifier.fillMaxWidth(), onClick = onClick, padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(factor.kind.icon(), null, tint = factor.score?.let(::readinessColor) ?: DA.muted, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            Text(tr(factor.label), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text(
                factor.score?.let { "$it" } ?: stringResource(R.string.rec_no_data),
                style = MaterialTheme.typography.titleMedium,
                color = factor.score?.let(::readinessColor) ?: DA.muted,
            )
        }
        Spacer(Modifier.height(8.dp))
        ProgressBar((factor.score ?: 0) / 100f, color = factor.score?.let(::readinessColor) ?: DA.surface3, height = 6.dp)
        Spacer(Modifier.height(8.dp))
        Text(tr(factor.detail), style = MaterialTheme.typography.bodySmall, color = DA.text2)
        if (factor.score != null) Text(stringResource(R.string.rec_share_of_score, share), style = MaterialTheme.typography.labelSmall, color = DA.muted)
    }
}

@Composable
private fun LoadLegend() {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Swatch(DA.sunrise)
            Text(stringResource(R.string.rec_last_7_days), style = MaterialTheme.typography.labelSmall, color = DA.muted)
            Spacer(Modifier.width(8.dp))
            Canvas(Modifier.width(18.dp).height(8.dp)) {
                drawLine(DA.sky, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), strokeWidth = 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f)))
            }
            Text(stringResource(R.string.rec_usual_week), style = MaterialTheme.typography.labelSmall, color = DA.muted)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Swatch(DA.volt.copy(alpha = 0.35f))
            Text(stringResource(R.string.rec_sweet_spot), style = MaterialTheme.typography.labelSmall, color = DA.muted)
            Spacer(Modifier.width(8.dp))
            Swatch(DA.bad.copy(alpha = 0.35f))
            Text(stringResource(R.string.rec_injury_risk), style = MaterialTheme.typography.labelSmall, color = DA.muted)
        }
    }
}

@Composable
private fun Swatch(color: Color) {
    Canvas(Modifier.size(10.dp)) { drawCircle(color) }
}
