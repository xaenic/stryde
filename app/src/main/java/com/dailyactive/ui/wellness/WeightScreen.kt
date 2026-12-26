package com.dailyactive.ui.wellness

import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.MonitorWeight
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.data.WeightEntry
import com.dailyactive.domain.formatWeight
import com.dailyactive.domain.formatWeightChange
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.EmptyState
import com.dailyactive.ui.components.SectionHeader
import com.dailyactive.ui.components.StatTile
import com.dailyactive.ui.components.TileRow
import com.dailyactive.ui.goals.BackTopBar
import com.dailyactive.ui.home.BottomBarClearance
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideIn
import com.dailyactive.ui.theme.slideUp
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val Ranges get() = listOf(30 to appString(R.string.well_30_days), 90 to appString(R.string.well_90_days), 365 to appString(R.string.well_1_year))

/** Body weight: the trend chart, a few numbers and every weigh-in, newest first. */
@Composable
fun WeightScreen(nav: Nav) {
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    val lb = overview.settings.useMiles
    val today = LocalDate.now()
    val data = rememberWeightData(today)
    val graph = appGraph()
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val snackbar = remember { SnackbarHostState() }
    var range by rememberSaveable { mutableIntStateOf(90) }
    var adding by rememberSaveable { mutableStateOf(false) }

    fun delete(entry: WeightEntry) = scope.launch {
        graph.weights.delete(entry.id)
        haptics.press()
        val result = snackbar.showSnackbar(appString(R.string.well_weigh_in_deleted), actionLabel = appString(R.string.action_undo), duration = SnackbarDuration.Short)
        if (result == SnackbarResult.ActionPerformed) graph.weights.restore(entry)
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            BackTopBar(stringResource(R.string.well_body_weight_title), onBack = { nav.back() })
            if (data != null && data.entries.isEmpty()) {
                EmptyState(
                    Icons.Rounded.MonitorWeight, stringResource(R.string.well_no_weigh_ins_yet),
                    stringResource(R.string.well_weight_empty_body),
                    Modifier.scaleUp("weight-empty"),
                )
            } else if (data != null) {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = BottomBarClearance),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item("chart") {
                        DACard(Modifier.fillMaxWidth().scaleUp("weight-chart")) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    SectionHeader(stringResource(R.string.well_trend), data.latest?.let { formatWeight(it.kg, lb) })
                                }
                                TrendBadge(data.trend)
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(Modifier.slideIn("weight-ranges"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Ranges.forEach { (days, label) ->
                                    FilterChip(
                                        range == days, { range = days; haptics.tick() }, { Text(label) },
                                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = DA.volt, selectedLabelColor = DA.voltInk),
                                    )
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            WeightChart(data.points, data.average, lb, today, range, height = 220.dp)
                            Spacer(Modifier.height(8.dp))
                            Legend()
                        }
                    }
                    item("stats") {
                        TileRow {
                            val avg = data.average.lastOrNull()
                            StatTile(avg?.let { formatWeight(it.kg, lb) } ?: "–", stringResource(R.string.well_7_day_average), Modifier.weight(1f).scaleUp("w-avg"))
                            StatTile(
                                data.sinceYearStart?.let { formatWeightChange(it, lb) } ?: "–", stringResource(R.string.well_since_jan, data.year),
                                Modifier.weight(1f).scaleUp("w-year"), accent = DA.sunrise,
                            )
                        }
                    }
                    item("history-h") { SectionHeader(stringResource(R.string.well_weigh_ins), modifier = Modifier.slideUp("w-history-h")) }
                    items(data.entries.asReversed(), key = { it.id }) { entry ->
                        EntryRow(entry, lb, Modifier.scaleUp("w-${entry.id}")) { delete(entry) }
                    }
                }
            }
        }
        ExtendedFloatingActionButton(
            onClick = { adding = true },
            icon = { Icon(Icons.Rounded.Add, null) },
            text = { Text(stringResource(R.string.well_log_weight)) },
            containerColor = DA.volt, contentColor = DA.voltInk,
            modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(20.dp),
        )
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 88.dp))
    }
    if (adding) WeightSheet(data?.latest?.kg, lb) { adding = false }
}

@Composable
private fun Legend() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.foundation.Canvas(Modifier.width(14.dp).height(8.dp)) { drawCircle(DA.sky, size.height / 2) }
        Text(stringResource(R.string.well_weigh_in), style = MaterialTheme.typography.labelSmall, color = DA.muted)
        Spacer(Modifier.width(14.dp))
        androidx.compose.foundation.Canvas(Modifier.width(18.dp).height(8.dp)) {
            drawLine(DA.volt, androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Offset(size.width - 4f, size.height / 2), strokeWidth = 3.dp.toPx())
        }
        Text(stringResource(R.string.well_7_day_average), style = MaterialTheme.typography.labelSmall, color = DA.muted)
    }
}

private val EntryFormat: DateTimeFormatter get() = com.dailyactive.ui.i18n.localDate("EEE d MMM yyyy · HH:mm")

@Composable
private fun EntryRow(entry: WeightEntry, lb: Boolean, modifier: Modifier, onDelete: () -> Unit) {
    DACard(modifier.fillMaxWidth(), padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(formatWeight(entry.kg, lb), style = MaterialTheme.typography.titleMedium)
                Text(
                    Instant.ofEpochMilli(entry.at).atZone(ZoneId.systemDefault()).format(EntryFormat),
                    style = MaterialTheme.typography.bodySmall, color = DA.muted,
                )
            }
            IconButton(onDelete) { Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.well_delete_weigh_in), tint = DA.muted) }
        }
    }
}
