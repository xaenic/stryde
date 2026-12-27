package com.dailyactive.ui.track

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.R
import com.dailyactive.domain.suggestedType
import com.dailyactive.platform.tracking.LiveTrack
import com.dailyactive.platform.tracking.Tracking
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.components.ActivityBadge
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.scaleUp

/**
 * "Looks like you're riding": shown when GPS speed clearly doesn't fit the recording's type. One tap
 * switches the whole recording; "Keep" stops asking about that type until the next recording.
 */
@Composable
internal fun MotionOffer(track: LiveTrack, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val types by appGraph().types.all.collectAsStateWithLifecycle(emptyList())
    val declined by Tracking.declinedTypes.collectAsStateWithLifecycle()
    if (track.saving) return
    val available = types.map { it.id }.toSet() - declined
    val suggested = suggestedType(track.typeId, track.motion, available) ?: return
    val type = types.firstOrNull { it.id == suggested } ?: return
    Row(
        modifier.scaleUp("motion-$suggested").clip(RoundedCornerShape(20.dp)).background(DA.bg.copy(alpha = 0.9f))
            .padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ActivityBadge(type, size = 30.dp)
        Text(stringResource(R.string.motion_looks_like, type.name), style = MaterialTheme.typography.labelLarge, color = DA.text)
        TextButton({ Tracking.declineType(suggested) }) { Text(stringResource(R.string.motion_keep), color = DA.text2) }
        TextButton({ Tracking.changeType(context, type.id, type.name) }) { Text(stringResource(R.string.motion_switch), color = DA.volt) }
    }
}
