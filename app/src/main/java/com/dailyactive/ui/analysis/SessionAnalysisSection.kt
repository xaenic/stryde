package com.dailyactive.ui.analysis

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dailyactive.R
import com.dailyactive.ui.components.CardTone
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.map.RouteAnalysis
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.pressClickable
import com.dailyactive.ui.theme.scaleUp

/**
 * The session's one quiet route card: [header] (the route's own actions), then, for routes long
 * enough to analyse, an elevation sparkline and the "Splits & charts" row into the analysis screen.
 */
@Composable
internal fun SessionAnalysisSection(
    analysis: RouteAnalysis,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    header: @Composable () -> Unit = {},
) {
    val insights = rememberInsights(analysis.points, analysis.miles).insights
    DACard(modifier.fillMaxWidth().scaleUp("session-analysis"), tone = CardTone.Quiet) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            header()
            if (insights != null) {
                Text(stringResource(R.string.analysis_title).uppercase(), style = Eyebrow)
                insights.elevation?.let { ElevationSparkline(it, Modifier.fillMaxWidth().height(44.dp)) }
                val label = stringResource(R.string.analysis_open)
                Row(
                    Modifier.fillMaxWidth().pressClickable(onClickLabel = label, onClick = onOpen).padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(label, style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.analysis_open_body), style = MaterialTheme.typography.bodySmall, color = DA.text2)
                    }
                    Icon(Icons.Rounded.ChevronRight, null, tint = DA.muted)
                }
            }
        }
    }
}
