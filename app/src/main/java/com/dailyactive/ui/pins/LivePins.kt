package com.dailyactive.ui.pins

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddLocationAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.R
import com.dailyactive.domain.RouteVertex
import com.dailyactive.platform.tracking.LiveTrack
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.wellness.rememberHaptics
import kotlinx.coroutines.launch

/**
 * The quiet pin button on the recording map. It works offline and while (auto-)paused: all it
 * needs is the last known position, so it waits only for the first GPS fix.
 */
@Composable
internal fun DropPinButton(track: LiveTrack, modifier: Modifier = Modifier) {
    val graph = appGraph()
    val haptics = rememberHaptics()
    var open by rememberSaveable { mutableStateOf(false) }
    var dropped by remember { mutableIntStateOf(0) }
    val position = track.position
    IconButton(
        { open = true }, modifier.pop(dropped, dropped > 0),
        enabled = position != null && !track.saving,
        colors = IconButtonDefaults.iconButtonColors(
            containerColor = DA.bg.copy(alpha = 0.78f), contentColor = DA.text,
            disabledContainerColor = DA.bg.copy(alpha = 0.5f), disabledContentColor = DA.muted,
        ),
    ) { Icon(Icons.Rounded.AddLocationAlt, stringResource(R.string.pins_drop_title)) }
    if (open && position != null) {
        DropPinSheet(onDismiss = { open = false }) { kind, note ->
            dropped++
            haptics.confirm()
            // On the app's scope, so closing the screen right after can't lose the pin.
            graph.scope.launch { graph.pins.drop(kind, note, position, graph.db.pins().lastStagedAltitude()) }
        }
    }
}

/** What the recording map shows: pins dropped so far, and those earlier hikes left along the trail. */
@Composable
internal fun rememberLivePinSet(trail: List<RouteVertex>): MapPinSet {
    val repo = appGraph().pins
    val staged by remember(repo) { repo.observeStaged() }.collectAsStateWithLifecycle(emptyList())
    val earlier = rememberTrailPins(trail)
    val all = remember(staged, earlier) { earlier + staged }
    return rememberMapPinSet(all)
}

/** A pin from this recording can still be changed; one from an earlier hike is only shown. */
@Composable
internal fun LivePinSheet(sheet: PinSheetState) {
    val pin = sheet.open ?: return
    if (pin.sessionId == null) SessionPinSheet(sheet)
    else PinSheet(pin, subtitle = stringResource(R.string.pins_from_earlier), onDismiss = { sheet.open = null })
}

/** The map pins of a saved trail, for its card and its preview before following it. */
@Composable
internal fun rememberTrailPinSet(trail: List<RouteVertex>): MapPinSet = rememberMapPinSet(rememberTrailPins(trail))
