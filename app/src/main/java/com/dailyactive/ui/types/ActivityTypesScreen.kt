package com.dailyactive.ui.types

import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.data.ActivityType
import com.dailyactive.ui.components.ActivityBadge
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.SectionHeader
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideUp

/** Settings → Activities → Edit types: every type, built-in and custom, plus "New type". */
@Composable
fun ActivityTypesScreen(nav: Nav) {
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    val counts = remember(overview.sessions) { overview.sessions.groupingBy { it.session.typeId }.eachCount() }
    val (builtIns, custom) = overview.types.partition { it.builtIn }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back)) }
            Text(stringResource(R.string.types_activity_types), style = MaterialTheme.typography.titleLarge)
        }
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item("custom-h") { SectionHeader(stringResource(R.string.types_your_types), modifier = Modifier.slideUp("types-custom-h")) }
            if (custom.isEmpty()) {
                item("custom-empty") {
                    Text(
                        stringResource(R.string.types_intro),
                        style = MaterialTheme.typography.bodyMedium, color = DA.text2, modifier = Modifier.slideUp("types-custom-empty"),
                    )
                }
            }
            items(custom, key = { it.id }) { TypeRow(it, counts[it.id] ?: 0) { nav.editActivityType(it.id) } }
            item("builtin-h") { SectionHeader(stringResource(R.string.types_built_in), modifier = Modifier.padding(top = 10.dp).slideUp("types-builtin-h")) }
            items(builtIns, key = { it.id }) { TypeRow(it, counts[it.id] ?: 0) { nav.editActivityType(it.id) } }
        }
        Button(
            { nav.editActivityType() },
            colors = ButtonDefaults.buttonColors(containerColor = DA.volt, contentColor = DA.voltInk),
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(20.dp).height(56.dp),
        ) {
            Icon(Icons.Rounded.Add, null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.types_new_activity_type), style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun TypeRow(type: ActivityType, sessions: Int, onClick: () -> Unit) {
    DACard(Modifier.fillMaxWidth().scaleUp("type-${type.id}"), onClick = onClick, padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ActivityBadge(type, size = 42.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(type.name, style = MaterialTheme.typography.titleMedium)
                val facts = listOfNotNull(
                    "$sessions ${if (sessions == 1) "session" else "sessions"}",
                    if (!type.countsAsActive) stringResource(R.string.types_not_counted) else null,
                    if (!type.tracksDistance) stringResource(R.string.types_no_distance) else null,
                    if (!type.enabled) "hidden" else null,
                )
                Text(facts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = DA.muted)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, stringResource(R.string.types_edit, type.name), tint = DA.muted)
        }
    }
}
