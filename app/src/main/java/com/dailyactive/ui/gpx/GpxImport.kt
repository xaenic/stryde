package com.dailyactive.ui.gpx

import android.content.ContentResolver
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dailyactive.AppGraph
import com.dailyactive.R
import com.dailyactive.data.ActivityType
import com.dailyactive.data.importGpxSession
import com.dailyactive.data.importGpxTrail
import com.dailyactive.domain.GPX_MAX_POINTS
import com.dailyactive.domain.GpxError
import com.dailyactive.domain.GpxFile
import com.dailyactive.domain.GpxSummary
import com.dailyactive.domain.formatDistance
import com.dailyactive.domain.formatDuration
import com.dailyactive.domain.formatElevation
import com.dailyactive.domain.parseGpx
import com.dailyactive.domain.summary
import com.dailyactive.ui.i18n.appString
import com.dailyactive.ui.session.SessionSnacks
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.pop
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface GpxImportState {
    data object Idle : GpxImportState
    data object Reading : GpxImportState
    data class Failed(val message: String) : GpxImportState
    data class Ready(val file: GpxFile, val summary: GpxSummary, val saving: Boolean = false) : GpxImportState
}

/** Where a finished import landed, so the screen can open it. */
sealed interface GpxImported {
    data class Session(val id: Long) : GpxImported
    data object Trail : GpxImported
}

class GpxImportModel(private val graph: AppGraph) : ViewModel() {
    private val mutable = MutableStateFlow<GpxImportState>(GpxImportState.Idle)
    val state: StateFlow<GpxImportState> = mutable
    private var job: Job? = null

    /** Stream-parses off the main thread; dismissing the dialog cancels a big file part-way. */
    fun read(resolver: ContentResolver, uri: Uri) {
        job?.cancel()
        mutable.value = GpxImportState.Reading
        job = viewModelScope.launch {
            mutable.value = try {
                withContext(Dispatchers.IO) {
                    val running = coroutineContext[Job]
                    val stream = resolver.openInputStream(uri) ?: throw IOException("no stream")
                    val file = stream.buffered().use { parseGpx(it, cancelled = { running?.isActive == false }) }
                    GpxImportState.Ready(file, file.summary())
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: GpxError) {
                GpxImportState.Failed(
                    when (error) {
                        is GpxError.Empty -> appString(R.string.gpx_error_empty)
                        is GpxError.TooLarge -> appString(R.string.gpx_error_too_large, "%,d".format(error.limit))
                        is GpxError.Malformed -> appString(R.string.gpx_error_malformed)
                    },
                )
            } catch (_: Exception) {
                // IOException, SecurityException (revoked grant), or a provider that misbehaves.
                GpxImportState.Failed(appString(R.string.gpx_error_unreadable))
            }
        }
    }

    fun fail(message: String) { mutable.value = GpxImportState.Failed(message) }

    fun dismiss() {
        job?.cancel()
        mutable.value = GpxImportState.Idle
    }

    fun save(asTrail: Boolean, name: String, typeId: String, startAt: Long, durationSec: Int, done: (GpxImported) -> Unit) {
        val ready = mutable.value as? GpxImportState.Ready ?: return
        if (ready.saving) return
        mutable.value = ready.copy(saving = true)
        job = viewModelScope.launch {
            try {
                val label = name.trim().ifEmpty { appString(R.string.gpx_untitled) }
                val result = withContext(Dispatchers.IO) {
                    if (asTrail) {
                        importGpxTrail(graph.db, ready.file, label, typeId)
                        GpxImported.Trail
                    } else {
                        GpxImported.Session(importGpxSession(graph.db, graph.sessions, ready.file, typeId, label, startAt, durationSec))
                    }
                }
                mutable.value = GpxImportState.Idle
                SessionSnacks.message(
                    appString(if (asTrail) R.string.gpx_imported_trail else R.string.gpx_imported_session, label),
                )
                done(result)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                mutable.value = ready.copy(saving = false)
                SessionSnacks.message(appString(R.string.gpx_import_failed))
            }
        }
    }
}

/** The type an import starts on: the user's most-logged distance type. */
internal fun defaultImportType(types: List<ActivityType>, counts: Map<String, Int>): ActivityType? =
    types.filter { it.enabled && it.tracksDistance }.let { usable ->
        usable.maxByOrNull { counts[it.id] ?: 0 }?.takeIf { (counts[it.id] ?: 0) > 0 } ?: usable.firstOrNull()
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GpxImportDialog(
    state: GpxImportState,
    types: List<ActivityType>,
    defaultType: ActivityType?,
    miles: Boolean,
    onDismiss: () -> Unit,
    onSave: (asTrail: Boolean, name: String, typeId: String, startAt: Long, durationSec: Int) -> Unit,
) {
    when (state) {
        GpxImportState.Idle -> return
        GpxImportState.Reading -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.gpx_import_title)) },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(24.dp), color = DA.volt, strokeWidth = 3.dp)
                    Spacer(Modifier.width(16.dp))
                    Text(stringResource(R.string.gpx_reading), color = DA.text2)
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.action_cancel)) } },
        )
        is GpxImportState.Failed -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.gpx_import_title)) },
            text = { Text(state.message, color = DA.text2) },
            confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.action_ok), color = DA.volt) } },
        )
        is GpxImportState.Ready -> ReadyDialog(state, types, defaultType, miles, onDismiss, onSave)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReadyDialog(
    state: GpxImportState.Ready,
    types: List<ActivityType>,
    defaultType: ActivityType?,
    miles: Boolean,
    onDismiss: () -> Unit,
    onSave: (Boolean, String, String, Long, Int) -> Unit,
) {
    val summary = state.summary
    val usable = remember(types) { types.filter { it.enabled && it.tracksDistance } }
    var name by rememberSaveable(state.file) { mutableStateOf(state.file.name.orEmpty()) }
    var asTrail by rememberSaveable(state.file) { mutableStateOf(summary.startMs == null) }
    var typeId by rememberSaveable(state.file) { mutableStateOf(defaultType?.id ?: usable.firstOrNull()?.id.orEmpty()) }
    val zone = ZoneId.systemDefault()
    var day by rememberSaveable(state.file) { mutableLongStateOf(LocalDate.now().toEpochDay()) }
    var minutes by rememberSaveable(state.file) { mutableStateOf("") }
    var pickDay by remember { mutableStateOf(false) }
    val timed = summary.startMs != null && summary.durationSec != null
    val typedMinutes = minutes.trim().toIntOrNull()?.takeIf { it in 1..(24 * 60 * 7) }
    val valid = typeId.isNotEmpty() && !state.saving && (asTrail || timed || typedMinutes != null)
    val chipColors = FilterChipDefaults.filterChipColors(selectedContainerColor = DA.volt, selectedLabelColor = DA.voltInk)

    AlertDialog(
        onDismissRequest = { if (!state.saving) onDismiss() },
        title = { Text(stringResource(R.string.gpx_import_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val facts = listOfNotNull(
                    formatDistance(summary.meters, miles),
                    summary.elevationGainM?.let { formatElevation(it, miles) },
                    summary.durationSec?.let { formatDuration(it) },
                    stringResource(R.string.gpx_points, "%,d".format(state.file.points)),
                )
                Text(facts.joinToString(" · "), style = MaterialTheme.typography.titleSmall, color = DA.text2)
                summary.startMs?.let {
                    Text(
                        Instant.ofEpochMilli(it).atZone(zone).format(com.dailyactive.ui.i18n.localDate("EEEE d MMMM yyyy · HH:mm")),
                        style = MaterialTheme.typography.bodyMedium, color = DA.muted,
                    )
                }
                OutlinedTextField(
                    name, { name = it.take(120) }, label = { Text(stringResource(R.string.gpx_name)) },
                    placeholder = { Text(stringResource(R.string.gpx_untitled)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                Text(stringResource(R.string.gpx_save_as).uppercase(), style = Eyebrow)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(asTrail, { asTrail = true }, { Text(stringResource(R.string.gpx_as_trail)) }, colors = chipColors, modifier = Modifier.pop(asTrail, asTrail))
                    FilterChip(!asTrail, { asTrail = false }, { Text(stringResource(R.string.gpx_as_session)) }, colors = chipColors, modifier = Modifier.pop(asTrail, !asTrail))
                }
                Text(
                    stringResource(if (asTrail) R.string.gpx_as_trail_body else R.string.gpx_as_session_body),
                    style = MaterialTheme.typography.bodySmall, color = DA.muted,
                )
                Text(stringResource(R.string.gpx_activity).uppercase(), style = Eyebrow)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(usable, key = { it.id }) { type ->
                        FilterChip(typeId == type.id, { typeId = type.id }, { Text(type.name) }, colors = chipColors, modifier = Modifier.pop(typeId == type.id, typeId == type.id))
                    }
                }
                if (!asTrail && !timed) {
                    Text(stringResource(R.string.gpx_no_times), style = MaterialTheme.typography.bodySmall, color = DA.sunrise)
                    OutlinedButton({ pickDay = true }, Modifier.fillMaxWidth()) {
                        Text("${stringResource(R.string.gpx_date)}: ${LocalDate.ofEpochDay(day).format(com.dailyactive.ui.i18n.localDate("d MMM yyyy"))}")
                    }
                    OutlinedTextField(
                        minutes, { minutes = it.filter(Char::isDigit).take(5) },
                        label = { Text(stringResource(R.string.gpx_duration_minutes)) },
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.height(2.dp))
            }
        },
        confirmButton = {
            TextButton(
                {
                    val start = summary.startMs.takeIf { timed }
                        ?: LocalDate.ofEpochDay(day).atTime(LocalTime.NOON).atZone(zone).toInstant().toEpochMilli()
                    val duration = summary.durationSec.takeIf { timed } ?: ((typedMinutes ?: 1) * 60)
                    onSave(asTrail, name, typeId, start, duration)
                },
                enabled = valid,
            ) { Text(stringResource(R.string.gpx_import), color = if (valid) DA.volt else DA.muted) }
        },
        dismissButton = { TextButton(onDismiss, enabled = !state.saving) { Text(stringResource(R.string.action_cancel)) } },
    )

    if (pickDay) {
        val picker = rememberDatePickerState(
            initialSelectedDateMillis = LocalDate.ofEpochDay(day).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { pickDay = false },
            confirmButton = {
                TextButton({
                    picker.selectedDateMillis?.let { day = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay() }
                    pickDay = false
                }) { Text(stringResource(R.string.action_apply)) }
            },
            dismissButton = { TextButton({ pickDay = false }) { Text(stringResource(R.string.action_cancel)) } },
        ) { DatePicker(picker) }
    }
}
