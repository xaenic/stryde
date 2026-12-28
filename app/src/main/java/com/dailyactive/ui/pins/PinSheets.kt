package com.dailyactive.ui.pins

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dailyactive.R
import com.dailyactive.data.Pin
import com.dailyactive.domain.PIN_NOTE_MAX
import com.dailyactive.domain.PinKind
import com.dailyactive.ui.i18n.localDate
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.pressClickable
import com.dailyactive.ui.theme.scaleUp
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

/** The seven kinds as a compact grid, four to a row. Tapping one picks it. */
@Composable
internal fun PinKindGrid(selected: PinKind?, modifier: Modifier = Modifier, onPick: (PinKind) -> Unit) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PinKind.entries.chunked(4).forEachIndexed { row, kinds ->
            Row(Modifier.fillMaxWidth()) {
                kinds.forEachIndexed { col, kind ->
                    KindCell(kind, kind == selected, Modifier.weight(1f).scaleUp("pin-kind-${kind.id}", row * 4 + col)) { onPick(kind) }
                }
                repeat(4 - kinds.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun KindCell(kind: PinKind, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val label = stringResource(pinLabelRes(kind))
    val tint = pinTint(kind)
    Column(
        modifier.clip(MaterialTheme.shapes.medium).pressClickable(onClickLabel = label, onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier.size(52.dp).pop(selected).clip(CircleShape).background(if (selected) tint else tint.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) { Icon(pinIcon(kind), null, tint = if (selected) DA.bg else tint, modifier = Modifier.size(24.dp)) }
        Text(
            label, style = MaterialTheme.typography.labelMedium, color = if (selected) DA.text else DA.text2,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun NoteField(note: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        note, { onChange(it.take(PIN_NOTE_MAX)) }, modifier.fillMaxWidth(),
        placeholder = { Text(stringResource(R.string.pins_note_hint)) },
        maxLines = 3,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = DA.volt, cursorColor = DA.volt),
    )
}

/**
 * Picking a kind drops the pin at once, so one tap on the button and one on a kind is all it
 * takes; the note is there for anyone who wants it first.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DropPinSheet(onDismiss: () -> Unit, onDrop: (PinKind, String) -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var note by rememberSaveable { mutableStateOf("") }
    ModalBottomSheet(onDismiss, sheetState = sheet, containerColor = DA.surface) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).navigationBarsPadding().imePadding()) {
            Text(stringResource(R.string.pins_drop_eyebrow), style = Eyebrow)
            Text(stringResource(R.string.pins_drop_title), style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(16.dp))
            PinKindGrid(null) { kind ->
                onDrop(kind, note)
                scope.launch { sheet.hide() }.invokeOnCompletion { onDismiss() }
            }
            Spacer(Modifier.height(16.dp))
            NoteField(note, { note = it })
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.pins_drop_body), style = MaterialTheme.typography.bodySmall, color = DA.muted)
            Spacer(Modifier.height(20.dp))
        }
    }
}

internal fun pinTime(atMillis: Long): String =
    Instant.ofEpochMilli(atMillis).atZone(ZoneId.systemDefault()).format(localDate("EEE d MMM yyyy · HH:mm"))

/**
 * A pin's kind, time and note. With [onSave] and [onDelete] it can be changed: that's only on the
 * pin's own session, never for pins borrowed from other hikes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PinSheet(
    pin: Pin,
    subtitle: String? = null,
    onDismiss: () -> Unit,
    onSave: ((PinKind, String) -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var editing by rememberSaveable(pin.id) { mutableStateOf(false) }
    var kind by rememberSaveable(pin.id) { mutableStateOf(pin.pinKind) }
    var note by rememberSaveable(pin.id) { mutableStateOf(pin.note) }
    var confirmDelete by rememberSaveable(pin.id) { mutableStateOf(false) }
    fun close() {
        scope.launch { sheet.hide() }.invokeOnCompletion { onDismiss() }
    }
    ModalBottomSheet(onDismiss, sheetState = sheet, containerColor = DA.surface) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).navigationBarsPadding().imePadding()) {
            if (editing && onSave != null) {
                Text(stringResource(R.string.pins_edit_title), style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(16.dp))
                PinKindGrid(kind) { kind = it }
                Spacer(Modifier.height(16.dp))
                NoteField(note, { note = it })
                Spacer(Modifier.height(20.dp))
                Button(
                    { onSave(kind, note); close() }, Modifier.fillMaxWidth().height(56.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = DA.volt, contentColor = DA.voltInk),
                ) { Text(stringResource(R.string.action_save), style = MaterialTheme.typography.titleMedium) }
            } else {
                val shown = pin.pinKind
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(48.dp).clip(CircleShape).background(pinTint(shown)),
                        contentAlignment = Alignment.Center,
                    ) { Icon(pinIcon(shown), null, tint = DA.bg, modifier = Modifier.size(24.dp)) }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(pinLabelRes(shown)), style = MaterialTheme.typography.headlineSmall)
                        Text(pinTime(pin.atMillis), style = MaterialTheme.typography.bodyMedium, color = DA.text2)
                    }
                }
                subtitle?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, style = MaterialTheme.typography.labelMedium, color = DA.muted)
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    pin.note.ifBlank { stringResource(R.string.pins_no_note) },
                    style = MaterialTheme.typography.bodyLarge, color = if (pin.note.isBlank()) DA.muted else DA.text,
                )
                if (onSave != null || onDelete != null) {
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (onSave != null) TextButton({ editing = true }) { Text(stringResource(R.string.pins_edit), color = DA.volt) }
                        if (onDelete != null) TextButton({ confirmDelete = true }) { Text(stringResource(R.string.pins_delete), color = DA.bad) }
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
    if (confirmDelete && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.pins_delete_title)) },
            text = { Text(stringResource(R.string.pins_delete_body)) },
            dismissButton = { TextButton({ confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) } },
            confirmButton = {
                TextButton({ confirmDelete = false; onDelete(); close() }) { Text(stringResource(R.string.action_delete), color = DA.bad) }
            },
        )
    }
}
