package com.dailyactive.ui.log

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
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import com.dailyactive.AppGraph
import com.dailyactive.data.ActivityType
import com.dailyactive.data.Session
import com.dailyactive.domain.distanceUnit
import com.dailyactive.domain.fromMeters
import com.dailyactive.domain.toMeters
import com.dailyactive.ui.components.ActivityBadge
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.tint
import com.dailyactive.ui.graphViewModel
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.nav.Routes
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideUp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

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
    val existing: Session? = null,
) {
    val durationSec get() = (hours * 60 + minutes) * 60
    val valid get() = typeId != null && durationSec > 0
}

class LogViewModel(private val graph: AppGraph, private val route: Routes.LogSession) : ViewModel() {
    val form = MutableStateFlow(LogForm())

    init {
        viewModelScope.launch {
            val settings = graph.settings.settings.first()
            val existing = if (route.sessionId != 0L) graph.sessions.get(route.sessionId) else null
            form.value = if (existing == null) {
                LogForm(loaded = true, typeId = route.typeId)
            } else {
                val s = existing.session
                val start = Instant.ofEpochMilli(s.startAt).atZone(ZoneId.systemDefault())
                LogForm(
                    loaded = true, id = s.id, typeId = s.typeId,
                    date = start.toLocalDate(), time = start.toLocalTime().withSecond(0).withNano(0),
                    hours = s.durationSec / 3600, minutes = (s.durationSec / 60) % 60,
                    distance = s.distanceM?.let { String.format(Locale.US, "%.2f", fromMeters(it, settings.useMiles)).trimEnd('0').trimEnd('.') } ?: "",
                    notes = s.notes, place = s.place, effort = s.effort, mood = s.mood,
                    photos = existing.photos.map { it.path }, existing = s,
                )
            }
        }
    }

    fun edit(f: (LogForm) -> LogForm) { form.value = f(form.value) }

    fun addPhotos(uris: List<android.net.Uri>) = viewModelScope.launch {
        val paths = uris.mapNotNull { graph.photos.import(it) }
        edit { it.copy(photos = it.photos + paths) }
    }

    fun save(miles: Boolean, type: ActivityType?, done: () -> Unit) = viewModelScope.launch {
        val f = form.value
        if (!f.valid) return@launch
        val startAt = LocalDateTime.of(f.date, f.time).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val meters = f.distance.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 && type?.tracksDistance != false }?.let { toMeters(it, miles) }
        val base = f.existing ?: Session(typeId = f.typeId!!, startAt = startAt, epochDay = 0, durationSec = f.durationSec)
        graph.sessions.save(
            base.copy(
                typeId = f.typeId!!, startAt = startAt, durationSec = f.durationSec, distanceM = meters,
                notes = f.notes.trim(), place = f.place.trim(), effort = f.effort, mood = f.mood,
            ),
            f.photos,
        )
        done()
    }

    fun delete(done: () -> Unit) = viewModelScope.launch {
        val f = form.value
        if (f.id != 0L) {
            graph.sessions.delete(f.id)?.photos?.forEach { graph.photos.delete(it.path) }
        }
        done()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogSessionScreen(nav: Nav, route: Routes.LogSession) {
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    val vm = graphViewModel(key = "log-${route.sessionId}-${route.typeId}") { LogViewModel(it, route) }
    val form by vm.form.collectAsStateWithLifecycle()
    val miles = overview.settings.useMiles
    val types = overview.types.filter { it.enabled || it.id == form.typeId }
    val type = form.typeId?.let { overview.typesById[it] }
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { vm.addPhotos(it) }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Text(if (form.id == 0L) "Log activity" else "Edit activity", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            if (form.id != 0L) ShareSessionButton(form.id)
            if (form.id != 0L) IconButton({ confirmDelete = true }) { Icon(Icons.Rounded.DeleteOutline, "Delete", tint = DA.bad) }
        }
        if (!form.loaded) return@Column

        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Label("Activity")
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
                Label("When")
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Chip(form.date.format(DateTimeFormatter.ofPattern("EEE d MMM yyyy")), Modifier.weight(1f)) { pickDate = true }
                    Chip(form.time.format(DateTimeFormatter.ofPattern("HH:mm")), Modifier.width(96.dp)) { pickTime = true }
                }
                Spacer(Modifier.height(16.dp))
                Label("Duration")
                Spacer(Modifier.height(4.dp))
                Text(
                    buildString { if (form.hours > 0) append("${form.hours} h "); append("${form.minutes} min") },
                    style = MaterialTheme.typography.headlineMedium,
                )
                Text("Hours", style = MaterialTheme.typography.labelMedium, color = DA.muted)
                Slider(
                    form.hours.toFloat(), { v -> vm.edit { it.copy(hours = v.toInt()) } }, valueRange = 0f..12f, steps = 11,
                    colors = sliderColors(),
                )
                Text("Minutes", style = MaterialTheme.typography.labelMedium, color = DA.muted)
                Slider(
                    form.minutes.toFloat(), { v -> vm.edit { it.copy(minutes = (v.toInt() / 5) * 5) } }, valueRange = 0f..55f, steps = 10,
                    colors = sliderColors(),
                )
            }

            if (type?.tracksDistance != false) {
                OutlinedTextField(
                    form.distance, { v -> vm.edit { it.copy(distance = v.filter { c -> c.isDigit() || c == '.' || c == ',' }) } },
                    label = { Text("Distance (${distanceUnit(miles)})") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            OutlinedTextField(
                form.place, { v -> vm.edit { it.copy(place = v) } }, label = { Text("Place (trail, route, gym…)") },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
            )

            DACard(Modifier.fillMaxWidth().scaleUp("log-feel")) {
                Label("Effort${form.effort?.let { " · $it/10" } ?: ""}")
                Slider(
                    (form.effort ?: 5).toFloat(), { v -> vm.edit { it.copy(effort = v.toInt()) } }, valueRange = 1f..10f, steps = 8,
                    colors = sliderColors(DA.sunrise),
                )
                Label("Mood after")
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    listOf("😫", "😕", "🙂", "😄", "🤩").forEachIndexed { i, face ->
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
                form.notes, { v -> vm.edit { it.copy(notes = v) } }, label = { Text("Notes") },
                minLines = 3, modifier = Modifier.fillMaxWidth(),
            )

            Label("Photos")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(form.photos, key = { it }) { path ->
                    Box(Modifier.size(96.dp).scaleUp(path)) {
                        AsyncImage(
                            File(path), null, contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)),
                        )
                        Box(
                            Modifier.align(Alignment.TopEnd).padding(4.dp).size(26.dp).clip(CircleShape).background(Color(0xAA000000))
                                .clickable { vm.edit { it.copy(photos = it.photos - path) } },
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.Close, "Remove photo", Modifier.size(16.dp)) }
                    }
                }
                item {
                    Box(
                        Modifier.size(96.dp).clip(RoundedCornerShape(16.dp)).background(DA.surface)
                            .clickable { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.AddPhotoAlternate, "Add photos", tint = DA.volt) }
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        Button(
            { vm.save(miles, type) { nav.back() } },
            enabled = form.valid,
            colors = ButtonDefaults.buttonColors(containerColor = DA.volt, contentColor = DA.voltInk),
            modifier = Modifier.fillMaxWidth().padding(20.dp).height(56.dp),
        ) { Text(if (form.id == 0L) "Save activity" else "Save changes", style = MaterialTheme.typography.titleMedium) }
    }

    if (pickDate) {
        val state = rememberDatePickerState(form.date.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton({
                    state.selectedDateMillis?.let { ms -> vm.edit { it.copy(date = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()) } }
                    pickDate = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton({ pickDate = false }) { Text("Cancel") } },
        ) { DatePicker(state) }
    }
    if (pickTime) {
        val state = rememberTimePickerState(form.time.hour, form.time.minute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            confirmButton = {
                TextButton({ vm.edit { it.copy(time = LocalTime.of(state.hour, state.minute)) }; pickTime = false }) { Text("OK") }
            },
            dismissButton = { TextButton({ pickTime = false }) { Text("Cancel") } },
            text = { TimePicker(state) },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this activity?") },
            text = { Text("It will be removed from your history, streaks and stats.") },
            confirmButton = { TextButton({ confirmDelete = false; vm.delete { nav.back() } }) { Text("Delete", color = DA.bad) } },
            dismissButton = { TextButton({ confirmDelete = false }) { Text("Cancel") } },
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
