package com.dailyactive.ui.types

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.dailyactive.AppGraph
import com.dailyactive.data.ActivityType
import com.dailyactive.domain.TypeSwatches
import com.dailyactive.domain.canDelete
import com.dailyactive.domain.canEditFlags
import com.dailyactive.domain.newTypeId
import com.dailyactive.domain.nextSortOrder
import com.dailyactive.ui.components.ActivityBadge
import com.dailyactive.ui.components.ActivityIcons
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.graphViewModel
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideUp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

data class TypeDraft(
    val loaded: Boolean = false,
    val original: ActivityType? = null,
    val name: String = "",
    val icon: String = "bolt",
    val color: Long = TypeSwatches.all.first(),
    val countsAsActive: Boolean = true,
    val tracksDistance: Boolean = true,
) {
    val isNew get() = original == null
    val builtIn get() = original?.builtIn == true
    val valid get() = name.isNotBlank()

    /** What the badge previews and what gets saved. */
    fun toType(id: String = original?.id ?: "", sortOrder: Int = original?.sortOrder ?: 0) = (original ?: ActivityType(id, "", "", 0)).copy(
        id = id, name = name.trim(), icon = icon, color = color, sortOrder = sortOrder,
        countsAsActive = if (original?.canEditFlags() == false) original.countsAsActive else countsAsActive,
        tracksDistance = if (original?.canEditFlags() == false) original.tracksDistance else tracksDistance,
    )
}

class EditTypeViewModel(private val graph: AppGraph, private val id: String) : ViewModel() {
    val draft = MutableStateFlow(TypeDraft())

    init {
        viewModelScope.launch {
            val type = if (id.isEmpty()) null else graph.types.all.first().firstOrNull { it.id == id }
            draft.value = if (type == null) TypeDraft(loaded = true) else TypeDraft(
                loaded = true, original = type, name = type.name, icon = type.icon, color = type.color,
                countsAsActive = type.countsAsActive, tracksDistance = type.tracksDistance,
            )
        }
    }

    fun edit(f: (TypeDraft) -> TypeDraft) { draft.value = f(draft.value) }

    fun save(done: () -> Unit) = viewModelScope.launch {
        val d = draft.value
        if (!d.valid) return@launch
        val all = graph.types.all.first()
        val type = if (d.isNew) d.toType(id = newTypeId(d.name, all.map { it.id }.toSet()), sortOrder = nextSortOrder(all)).copy(enabled = true)
        else d.toType()
        graph.types.save(type)
        done()
    }

    fun delete(done: () -> Unit) = viewModelScope.launch {
        val original = draft.value.original ?: return@launch
        if (original.canDelete()) graph.types.delete(original)
        done()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditActivityTypeScreen(nav: Nav, id: String) {
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    val vm = graphViewModel(key = "type-$id") { EditTypeViewModel(it, id) }
    val d by vm.draft.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf(false) }
    val tint = Color(d.color)

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back)) }
            Text(if (d.isNew) stringResource(R.string.types_new_activity_type) else stringResource(R.string.types_edit_activity_type), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            if (d.original?.canDelete() == true) IconButton({ confirmDelete = true }) { Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.types_delete_type), tint = DA.bad) }
        }
        if (!d.loaded) return@Column

        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Live preview: the badge pops whenever the icon or colour changes.
            Row(Modifier.fillMaxWidth().slideUp("type-preview"), verticalAlignment = Alignment.CenterVertically) {
                ActivityBadge(d.toType(), size = 72.dp, modifier = Modifier.pop(d.icon to d.color))
                Spacer(Modifier.width(16.dp))
                Column {
                    Text(d.name.ifBlank { stringResource(R.string.types_your_activity) }, style = MaterialTheme.typography.headlineSmall, color = if (d.name.isBlank()) DA.muted else DA.text)
                    Text(if (d.builtIn) stringResource(R.string.types_built_in_type) else stringResource(R.string.types_custom_type), style = MaterialTheme.typography.labelMedium, color = tint)
                }
            }

            OutlinedTextField(
                d.name, { v -> vm.edit { it.copy(name = v.take(40)) } }, label = { Text(stringResource(R.string.session_name)) },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
            )

            DACard(Modifier.fillMaxWidth().scaleUp("type-icons")) {
                Text(stringResource(R.string.types_icon_eyebrow), style = Eyebrow)
                Spacer(Modifier.height(10.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActivityIcons.forEach { (key, icon) ->
                        val selected = key == d.icon
                        Box(
                            Modifier.size(48.dp).pop(selected, selected).clip(CircleShape)
                                .background(if (selected) tint.copy(alpha = 0.22f) else DA.surface2)
                                .then(if (selected) Modifier.border(2.dp, tint, CircleShape) else Modifier)
                                .clickable { vm.edit { it.copy(icon = key) } },
                            contentAlignment = Alignment.Center,
                        ) { Icon(icon, key, tint = if (selected) tint else DA.text2, modifier = Modifier.size(24.dp)) }
                    }
                }
            }

            DACard(Modifier.fillMaxWidth().scaleUp("type-colours")) {
                Text(stringResource(R.string.types_colour_eyebrow), style = Eyebrow)
                Spacer(Modifier.height(10.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TypeSwatches.all.forEach { swatch ->
                        val selected = swatch == d.color
                        Box(
                            Modifier.size(44.dp).pop(selected, selected).clip(CircleShape)
                                .then(if (selected) Modifier.border(2.dp, DA.text, CircleShape) else Modifier)
                                .padding(if (selected) 5.dp else 0.dp).clip(CircleShape).background(Color(swatch))
                                .clickable { vm.edit { it.copy(color = swatch) } },
                            contentAlignment = Alignment.Center,
                        ) { if (selected) Icon(Icons.Rounded.Check, stringResource(R.string.types_selected), tint = DA.bg, modifier = Modifier.size(20.dp)) }
                    }
                }
            }

            DACard(Modifier.fillMaxWidth().scaleUp("type-flags")) {
                Text(stringResource(R.string.types_counting_eyebrow), style = Eyebrow)
                Spacer(Modifier.height(6.dp))
                val locked = d.builtIn
                Toggle(
                    stringResource(R.string.types_counts_as_active), stringResource(R.string.types_counts_as_active_body),
                    d.countsAsActive, enabled = !locked,
                ) { on -> vm.edit { it.copy(countsAsActive = on) } }
                Toggle(
                    stringResource(R.string.types_tracks_distance), stringResource(R.string.types_tracks_distance_body),
                    d.tracksDistance, enabled = !locked,
                ) { on -> vm.edit { it.copy(tracksDistance = on) } }
                if (locked) {
                    Spacer(Modifier.height(4.dp))
                    Text(stringResource(R.string.types_built_in_note), style = MaterialTheme.typography.bodySmall, color = DA.muted)
                }
            }
            Spacer(Modifier.height(4.dp))
        }

        Button(
            { vm.save { nav.back() } },
            enabled = d.valid,
            colors = ButtonDefaults.buttonColors(containerColor = DA.volt, contentColor = DA.voltInk),
            modifier = Modifier.fillMaxWidth().padding(20.dp).height(56.dp),
        ) { Text(if (d.isNew) stringResource(R.string.types_add_type) else stringResource(R.string.log_save_changes), style = MaterialTheme.typography.titleMedium) }
    }

    if (confirmDelete) {
        val used = overview.sessions.count { it.session.typeId == id }
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.types_delete_named, d.original?.name.orEmpty())) },
            text = {
                Text(
                    if (used == 0) stringResource(R.string.types_unused)
                    else pluralStringResource(R.plurals.types_delete_used, used, used),
                )
            },
            confirmButton = { TextButton({ confirmDelete = false; vm.delete { nav.back() } }) { Text(stringResource(R.string.action_delete), color = DA.bad) } },
            dismissButton = { TextButton({ confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun Toggle(title: String, body: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = if (enabled) DA.text else DA.muted)
            Text(body, style = MaterialTheme.typography.bodySmall, color = DA.muted)
        }
        Switch(
            checked, onChange, enabled = enabled,
            colors = SwitchDefaults.colors(checkedTrackColor = DA.volt, checkedThumbColor = DA.voltInk),
            modifier = Modifier.pop(checked, enabled),
        )
    }
}
