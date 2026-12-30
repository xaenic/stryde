package com.dailyactive.ui.challenges

import com.dailyactive.ui.i18n.tr
import com.dailyactive.ui.i18n.appPlural
import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.domain.challengePerDayNeeded
import com.dailyactive.domain.distanceUnit
import com.dailyactive.domain.fromMeters
import com.dailyactive.ui.components.CardTone
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.components.tabular
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.dailyactive.data.ChallengeState
import com.dailyactive.domain.ChallengeMetric
import com.dailyactive.domain.ChallengeStatus
import com.dailyactive.ui.achievements.badgeIcon
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.EmptyState
import com.dailyactive.ui.components.SectionHeader
import com.dailyactive.ui.goals.BackTopBar
import com.dailyactive.ui.goals.GrowRing
import com.dailyactive.ui.goals.gameState
import com.dailyactive.ui.home.BottomBarClearance
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.nav.Routes
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideUp
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun ChallengesScreen(nav: Nav) {
    val game = gameState()
    val engine = appGraph().gamification
    val scope = rememberCoroutineScope()
    val joined = game.challenges.filter { it.joined }
    val open = game.challenges.filter { !it.joined && it.status != ChallengeStatus.Ended }
    val past = game.challenges.filter { !it.joined && it.status == ChallengeStatus.Ended }
    fun toggle(c: ChallengeState) = scope.launch { if (c.joined) engine.leave(c.challenge.id) else engine.join(c.challenge.id) }
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    val miles = overview.settings.useMiles
    var creating by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf<Long?>(null) }
    @Composable
    fun Card(c: ChallengeState) = ChallengeCard(
        c, miles, overview.typesById, Modifier.scaleUp("ch-" + c.challenge.id),
        onDelete = { deleting = c.challenge.customId },
    ) { toggle(c) }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        BackTopBar(stringResource(R.string.chal_challenges), onBack = { nav.back() })
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = BottomBarClearance),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item("create") { CreateChallengeCard(Modifier.scaleUp("ch-create")) { creating = true } }
            item("joined-h") { SectionHeader(stringResource(R.string.chal_joined), stringResource(R.string.chal_active, joined.size), Modifier.slideUp("ch-joined-h")) }
            if (joined.isEmpty()) {
                item("joined-empty") {
                    EmptyState(
                        Icons.Rounded.EmojiEvents, stringResource(R.string.chal_no_challenges_yet),
                        stringResource(R.string.chal_empty_body),
                        Modifier.scaleUp("ch-empty"),
                    )
                }
            }
            items(joined, key = { it.challenge.id }) { Card(it) }
            if (open.isNotEmpty()) {
                item("open-h") { SectionHeader(stringResource(R.string.action_open), modifier = Modifier.padding(top = 8.dp).slideUp("ch-open-h")) }
                items(open, key = { it.challenge.id }) { Card(it) }
            }
            if (past.isNotEmpty()) {
                item("past-h") { SectionHeader(stringResource(R.string.chal_past), modifier = Modifier.padding(top = 8.dp).slideUp("ch-past-h")) }
                items(past, key = { it.challenge.id }) { Card(it) }
            }
        }
    }
    if (creating) CreateChallengeSheet { creating = false }
    deleting?.let { id ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.chal_delete_title)) },
            text = { Text(stringResource(R.string.chal_delete_body)) },
            confirmButton = {
                TextButton({
                    deleting = null
                    scope.launch { engine.deleteCustom(id) }
                }) { Text(stringResource(R.string.action_delete), color = DA.bad) }
            },
            dismissButton = { TextButton({ deleting = null }) { Text(stringResource(R.string.action_cancel)) } },
            containerColor = DA.surface,
        )
    }
}

@Composable
private fun CreateChallengeCard(modifier: Modifier, onClick: () -> Unit) {
    DACard(modifier.fillMaxWidth(), onClick = onClick, padding = 14.dp, tone = CardTone.Quiet) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(50)).background(DA.volt.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Add, null, tint = DA.volt)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.chal_create_title), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.chal_create_body), style = MaterialTheme.typography.bodySmall, color = DA.muted)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = DA.muted)
        }
    }
}

internal fun ChallengeMetric.color(): Color = when (this) {
    ChallengeMetric.ActiveDays -> DA.volt
    ChallengeMetric.DistanceKm -> DA.sunrise
    ChallengeMetric.Sessions -> DA.sky
    ChallengeMetric.ActiveMinutes -> DA.good
}

private fun amount(v: Double, metric: ChallengeMetric) =
    if (metric == ChallengeMetric.DistanceKm && v < 100) String.format(Locale.getDefault(), "%.1f", v) else v.toInt().toString()

/** Distance challenges count kilometres; [miles] only changes how they read. */
private fun shown(km: Double, metric: ChallengeMetric, miles: Boolean) =
    if (metric == ChallengeMetric.DistanceKm) fromMeters(km * 1000, miles) else km

private fun ChallengeMetric.shownUnit(miles: Boolean) = if (this == ChallengeMetric.DistanceKm) distanceUnit(miles) else unit

fun ChallengeState.progressText(miles: Boolean = false): String {
    val m = challenge.metric
    return "${amount(shown(minOf(progress, challenge.target), m, miles), m)} / ${amount(shown(challenge.target, m, miles), m)} ${m.shownUnit(miles)}"
}

/** "2.4 km a day to finish on time", for distance and minutes; a fraction of a day or session reads oddly. */
private fun ChallengeState.perDayText(miles: Boolean, today: java.time.LocalDate): String? {
    val m = challenge.metric
    if (m != ChallengeMetric.DistanceKm && m != ChallengeMetric.ActiveMinutes) return null
    val need = challengePerDayNeeded(challenge, progress, today) ?: return null
    val value = shown(need, m, miles)
    val text = if (m == ChallengeMetric.DistanceKm) String.format(Locale.getDefault(), "%.1f", value) else kotlin.math.ceil(value).toInt().toString()
    return appString(R.string.chal_per_day, "$text ${m.shownUnit(miles)}")
}

fun ChallengeState.statusText(): String = when (status) {
    ChallengeStatus.Completed -> appString(R.string.chal_completed)
    ChallengeStatus.Ended -> appString(R.string.chal_ended)
    ChallengeStatus.Upcoming -> if (daysLeft == 1) appString(R.string.chal_starts_tomorrow) else appPlural(R.plurals.chal_starts_in_days, daysLeft.toInt(), daysLeft)
    ChallengeStatus.Live -> if (daysLeft == 1) appString(R.string.chal_last_day) else appPlural(R.plurals.chal_days_left, daysLeft.toInt(), daysLeft)
}

@Composable
private fun ChallengeCard(
    state: ChallengeState,
    miles: Boolean,
    types: Map<String, com.dailyactive.data.ActivityType>,
    modifier: Modifier,
    onDelete: () -> Unit,
    onToggle: () -> Unit,
) {
    val c = state.challenge
    val color = c.metric.color()
    val done = state.status == ChallengeStatus.Completed
    DACard(modifier.fillMaxWidth().pop(state.joined)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GrowRing(state.fraction, size = 76.dp, stroke = 8.dp, color = color) {
                if (done) Icon(Icons.Rounded.Check, stringResource(R.string.chal_completed), tint = color, modifier = Modifier.size(30.dp))
                else Text("${(state.fraction * 100).roundToInt()}%", style = MaterialTheme.typography.titleSmall)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(badgeIcon(c.icon), null, tint = color, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (c.custom) c.title else tr(c.title), style = MaterialTheme.typography.titleMedium)
                }
                val description = when {
                    !c.custom -> tr(c.description)
                    c.typeId != null -> stringResource(R.string.chal_type_only, types[c.typeId]?.name ?: c.typeId)
                    else -> stringResource(R.string.chal_every_type)
                }
                Text(description, style = MaterialTheme.typography.bodySmall, color = DA.text2)
                Spacer(Modifier.height(6.dp))
                Text(state.progressText(miles), style = MaterialTheme.typography.labelLarge.tabular(), color = color)
                if (state.joined && state.status == ChallengeStatus.Live) {
                    state.perDayText(miles, java.time.LocalDate.now())?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall.tabular(), color = DA.muted)
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusChip(state.statusText(), if (state.status == ChallengeStatus.Live || done) color else DA.muted)
            Spacer(Modifier.width(8.dp))
            if (c.custom) {
                StatusChip(stringResource(R.string.chal_yours), DA.sky)
                Spacer(Modifier.width(8.dp))
            }
            val range = com.dailyactive.ui.i18n.localDate("d MMM")
            Text(
                "${c.start.format(range)} – ${c.end.format(range)}",
                style = MaterialTheme.typography.labelSmall, color = DA.muted, modifier = Modifier.weight(1f),
            )
            if (c.custom) {
                OutlinedButton(onDelete) { Text(stringResource(R.string.action_delete)) }
            } else if (state.joined) {
                OutlinedButton(onToggle) { Text(stringResource(R.string.chal_leave)) }
            } else if (state.status != ChallengeStatus.Ended) {
                Button(
                    onToggle, colors = ButtonDefaults.buttonColors(containerColor = DA.volt, contentColor = DA.voltInk),
                ) { Text(stringResource(R.string.chal_join)) }
            }
        }
    }
}

@Composable
private fun StatusChip(text: String, color: Color) {
    Box(Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 4.dp)) {
        Text(text, style = MaterialTheme.typography.labelSmall, color = color)
    }
}

/** Home's entry: the most urgent joined challenge, or an invitation to join one. */
@Composable
fun ChallengesEntryCard(nav: Nav, modifier: Modifier = Modifier) {
    val game = gameState()
    val miles = overviewViewModel().state.collectAsStateWithLifecycle().value.settings.useMiles
    val joined = game.joinedChallenges
    val focus = joined.filter { it.status == ChallengeStatus.Live }.minByOrNull { it.daysLeft }
        ?: joined.filter { it.status == ChallengeStatus.Upcoming }.minByOrNull { it.daysLeft }
        ?: joined.firstOrNull()
    DACard(modifier.fillMaxWidth(), onClick = { nav.to(Routes.Challenges) }, padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val color = focus?.challenge?.metric?.color() ?: DA.sky
            GrowRing(focus?.fraction ?: 0f, size = 58.dp, stroke = 6.dp, color = color) {
                Icon(focus?.let { badgeIcon(it.challenge.icon) } ?: Icons.Rounded.EmojiEvents, null, tint = color, modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.chal_eyebrow), style = Eyebrow)
                if (focus != null) {
                    Text(if (focus.challenge.custom) focus.challenge.title else tr(focus.challenge.title), style = MaterialTheme.typography.titleMedium)
                    val others = if (joined.size > 1) stringResource(R.string.chal_more_joined, joined.size - 1) else ""
                    Text("${focus.progressText(miles)} · ${focus.statusText()}$others", style = MaterialTheme.typography.bodySmall, color = DA.muted, maxLines = 1)
                } else {
                    Text(stringResource(R.string.chal_take_on_a_challenge), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.chal_open_for, game.challenges.count { it.status != ChallengeStatus.Ended }, game.challenges.lastOrNull()?.challenge?.end?.year ?: ""), style = MaterialTheme.typography.bodySmall, color = DA.muted)
                }
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = DA.muted)
        }
    }
}
