package com.dailyactive.ui.log

import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import com.dailyactive.ui.track.StartTrackingButton

import com.dailyactive.ui.share.ShareSessionButton
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.FilterChip
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Tune
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import com.dailyactive.AppGraph
import com.dailyactive.data.ActivityType
import com.dailyactive.data.Session
import com.dailyactive.domain.distanceUnit
import com.dailyactive.domain.formatClock
import com.dailyactive.domain.formatTags
import com.dailyactive.domain.parseTags
import com.dailyactive.domain.tagsByUse
import com.dailyactive.domain.fromMeters
import com.dailyactive.domain.toMeters
import com.dailyactive.ui.components.ActivityBadge
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.tint
import com.dailyactive.ui.graphViewModel
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.nav.Routes
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.session.MoodFaces
import com.dailyactive.ui.session.PhotoViewer
import com.dailyactive.ui.session.SessionSnacks
import com.dailyactive.ui.session.photoOrigin
import com.dailyactive.ui.session.rememberPhotoViewer
import com.dailyactive.ui.timer.rememberNow
import com.dailyactive.ui.timer.rememberStopwatch
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideUp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import com.dailyactive.ui.wellness.rememberHaptics

/** Editable form state. Distance is kept as typed text in the user's unit. */
data class LogForm(
    val loaded: Boolean = false,
    val id: Long = 0,
    val typeId: String? = null,
    val date: LocalDate = LocalDate.now(),
    val time: LocalTime = LocalTime.now().withSecond(0).withNano(0),
    val hours: Int = 0,
    val minutes: Int = 30,
    val distance: String = "",
    val notes: String = "",
    val place: String = "",
    val effort: Int? = null,
    val mood: Int? = null,
    val photos: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val existing: Session? = null,
    /** Where the prefill came from ("template name" or "timer"), shown under the title. */
    val prefilledFrom: String? = null,
) {
    val durationSec get() = (hours * 60 + minutes) * 60 + gpsSecondsRemainder
    private val gpsSecondsRemainder get() = existing
        ?.takeIf { it.source == "gps" && it.durationSec / 60 == hours * 60 + minutes }
        ?.let { it.durationSec % 60 } ?: 0
    val valid get() = typeId != null && durationSec > 0
}

/** One-tap durations, in minutes. */
private val DurationPresets = listOf(15, 30, 45, 60, 90)

class LogViewModel(
    private val graph: AppGraph,
    private val route: Routes.LogSession,
    private val prefill: Routes.LogPrefill? = null,
) : ViewModel() {
    val form = MutableStateFlow(LogForm())

    // Records as they were before this save, read while the form is open so saving stays instant.
    private val recordsBefore = viewModelScope.async { graph.records.snapshot() }

    init {
        viewModelScope.launch {
            val settings = graph.settings.settings.first()
            val existing = if (route.sessionId != 0L) graph.sessions.get(route.sessionId) else null
            val template = prefill?.templateId?.takeIf { it != 0L }?.let { graph.templates.get(it) }
            form.value = if (existing == null && template != null) {
                LogForm(
                    loaded = true, typeId = template.typeId,
                    hours = (template.durationSec / 3600).coerceAtMost(12), minutes = (template.durationSec / 60) % 60,
                    distance = template.distanceM?.let { typedDistance(it, settings.useMiles) } ?: "",
                    place = template.place, tags = parseTags(template.tags), prefilledFrom = template.name,
                )
            } else if (existing == null && prefill != null && prefill.startAt > 0) {
                val start = Instant.ofEpochMilli(prefill.startAt).atZone(ZoneId.systemDefault())
                LogForm(
                    loaded = true, typeId = route.typeId,
                    date = start.toLocalDate(), time = start.toLocalTime().withSecond(0).withNano(0),
                    hours = (prefill.durationSec / 3600).coerceAtMost(12), minutes = (prefill.durationSec / 60) % 60,
                    prefilledFrom = "timer",
                ).let { timed ->
                    // No duration means a date picked on the calendar, not the stopwatch: keep the usual 30 min.
                    if (prefill.durationSec > 0) timed else timed.copy(hours = 0, minutes = 30, prefilledFrom = null)
                }
            } else if (existing == null) {
                LogForm(loaded = true, typeId = route.typeId)
            } else {
                val s = existing.session
                val start = Instant.ofEpochMilli(s.startAt).atZone(ZoneId.systemDefault())
                LogForm(
                    loaded = true, id = s.id, typeId = s.typeId,
                    date = start.toLocalDate(), time = start.toLocalTime().withSecond(0).withNano(0),
                    hours = s.durationSec / 3600, minutes = (s.durationSec / 60) % 60,
                    distance = s.distanceM?.let { typedDistance(it, settings.useMiles) } ?: "",
                    notes = s.notes, place = s.place, effort = s.effort, mood = s.mood,
                    photos = existing.photos.sortedBy { it.sortOrder }.map { it.path }, tags = parseTags(s.tags), existing = s,
                )
            }
        }
    }

    private fun typedDistance(meters: Double, miles: Boolean) =
        String.format(Locale.US, "%.2f", fromMeters(meters, miles)).trimEnd('0').trimEnd('.')

    fun edit(f: (LogForm) -> LogForm) { form.value = f(form.value) }

    fun addPhotos(uris: List<android.net.Uri>) = viewModelScope.launch {
        val paths = uris.mapNotNull { graph.photos.import(it) }
        edit { it.copy(photos = it.photos + paths) }
    }

    fun save(miles: Boolean, type: ActivityType?, done: () -> Unit) = viewModelScope.launch {
        val f = form.value
        if (!f.valid) return@launch
        val typedStart = LocalDateTime.of(f.date, f.time)
        val zone = ZoneId.systemDefault()
        val gps = f.existing?.takeIf { it.source == "gps" }
        val originalStart = gps?.startAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDateTime() }
        val startAt = if (gps != null && originalStart?.withSecond(0)?.withNano(0) == typedStart) gps.startAt
            else typedStart.atZone(zone).toInstant().toEpochMilli()
        val originalDistance = gps?.distanceM?.takeIf { type?.tracksDistance != false && typedDistance(it, miles) == f.distance }
        val meters = originalDistance ?: f.distance.replace(',', '.').toDoubleOrNull()
            ?.takeIf { it > 0 && type?.tracksDistance != false }?.let { toMeters(it, miles) }
        val base = f.existing ?: Session(typeId = f.typeId!!, startAt = startAt, epochDay = 0, durationSec = f.durationSec)
        val savedId = graph.sessions.save(
            base.copy(
                typeId = f.typeId!!, startAt = startAt, durationSec = f.durationSec, distanceM = meters,
                notes = f.notes.trim(), place = f.place.trim(), effort = f.effort, mood = f.mood,
                tags = formatTags(f.tags),
            ),
            f.photos,
        )
        graph.garage.commit(f.id, savedId, f.typeId)
        val before = recordsBefore.await()
        graph.scope.launch { graph.records.checkSaved(savedId, before) }
        done()
    }

    /** Deletes with an Undo snackbar; photo files go only once undo has expired. */
    fun delete(label: String, done: () -> Unit) {
        val f = form.value
        if (f.id != 0L) SessionSnacks.delete(graph, f.id, label)
        done()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogSessionScreen(nav: Nav, route: Routes.LogSession, prefill: Routes.LogPrefill? = null) {
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    val vm = graphViewModel(key = "log-${route.sessionId}-${route.typeId}-$prefill") { LogViewModel(it, route, prefill) }
    val form by vm.form.collectAsStateWithLifecycle()
    val miles = overview.settings.useMiles
    val types = overview.types.filter { it.enabled || it.id == form.typeId }
    val type = form.typeId?.let { overview.typesById[it] }
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    val justFinished by com.dailyactive.platform.tracking.Tracking.justFinished.collectAsStateWithLifecycle()
    val freshRecording = form.id != 0L && form.id == justFinished && form.existing?.source == "gps"
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { vm.addPhotos(it) }
    val viewer = rememberPhotoViewer()
    val haptics = rememberHaptics()
    val knownTags = remember(overview.sessions) { tagsByUse(overview.sessions.map { it.session.tags }) }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back)) }
                Column(Modifier.weight(1f)) {
                    Text(if (form.id == 0L) stringResource(R.string.log_title) else stringResource(R.string.log_edit_activity), style = MaterialTheme.typography.titleLarge)
                    form.prefilledFrom?.let {
                        Text(if (it == "timer") stringResource(R.string.log_from_timer) else stringResource(R.string.log_from_template, it), style = MaterialTheme.typography.labelMedium, color = DA.muted)
                    }
                }
                if (form.id != 0L) ShareSessionButton(form.id)
                if (form.id == 0L && form.prefilledFrom == null) {
                    IconButton({ nav.timer() }) { Icon(Icons.Rounded.Timer, stringResource(R.string.log_start_timer), tint = DA.text2) }
                }
                if (form.loaded && form.id == 0L) StartTrackingButton(nav, form.typeId, inHeader = true)
                if (form.id != 0L) IconButton({ confirmDelete = true }) { Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.action_delete), tint = DA.bad) }
            }
            if (!form.loaded) return@Column

            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // A running timer is worth showing; the way to start one is the header's timer icon.
                if (form.id == 0L && form.prefilledFrom == null) StartTimerCard(onClick = { nav.timer() })
                Label(stringResource(R.string.home_activity))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.slideUp("log-types")) {
                    items(types, key = { it.id }) { t ->
                        val selected = t.id == form.typeId
                        Column(
                            Modifier.clip(RoundedCornerShape(18.dp))
                                .background(if (selected) t.tint.copy(alpha = 0.18f) else DA.surface)
                                .clickable { vm.edit { it.copy(typeId = t.id) } }
                                .padding(horizontal = 14.dp, vertical = 12.dp)
                                .pop(selected, selected),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            ActivityBadge(t, size = 40.dp)
                            Spacer(Modifier.height(6.dp))
                            Text(t.name, style = MaterialTheme.typography.labelMedium, color = if (selected) DA.text else DA.text2)
                        }
                    }
                }

                DACard(Modifier.fillMaxWidth().scaleUp("log-when")) {
                    Label(stringResource(R.string.log_when))
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Chip(form.date.format(com.dailyactive.ui.i18n.localDate("EEE d MMM yyyy")), Modifier.weight(1f)) { pickDate = true }
                        Chip(form.time.format(com.dailyactive.ui.i18n.localDate("HH:mm")), Modifier.width(96.dp)) { pickTime = true }
                    }
                    Spacer(Modifier.height(16.dp))
                    Label(stringResource(R.string.log_duration))
                    Spacer(Modifier.height(4.dp))
                    Text(
                        buildString {
                            if (form.hours > 0) append("${form.hours} h ")
                            append(stringResource(R.string.settings_minutes_value, form.minutes))
                            if (form.existing?.source == "gps" && form.durationSec % 60 > 0) append(stringResource(R.string.log_seconds_suffix, form.durationSec % 60))
                        },
                        style = MaterialTheme.typography.headlineMedium,
                    )
                    // Most sessions are a round number: one tap. The sliders are there for anything else.
                    val total = form.hours * 60 + form.minutes
                    var custom by rememberSaveable { mutableStateOf(total !in DurationPresets) }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        DurationPresets.forEach { m ->
                            val on = !custom && total == m
                            FilterChip(
                                on, { custom = false; vm.edit { it.copy(hours = m / 60, minutes = m % 60) } },
                                { Text(if (m < 60) "$m" else "${m / 60}h" + if (m % 60 > 0) "${m % 60}" else "") },
                                Modifier.pop(on, on),
                            )
                        }
                        FilterChip(custom, { custom = !custom }, { Icon(Icons.Rounded.Tune, stringResource(R.string.log_duration), Modifier.size(18.dp)) })
                    }
                    if (custom) Column(Modifier.slideUp("log-custom-duration")) {
                        Text(stringResource(R.string.log_hours), style = MaterialTheme.typography.labelMedium, color = DA.muted)
                        Slider(
                            form.hours.toFloat(), { v -> vm.edit { it.copy(hours = v.toInt()) } }, valueRange = 0f..12f, steps = 11,
                            colors = sliderColors(),
                        )
                        Text(stringResource(R.string.log_minutes), style = MaterialTheme.typography.labelMedium, color = DA.muted)
                        Slider(
                            form.minutes.toFloat(), { v -> vm.edit { it.copy(minutes = (v.toInt() / 5) * 5) } }, valueRange = 0f..55f, steps = 10,
                            colors = sliderColors(),
                        )
                    }
                }

                if (type?.tracksDistance != false) {
                    OutlinedTextField(
                        form.distance, { v -> vm.edit { it.copy(distance = v.filter { c -> c.isDigit() || c == '.' || c == ',' }) } },
                        label = { Text(stringResource(R.string.log_distance, distanceUnit(miles))) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                // Only shows for types with a vehicle (rides), where picking one matters.
                com.dailyactive.ui.garage.SessionGaragePicker(form.id, form.typeId, form.existing)
                // Place, effort, mood, notes, tags and photos are optional: folded until wanted,
                // and open already when editing a session that has any of them.
                var details by rememberSaveable(form.id) {
                    mutableStateOf(
                        form.place.isNotBlank() || form.notes.isNotBlank() || form.effort != null || form.mood != null ||
                            form.tags.isNotEmpty() || form.photos.isNotEmpty(),
                    )
                }
                if (!details) {
                    TextButton({ details = true }, Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.log_add_details))
                    }
                } else Column(Modifier.slideUp("log-details"), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    OutlinedTextField(
                        form.place, { v -> vm.edit { it.copy(place = v) } }, label = { Text(stringResource(R.string.log_place_hint)) },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )

                    DACard(Modifier.fillMaxWidth().scaleUp("log-feel")) {
                        Label(stringResource(R.string.log_effort, form.effort?.let { " · $it/10" } ?: ""))
                        Slider(
                            (form.effort ?: 5).toFloat(), { v -> vm.edit { it.copy(effort = v.toInt()) } }, valueRange = 1f..10f, steps = 8,
                            colors = sliderColors(DA.sunrise),
                        )
                        Label(stringResource(R.string.log_mood_after))
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            MoodFaces.forEachIndexed { i, face ->
                                val value = i + 1
                                val selected = form.mood == value
                                Box(
                                    Modifier.size(48.dp).clip(CircleShape)
                                        .background(if (selected) DA.volt.copy(alpha = 0.2f) else Color.Transparent)
                                        .clickable { vm.edit { it.copy(mood = if (selected) null else value) } }
                                        .pop(selected, selected),
                                    contentAlignment = Alignment.Center,
                                ) { Text(face, style = MaterialTheme.typography.headlineSmall) }
                            }
                        }
                    }

                    OutlinedTextField(
                        form.notes, { v -> vm.edit { it.copy(notes = v) } }, label = { Text(stringResource(R.string.log_notes)) },
                        minLines = 3, modifier = Modifier.fillMaxWidth(),
                    )

                    Label(stringResource(R.string.log_tags))
                    TagInput(form.tags, knownTags, onChange = { tags -> vm.edit { it.copy(tags = tags) } })

                    Label(stringResource(R.string.log_photos))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(form.photos, key = { it }) { path ->
                            Box(Modifier.size(96.dp).scaleUp(path)) {
                                AsyncImage(
                                    File(path), stringResource(R.string.log_photo), contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize().photoOrigin(viewer, path).clip(RoundedCornerShape(16.dp))
                                        .clickable { viewer.show(form.photos, form.photos.indexOf(path)) },
                                )
                                Box(
                                    Modifier.align(Alignment.TopEnd).padding(4.dp).size(26.dp).clip(CircleShape).background(Color(0xAA000000))
                                        .clickable { vm.edit { it.copy(photos = it.photos - path) } },
                                    contentAlignment = Alignment.Center,
                                ) { Icon(Icons.Rounded.Close, stringResource(R.string.log_remove_photo), Modifier.size(16.dp)) }
                            }
                        }
                        item {
                            Box(
                                Modifier.size(96.dp).clip(RoundedCornerShape(16.dp)).background(DA.surface)
                                    .clickable { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                                contentAlignment = Alignment.Center,
                            ) { Icon(Icons.Rounded.AddPhotoAlternate, stringResource(R.string.log_add_photos), tint = DA.volt) }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }

            Button(
                { haptics.confirm(); vm.save(miles, type) { nav.back() } },
                enabled = form.valid,
                colors = ButtonDefaults.buttonColors(containerColor = DA.volt, contentColor = DA.voltInk),
                modifier = Modifier.fillMaxWidth().padding(20.dp).height(56.dp),
            ) { Text(if (form.id == 0L) stringResource(R.string.log_save_activity) else stringResource(R.string.log_save_changes), style = MaterialTheme.typography.titleMedium) }
            if (freshRecording) com.dailyactive.ui.track.DiscardFinishedButton(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp)) { confirmDiscard = true }
        }
        PhotoViewer(viewer)
    }

    if (pickDate) {
        val state = rememberDatePickerState(form.date.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton({
                    state.selectedDateMillis?.let { ms -> vm.edit { it.copy(date = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()) } }
                    pickDate = false
                }) { Text(stringResource(R.string.action_ok)) }
            },
            dismissButton = { TextButton({ pickDate = false }) { Text(stringResource(R.string.action_cancel)) } },
        ) { DatePicker(state) }
    }
    if (pickTime) {
        val state = rememberTimePickerState(form.time.hour, form.time.minute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            confirmButton = {
                TextButton({ vm.edit { it.copy(time = LocalTime.of(state.hour, state.minute)) }; pickTime = false }) { Text(stringResource(R.string.action_ok)) }
            },
            dismissButton = { TextButton({ pickTime = false }) { Text(stringResource(R.string.action_cancel)) } },
            text = { TimePicker(state) },
        )
    }
    if (confirmDiscard) com.dailyactive.ui.track.DiscardFinishedSheet(form.id, { confirmDiscard = false }) { nav.back() }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.log_delete_this_activity)) },
            text = { Text(stringResource(R.string.log_delete_body)) },
            confirmButton = { TextButton({ confirmDelete = false; vm.delete(type?.name ?: appString(R.string.home_activity)) { nav.back() } }) { Text(stringResource(R.string.action_delete), color = DA.bad) } },
            dismissButton = { TextButton({ confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun Label(text: String) = Text(text.uppercase(), style = Eyebrow)

@Composable
private fun Chip(text: String, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(14.dp)).background(DA.surface2).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
    ) { Text(text, style = MaterialTheme.typography.titleSmall) }
}

@Composable
private fun sliderColors(color: Color = DA.volt) = SliderDefaults.colors(
    thumbColor = color, activeTrackColor = color, inactiveTrackColor = DA.surface3,
    activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent,
)

/** The running stopwatch, so a timed session can be picked up from here. Nothing when no timer runs. */
@Composable
private fun StartTimerCard(onClick: () -> Unit) {
    val watch = rememberStopwatch()
    val now = rememberNow(watch.running, smooth = false)
    if (!watch.active) return
    DACard(Modifier.fillMaxWidth().scaleUp("log-timer"), onClick = onClick, padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(DA.volt.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Timer, null, tint = DA.volt)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(if (watch.active) stringResource(R.string.log_timer_running, formatClock(watch.elapsedMs(now))) else stringResource(R.string.log_start_timer), style = MaterialTheme.typography.titleMedium)
                Text(
                    if (watch.active) stringResource(R.string.log_timer_running_hint) else stringResource(R.string.log_timer_hint),
                    style = MaterialTheme.typography.bodySmall, color = DA.muted,
                )
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = DA.muted)
        }
    }
}
