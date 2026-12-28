package com.dailyactive.ui.ghost

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.R
import com.dailyactive.data.Session
import com.dailyactive.domain.formatDistance
import com.dailyactive.domain.formatElapsed
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.components.CardTone
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.tabular
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.pop

import com.dailyactive.ui.theme.scaleUp
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private fun opponentDate(startAt: Long): String =
    Instant.ofEpochMilli(startAt).atZone(ZoneId.systemDefault()).toLocalDate()
        .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

/** The Options summary's part for a chosen race, or null for the default. */
@Composable
internal fun ghostOptionsSummary(): String? {
    val choice by GhostRace.choice.collectAsStateWithLifecycle()
    return (choice as? GhostChoice.Race)?.let { stringResource(R.string.ghost_options_racing, formatElapsed(it.opponent.durationSec)) }
}

/**
 * "Race a past activity", inside the start screen's folded Options: one row that says what's
 * chosen and opens a sheet of recent recorded routes of [typeId].
 */
@Composable
internal fun GhostStartOption(typeId: String?) {
    val choice by GhostRace.choice.collectAsStateWithLifecycle()
    var open by rememberSaveable { mutableStateOf(false) }
    // A pick belongs to one type: switching type goes back to the default.
    LaunchedEffect(typeId, choice) {
        val current = choice
        if (current is GhostChoice.Race && current.opponent.typeId != typeId) GhostRace.choose(GhostChoice.Auto)
    }
    val summary = when (val current = choice) {
        GhostChoice.Auto -> stringResource(R.string.ghost_race_auto)
        GhostChoice.None -> stringResource(R.string.ghost_race_none)
        is GhostChoice.Race -> stringResource(
            R.string.ghost_race_session, opponentDate(current.opponent.startAt), formatElapsed(current.opponent.durationSec),
        )
    }
    DACard(Modifier.fillMaxWidth().scaleUp("ghost-option"), onClick = { if (typeId != null) open = true }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.ghost_race_past), style = MaterialTheme.typography.titleMedium)
                Text(summary, style = MaterialTheme.typography.bodySmall, color = DA.text2)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = DA.text2)
        }
    }
    if (open && typeId != null) GhostPickerSheet(typeId, choice) { open = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GhostPickerSheet(typeId: String, choice: GhostChoice, onDismiss: () -> Unit) {
    val graph = appGraph()
    val miles by remember(graph) { graph.settings.settings }.collectAsStateWithLifecycle(null)
    val sessions by produceState<List<Session>?>(null, typeId) {
        value = runCatching {
            GhostRoutes.raceable(graph.db, graph.sessions.all.first().map { it.session }, typeId)
        }.getOrDefault(emptyList())
    }
    fun pick(next: GhostChoice) {
        GhostRace.choose(next)
        onDismiss()
    }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = DA.surface) {
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.ghost_race_past), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.ghost_picker_body), style = MaterialTheme.typography.bodySmall, color = DA.text2)
        }
        LazyColumn(
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item("auto") {
                PickerRow(
                    stringResource(R.string.ghost_race_auto), stringResource(R.string.ghost_race_auto_body),
                    choice == GhostChoice.Auto, "ghost-auto",
                ) { pick(GhostChoice.Auto) }
            }
            item("none") {
                PickerRow(stringResource(R.string.ghost_race_none), null, choice == GhostChoice.None, "ghost-none") { pick(GhostChoice.None) }
            }
            val list = sessions
            when {
                list == null -> item("loading") {
                    Text(stringResource(R.string.ghost_picker_loading), Modifier.padding(vertical = 12.dp), color = DA.text2)
                }
                list.isEmpty() -> item("empty") {
                    Text(stringResource(R.string.ghost_picker_empty), Modifier.padding(vertical = 12.dp), color = DA.text2)
                }
                else -> items(list, key = { it.id }) { session ->
                    val selected = (choice as? GhostChoice.Race)?.opponent?.sessionId == session.id
                    val detail = listOfNotNull(
                        formatElapsed(session.durationSec),
                        session.distanceM?.takeIf { it > 0 }?.let { formatDistance(it, miles?.useMiles == true) },
                        session.place.takeIf { it.isNotBlank() },
                    ).joinToString(" · ")
                    PickerRow(opponentDate(session.startAt), detail, selected, "ghost-${session.id}") {
                        pick(GhostChoice.Race(session.asOpponent()))
                    }
                }
            }
        }
    }
}

@Composable
private fun PickerRow(title: String, body: String?, selected: Boolean, id: String, onClick: () -> Unit) {
    DACard(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).scaleUp(id),
        tone = if (selected) CardTone.Normal else CardTone.Quiet,
        onClick = onClick,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = if (selected) DA.volt else DA.text)
                body?.let { Text(it, style = MaterialTheme.typography.bodySmall.tabular(), color = DA.text2) }
            }
            if (selected) Icon(Icons.Rounded.Check, null, tint = DA.volt, modifier = Modifier.pop(selected))
        }
    }
}
