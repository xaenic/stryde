package com.dailyactive.ui.challenges

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.dailyactive.R
import com.dailyactive.data.ActivityType
import com.dailyactive.domain.ChallengeDraft
import com.dailyactive.domain.ChallengeMetric
import com.dailyactive.domain.DraftProblem
import com.dailyactive.domain.MAX_CHALLENGE_TITLE
import com.dailyactive.domain.SUGGEST_LOOKBACK_DAYS
import com.dailyactive.domain.challengeMonths
import com.dailyactive.domain.distanceUnit
import com.dailyactive.domain.draftProblem
import com.dailyactive.domain.fromMeters
import com.dailyactive.domain.hasSuggestionHistory
import com.dailyactive.domain.maxChallengeTarget
import com.dailyactive.domain.suggestChallengeTarget
import com.dailyactive.domain.toMeters
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.components.tint
import com.dailyactive.ui.i18n.localDate
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.pressClickable
import com.dailyactive.ui.theme.slideIn
import com.dailyactive.ui.wellness.rememberHaptics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import java.time.YearMonth
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Sets up the user's own challenge: what to count, which month, optionally one activity, and a
 * target that starts from a suggestion based on recent history. Distance is typed in the user's unit.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateChallengeSheet(onDismiss: () -> Unit) {
    val graph = appGraph()
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val miles = overview.settings.useMiles
    val today = overview.today
    val months = remember(today) { challengeMonths(today) }
    val sessions = remember(overview.sessions) { overview.sessions.map { it.session } }

    var metric by rememberSaveable { mutableStateOf(ChallengeMetric.DistanceKm) }
    var month by rememberSaveable { mutableStateOf(months.first()) }
    var typeId by rememberSaveable { mutableStateOf<String?>(null) }
    var title by rememberSaveable { mutableStateOf("") }

    val types = overview.enabledTypes.filter { metric != ChallengeMetric.DistanceKm || it.tracksDistance }
    val effectiveType = typeId.takeIf { metric != ChallengeMetric.ActiveDays && types.any { t -> t.id == it } }
    val suggestion = suggestChallengeTarget(metric, month, effectiveType, sessions, overview.typesById, overview.activeDays, today)
    val fromHistory = hasSuggestionHistory(metric, effectiveType, sessions, overview.typesById, overview.activeDays, today)

    fun display(target: Double): String =
        if (metric == ChallengeMetric.DistanceKm) {
            val v = fromMeters(target * 1000, miles)
            if (v >= 100 || v == v.roundToInt().toDouble()) v.roundToInt().toString() else String.format(Locale.US, "%.1f", v)
        } else target.roundToInt().toString()

    // The target field follows the suggestion until the user types their own number.
    var typed by rememberSaveable { mutableStateOf<String?>(null) }
    val text = typed ?: display(suggestion)
    val entered = text.replace(',', '.').toDoubleOrNull() ?: 0.0
    val target = if (metric == ChallengeMetric.DistanceKm) toMeters(entered, miles) / 1000 else entered
    val draft = ChallengeDraft(metric, target, month, effectiveType, title)
    val problem = draftProblem(draft, today)

    val unit = unitLabel(metric, miles)
    val monthName = month.atDay(1).format(localDate("MMMM"))
    val typeName = types.firstOrNull { it.id == effectiveType }?.name
    val autoTitle = autoTitle(metric, entered, text, unit, monthName, typeName)

    fun pick(change: () -> Unit) {
        change()
        typed = null
        haptics.tick()
    }

    fun save() {
        if (problem != null) return
        scope.launch {
            graph.gamification.create(draft, autoTitle)
            haptics.confirm()
            sheet.hide()
            onDismiss()
        }
    }

    ModalBottomSheet(onDismiss, sheetState = sheet, containerColor = DA.surface) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).navigationBarsPadding().imePadding(),
        ) {
            Text(stringResource(R.string.chal_sheet_eyebrow), style = Eyebrow)
            Text(stringResource(R.string.chal_sheet_title), style = MaterialTheme.typography.headlineSmall)

            Label(stringResource(R.string.chal_goal))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.slideIn("cc-metric")) {
                items(ChallengeMetric.entries, key = { it.name }) { m ->
                    Chip(metricLabel(m), metric == m, m.color()) { pick { metric = m } }
                }
            }

            Label(stringResource(R.string.chal_month))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.slideIn("cc-month")) {
                items(months, key = { it.toString() }) { m ->
                    Chip(monthLabel(m, today.year), month == m, DA.sky) { pick { month = m } }
                }
            }

            if (metric != ChallengeMetric.ActiveDays) {
                Label(stringResource(R.string.chal_activity))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.slideIn("cc-type")) {
                    item("any") { Chip(stringResource(R.string.chal_any_type), effectiveType == null, DA.volt) { pick { typeId = null } } }
                    items(types, key = { it.id }) { t: ActivityType ->
                        Chip(t.name, effectiveType == t.id, t.tint) { pick { typeId = t.id } }
                    }
                }
            }

            Label(stringResource(R.string.chal_target))
            OutlinedTextField(
                text, { typed = it.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(6) },
                singleLine = true,
                textStyle = MaterialTheme.typography.headlineSmall,
                suffix = { Text(unit, color = DA.muted) },
                isError = problem != null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = DA.volt, cursorColor = DA.volt),
                modifier = Modifier.fillMaxWidth().pop(text),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                when (problem) {
                    DraftProblem.NoTarget -> stringResource(R.string.chal_error_target)
                    DraftProblem.TooBig -> stringResource(R.string.chal_error_big, "${display(maxChallengeTarget(metric, month))} $unit")
                    DraftProblem.Ended -> stringResource(R.string.chal_error_ended)
                    null -> if (fromHistory) stringResource(R.string.chal_suggested, SUGGEST_LOOKBACK_DAYS) else stringResource(R.string.chal_suggested_new)
                },
                style = MaterialTheme.typography.bodySmall, color = if (problem != null) DA.bad else DA.muted,
            )

            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                title, { title = it.take(MAX_CHALLENGE_TITLE) },
                singleLine = true,
                label = { Text(stringResource(R.string.chal_name)) },
                placeholder = { Text(autoTitle, color = DA.muted, maxLines = 1) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = DA.volt, cursorColor = DA.volt, focusedLabelColor = DA.volt),
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(20.dp))
            Button(
                ::save, enabled = problem == null,
                colors = ButtonDefaults.buttonColors(containerColor = DA.volt, contentColor = DA.voltInk),
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text(stringResource(R.string.chal_start), style = MaterialTheme.typography.titleMedium) }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun Label(text: String) {
    Spacer(Modifier.height(16.dp))
    Text(text, style = MaterialTheme.typography.labelLarge, color = DA.text2)
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun Chip(label: String, selected: Boolean, color: Color, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        Modifier.pop(selected, selected).clip(shape)
            .background(if (selected) color.copy(alpha = 0.2f) else DA.surface2)
            .border(1.dp, if (selected) color else DA.line, shape)
            .pressClickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) { Text(label, style = MaterialTheme.typography.labelLarge, color = if (selected) DA.text else DA.text2) }
}

@Composable
private fun metricLabel(metric: ChallengeMetric) = stringResource(
    when (metric) {
        ChallengeMetric.ActiveDays -> R.string.chal_metric_days
        ChallengeMetric.DistanceKm -> R.string.chal_metric_distance
        ChallengeMetric.Sessions -> R.string.chal_metric_sessions
        ChallengeMetric.ActiveMinutes -> R.string.chal_metric_minutes
    },
)

/** "January" for this year's months, "January 2028" once the list runs into the next year. */
private fun monthLabel(month: YearMonth, thisYear: Int): String =
    month.atDay(1).format(localDate(if (month.year == thisYear) "MMMM" else "MMMM yyyy"))

@Composable
fun unitLabel(metric: ChallengeMetric, miles: Boolean) = when (metric) {
    ChallengeMetric.ActiveDays -> stringResource(R.string.chal_unit_days)
    ChallengeMetric.DistanceKm -> distanceUnit(miles)
    ChallengeMetric.Sessions -> stringResource(R.string.chal_unit_sessions)
    ChallengeMetric.ActiveMinutes -> stringResource(R.string.chal_unit_minutes)
}

/** The name a challenge gets when the user leaves Name empty, like "Hiking: 100 km in March". */
@Composable
private fun autoTitle(metric: ChallengeMetric, amount: Double, amountText: String, unit: String, month: String, typeName: String?): String {
    val count = amount.roundToInt()
    val base = when (metric) {
        ChallengeMetric.ActiveDays -> pluralStringResource(R.plurals.chal_auto_days, count, count, month)
        ChallengeMetric.DistanceKm -> stringResource(R.string.chal_auto_distance, amountText, unit, month)
        ChallengeMetric.Sessions -> pluralStringResource(R.plurals.chal_auto_sessions, count, count, month)
        ChallengeMetric.ActiveMinutes -> pluralStringResource(R.plurals.chal_auto_minutes, count, count, month)
    }
    return if (typeName != null) stringResource(R.string.chal_auto_with_type, typeName, base) else base
}
