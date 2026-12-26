package com.dailyactive.ui.intervals

import com.dailyactive.ui.i18n.tr
import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.coach.CoachSwitch
import com.dailyactive.coach.IntervalPlaybackControl
import com.dailyactive.coach.SavedInterval
import com.dailyactive.coach.StartCountdown
import com.dailyactive.coach.rememberCoachStore
import com.dailyactive.domain.IntervalPlan
import com.dailyactive.domain.intervalPresets
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideUp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun IntervalEntry(nav: Nav) {
    val playing by IntervalPlaybackControl.state.collectAsStateWithLifecycle()
    DACard(Modifier.fillMaxWidth().scaleUp("interval-entry"), onClick = { nav.intervals() }) {
        Text(if (playing?.phase != null) stringResource(R.string.intv_view_intervals) else stringResource(R.string.intv_interval_training), style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
internal fun IntervalScreen(nav: Nav) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val store = rememberCoachStore()
    val workouts by store.workouts.collectAsStateWithLifecycle(emptyList())
    val prefs by store.preferences.collectAsStateWithLifecycle(initialValue = null)
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    val playing by IntervalPlaybackControl.state.collectAsStateWithLifecycle()
    val startError by IntervalPlaybackControl.startupError.collectAsStateWithLifecycle()
    val types = overview.types.filter { it.enabled }
    var typeId by rememberSaveable { mutableStateOf<String?>(null) }
    val type = types.firstOrNull { it.id == typeId } ?: types.firstOrNull { it.id == "jogging" } ?: types.firstOrNull()
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var values by rememberSaveable { mutableStateOf(intervalPresets.first().fields()) }
    var finalRest by rememberSaveable { mutableStateOf(intervalPresets.first().restAfterLast) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var storageError by rememberSaveable { mutableStateOf<String?>(null) }
    var writing by remember { mutableStateOf(false) }
    var countdown by rememberSaveable { mutableStateOf(false) }
    var notificationAsked by rememberSaveable { mutableStateOf(false) }
    var notified by rememberSaveable {
        mutableStateOf(Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(
            context, Manifest.permission.POST_NOTIFICATIONS,
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED)
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        notificationAsked = true
        notified = it
    }

    fun load(plan: IntervalPlan, id: String? = null) {
        selected = id
        values = plan.fields()
        finalRest = plan.restAfterLast
        storageError = null
    }

    fun edit(index: Int, value: String) {
        values = ArrayList(values).apply { this[index] = value }
    }

    val plan = values.asPlan(finalRest)
    fun start() {
        val workout = plan ?: return
        val activity = type ?: return
        val coaching = prefs ?: return
        IntervalPlaybackControl.start(context, workout, activity.id, coaching, overview.settings.hapticsEnabled)
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back)) }
            Text(stringResource(R.string.intv_interval_training), style = MaterialTheme.typography.titleLarge)
        }
        val active = playing
        if (active != null) {
            IntervalPlayer(nav, active)
        } else {
            LazyColumn(
                Modifier.fillMaxSize().padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item("presets") {
                    Column(Modifier.slideUp("interval-presets"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.intv_presets_eyebrow), style = Eyebrow)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(intervalPresets, key = { it.name }) { preset ->
                                val chosen = plan == preset && selected == null
                                FilterChip(chosen, { load(preset) }, { Text(tr(preset.name)) }, modifier = Modifier.pop(chosen))
                            }
                        }
                    }
                }
                item("workouts") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.intv_saved_workouts), style = Eyebrow)
                        if (workouts.isEmpty()) Text(stringResource(R.string.intv_saved_empty), color = DA.text2)
                        else LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(workouts, key = { it.id }) { saved ->
                                FilterChip(selected == saved.id, { load(saved.plan, saved.id) }, { Text(saved.plan.name) })
                            }
                        }
                    }
                }
                item("editor") {
                    DACard(Modifier.fillMaxWidth().scaleUp("interval-editor")) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.intv_workout_setup), style = MaterialTheme.typography.titleMedium)
                            OutlinedTextField(
                                values[0], { edit(0, it.take(80)) }, label = { Text(stringResource(R.string.intv_workout_name)) },
                                singleLine = true, modifier = Modifier.fillMaxWidth(),
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                DurationField(values[1], stringResource(R.string.intv_warm_up_sec), { edit(1, it) }, Modifier.weight(1f))
                                DurationField(values[5], stringResource(R.string.intv_cool_down_sec), { edit(5, it) }, Modifier.weight(1f))
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                DurationField(values[2], stringResource(R.string.intv_work_sec), { edit(2, it) }, Modifier.weight(1f), min = 1)
                                DurationField(values[3], stringResource(R.string.intv_rest_sec), { edit(3, it) }, Modifier.weight(1f))
                            }
                            DurationField(values[4], stringResource(R.string.intv_rounds), { edit(4, it) }, Modifier.fillMaxWidth(), min = 1, max = 99)
                            CoachSwitch(stringResource(R.string.intv_rest_after_final), finalRest) { finalRest = it }
                            Row {
                                TextButton(
                                    {
                                        val workout = plan ?: return@TextButton
                                        val editing = selected
                                        writing = true
                                        scope.launch {
                                            try {
                                                val id = store.save(workout, editing)
                                                if (selected == editing && values.asPlan(finalRest) == workout) selected = id
                                                storageError = null
                                            } catch (exception: Exception) {
                                                if (exception is CancellationException) throw exception
                                                storageError = appString(R.string.intv_couldnt_save)
                                            } finally {
                                                writing = false
                                            }
                                        }
                                    },
                                    enabled = plan != null && !writing,
                                ) { Text(if (selected == null) stringResource(R.string.intv_save_workout) else stringResource(R.string.intv_update_workout)) }
                                selected?.let { id -> TextButton({ deleting = id }, enabled = !writing) { Text(stringResource(R.string.action_delete)) } }
                            }
                            storageError?.let { Text(it, color = DA.bad) }
                        }
                    }
                }
                item("activity") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.intv_log_as), style = Eyebrow)
                        if (types.isEmpty()) Text(stringResource(R.string.intv_no_types), color = DA.text2)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(types, key = { it.id }) { option ->
                                FilterChip(type?.id == option.id, { typeId = option.id }, { Text(option.name) })
                            }
                        }
                    }
                }
                item("start") {
                    Column(Modifier.padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!notified && !notificationAsked && Build.VERSION.SDK_INT >= 33) {
                            Text(stringResource(R.string.intv_notifications_why), color = DA.text2)
                            TextButton({ permission.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text(stringResource(R.string.track_allow_notifications)) }
                        }
                        startError?.let { Text(it, color = DA.bad) }
                        Button(
                            { if (prefs?.countdown == true) countdown = true else start() },
                            enabled = plan != null && type != null && prefs != null,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.intv_start_intervals)) }
                    }
                }
            }
        }
    }
    if (countdown && playing == null) {
        StartCountdown(cancel = { countdown = false }, start = { countdown = false; start() })
    }
    val remove: SavedInterval? = workouts.firstOrNull { it.id == deleting }
    if (remove != null) {
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.intv_delete_named, remove.plan.name)) },
            confirmButton = {
                TextButton({
                    deleting = null
                    scope.launch {
                        try {
                            store.delete(remove.id)
                            if (selected == remove.id) selected = null
                        } catch (exception: Exception) {
                            if (exception is CancellationException) throw exception
                            storageError = appString(R.string.intv_couldnt_delete)
                        }
                    }
                }) { Text(stringResource(R.string.intv_delete_workout)) }
            },
            dismissButton = { TextButton({ deleting = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun DurationField(
    value: String, label: String, change: (String) -> Unit, modifier: Modifier, min: Int = 0, max: Int = 3600,
) {
    OutlinedTextField(
        value, { change(it.filter(Char::isDigit).take(4)) }, label = { Text(label) },
        modifier = modifier, singleLine = true,
        isError = value.toIntOrNull() !in min..max,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    )
}

private fun IntervalPlan.fields() = arrayListOf(name, warmup.toString(), work.toString(), rest.toString(), rounds.toString(), cooldown.toString())

private fun List<String>.asPlan(finalRest: Boolean): IntervalPlan? {
    val numbers = drop(1).map { it.toIntOrNull() ?: return null }
    return IntervalPlan(first().trim(), numbers[0], numbers[1], numbers[2], numbers[3], numbers[4], finalRest)
        .takeIf { it.valid }
}
