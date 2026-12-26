package com.dailyactive.ui.wellness

import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingFlat
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.MonitorWeight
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.dailyactive.domain.WeightTrend
import com.dailyactive.domain.formatWeight
import com.dailyactive.domain.formatWeightChange
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.nav.Routes
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.pop
import java.time.LocalDate

/** Home card: the latest weigh-in with its trend arrow, the change since 1 January and a small trend line. */
@Composable
fun WeightCard(lb: Boolean, today: LocalDate, nav: Nav, modifier: Modifier = Modifier) {
    val data = rememberWeightData(today) ?: return
    var adding by rememberSaveable { mutableStateOf(false) }
    val latest = data.latest
    DACard(modifier.fillMaxWidth(), onClick = { nav.to(Routes.Weight) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.well_body_weight), style = Eyebrow)
                if (latest == null) {
                    Text(stringResource(R.string.well_track_weight), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.well_weight_intro), style = MaterialTheme.typography.bodyMedium, color = DA.text2)
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(formatWeight(latest.kg, lb), style = MaterialTheme.typography.headlineMedium)
                        Spacer(Modifier.width(8.dp))
                        TrendBadge(data.trend, Modifier.pop(data.trend))
                    }
                    val change = data.sinceYearStart
                    Text(
                        if (change != null) stringResource(R.string.well_change_since_jan, formatWeightChange(change, lb), data.year) else stringResource(R.string.well_log_more_for_trend),
                        style = MaterialTheme.typography.labelMedium, color = DA.muted,
                    )
                }
            }
            FilledIconButton(
                { adding = true },
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = DA.volt, contentColor = DA.voltInk),
                modifier = Modifier.size(44.dp),
            ) { Icon(Icons.Rounded.Add, stringResource(R.string.well_log_weight)) }
        }
        if (data.points.size >= 2) {
            Spacer(Modifier.height(10.dp))
            WeightChart(data.points, data.average, lb, today, rangeDays = 30, height = 56.dp, showAxis = false)
        } else if (latest == null) {
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.MonitorWeight, null, tint = DA.muted, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.well_weight_empty_hint), style = MaterialTheme.typography.labelMedium, color = DA.muted)
            }
        }
    }
    if (adding) WeightSheet(latest?.kg, lb) { adding = false }
}

@Composable
fun TrendBadge(trend: WeightTrend, modifier: Modifier = Modifier) {
    val (icon, color, label) = trend.look()
    Box(modifier.size(28.dp).clip(CircleShape).background(color.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = color, modifier = Modifier.size(18.dp))
    }
}

/** Weight going up or down isn't good or bad by itself, so the colours stay neutral: warm up, cool down. */
private fun WeightTrend.look(): Triple<ImageVector, Color, String> = when (this) {
    WeightTrend.Up -> Triple(Icons.AutoMirrored.Rounded.TrendingUp, DA.sunrise, appString(R.string.well_trending_up))
    WeightTrend.Down -> Triple(Icons.AutoMirrored.Rounded.TrendingDown, DA.sky, appString(R.string.well_trending_down))
    WeightTrend.Flat -> Triple(Icons.AutoMirrored.Rounded.TrendingFlat, DA.text2, appString(R.string.well_steady))
}
