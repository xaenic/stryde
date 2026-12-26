package com.dailyactive.ui.review

import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.nav.Routes
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import java.time.LocalDate

/** Stats: opens the story for the selected year anytime, as a preview while the year is still running. */
@Composable
fun YearReviewEntryCard(year: Int, sessions: Int, today: LocalDate, nav: Nav, modifier: Modifier = Modifier) {
    val running = today.year == year && today.monthValue < 12 || today.year < year
    ReviewCard(
        eyebrow = stringResource(R.string.review_year_in_review),
        title = if (running) stringResource(R.string.review_preview_story, year) else stringResource(R.string.review_your_year_in_review, year),
        body = when {
            sessions == 0 -> stringResource(R.string.review_entry_empty)
            running -> stringResource(R.string.review_entry_partial)
            else -> stringResource(R.string.review_entry_body)
        },
        modifier = modifier,
    ) { nav.to(Routes.YearReview(year)) }
}

/** Home, from December to the end of January: the year's story is ready. */
@Composable
fun YearReviewHomeCard(year: Int, nav: Nav, modifier: Modifier = Modifier) {
    ReviewCard(
        eyebrow = stringResource(R.string.review_year_in_review),
        title = stringResource(R.string.review_ready, year),
        body = stringResource(R.string.review_ready_body),
        modifier = modifier,
    ) { nav.to(Routes.YearReview(year)) }
}

@Composable
private fun ReviewCard(eyebrow: String, title: String, body: String, modifier: Modifier, onClick: () -> Unit) {
    DACard(modifier.fillMaxWidth(), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
                // Three nested arcs, echoing the story's intro.
                Canvas(Modifier.size(52.dp)) {
                    listOf(DA.volt, DA.sky, DA.sunrise).forEachIndexed { i, color ->
                        val inset = 4.dp.toPx() + i * 7.dp.toPx()
                        drawArc(
                            color, -90f + i * 60f, 260f, false, Offset(inset, inset),
                            Size(size.width - inset * 2, size.height - inset * 2), style = Stroke(4.dp.toPx(), cap = StrokeCap.Round),
                        )
                    }
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(eyebrow.uppercase(), style = Eyebrow)
                Text(title, style = MaterialTheme.typography.titleLarge)
                Text(body, style = MaterialTheme.typography.bodyMedium, color = DA.text2)
            }
            Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = DA.volt)
        }
    }
}
