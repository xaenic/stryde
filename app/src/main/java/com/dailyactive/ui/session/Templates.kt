package com.dailyactive.ui.session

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.data.ActivityType
import com.dailyactive.data.Template
import com.dailyactive.domain.formatDistance
import com.dailyactive.domain.formatDuration
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.components.ActivityBadge
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.EmptyState
import com.dailyactive.ui.components.SectionHeader
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideIn
import com.dailyactive.ui.theme.slideUp
import kotlinx.coroutines.launch

/** All templates, oldest first. Home uses this to decide whether to show the row at all. */
@Composable
fun rememberTemplates(): List<Template> {
    val templates by appGraph().templates.all.collectAsStateWithLifecycle(emptyList())
    return templates
}

private fun Template.summary(miles: Boolean) =
    listOfNotNull(formatDuration(durationSec), distanceM?.let { formatDistance(it, miles) }).joinToString(" · ")

/** Home's one-tap logging row. Each card opens the log form prefilled from the template. */
@Composable
fun TemplatesRow(templates: List<Template>, nav: Nav) {
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    Column {
        SectionHeader(stringResource(R.string.session_templates), modifier = Modifier.slideUp("templates-h")) {
            TextButton({ nav.templates() }) { Text(stringResource(R.string.session_manage), color = DA.volt) }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.slideIn("templates-row")) {
            items(templates, key = { it.id }) { t ->
                TemplateCard(t, overview.typesById[t.typeId], overview.settings.useMiles) { nav.logFromTemplate(t.id) }
            }
        }
    }
}

@Composable
private fun TemplateCard(t: Template, type: ActivityType?, miles: Boolean, onClick: () -> Unit) {
    DACard(onClick = onClick, padding = 12.dp, modifier = Modifier.width(196.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ActivityBadge(type, size = 36.dp)
            Spacer(Modifier.width(10.dp))
            Column {
                Text(t.name, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                Text(t.summary(miles), style = MaterialTheme.typography.bodySmall, color = DA.muted, maxLines = 1)
            }
        }
    }
}

@Composable
fun TemplatesScreen(nav: Nav) {
    val graph = appGraph()
    val scope = rememberCoroutineScope()
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    val templates by graph.templates.all.collectAsStateWithLifecycle(null)
    var renaming by remember { mutableStateOf<Template?>(null) }
    var deleting by remember { mutableStateOf<Template?>(null) }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back)) }
            Text(stringResource(R.string.session_templates), style = MaterialTheme.typography.titleLarge)
        }
        val list = templates ?: return@Column
        LazyColumn(
            Modifier.fillMaxSize().navigationBarsPadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (list.isEmpty()) {
                item("empty") {
                    EmptyState(
                        Icons.Rounded.BookmarkBorder, stringResource(R.string.session_no_templates_yet),
                        stringResource(R.string.session_templates_empty_body),
                        Modifier.slideUp("templates-empty"),
                    )
                }
            }
            items(list, key = { it.id }) { t ->
                val type = overview.typesById[t.typeId]
                DACard(Modifier.fillMaxWidth().scaleUp("template-${t.id}"), onClick = { nav.logFromTemplate(t.id) }, padding = 14.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ActivityBadge(type, size = 42.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(t.name, style = MaterialTheme.typography.titleMedium)
                            val extra = listOfNotNull(type?.name, t.summary(overview.settings.useMiles), t.tags.takeIf { it.isNotBlank() }?.replace(",", " · #")?.let { "#$it" })
                            Text(extra.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = DA.muted)
                        }
                        IconButton({ renaming = t }) { Icon(Icons.Rounded.DriveFileRenameOutline, stringResource(R.string.action_rename), tint = DA.text2) }
                        IconButton({ deleting = t }) { Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.action_delete), tint = DA.bad) }
                    }
                }
            }
        }
    }

    renaming?.let { t ->
        TemplateNameDialog(
            initial = t.name, title = stringResource(R.string.session_rename_template), body = null,
            onDismiss = { renaming = null },
            onSave = { name -> renaming = null; scope.launch { graph.templates.rename(t, name) } },
        )
    }
    deleting?.let { t ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.session_delete_template, t.name)) },
            text = { Text(stringResource(R.string.session_delete_template_body)) },
            confirmButton = { TextButton({ deleting = null; scope.launch { graph.templates.delete(t.id) } }) { Text(stringResource(R.string.action_delete), color = DA.bad) } },
            dismissButton = { TextButton({ deleting = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}
