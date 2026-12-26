package com.dailyactive.ui.appearance

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dailyactive.R
import com.dailyactive.data.AppSettings
import com.dailyactive.domain.Accent
import com.dailyactive.domain.AppLanguages
import com.dailyactive.domain.ResolvedTheme
import com.dailyactive.domain.ThemeMode
import com.dailyactive.platform.AppLanguage
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.settings.Group
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Palette
import com.dailyactive.ui.theme.Palettes
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.wellness.rememberHaptics
import kotlinx.coroutines.launch

/** Settings → Appearance: theme, accent colour and app language. Changes apply live. */
@Composable
fun AppearanceSettings(settings: AppSettings, modifier: Modifier = Modifier) {
    val graph = appGraph()
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val mode = ThemeMode.of(settings.theme)
    val accent = Accent.of(settings.accent)
    fun update(f: (AppSettings) -> AppSettings) = scope.launch { graph.settings.update(f) }

    Group(stringResource(R.string.appearance_title), modifier) {
        Text(stringResource(R.string.appearance_theme), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeMode.entries.forEach { option ->
                ThemeOption(
                    option, accent, selected = option == mode, modifier = Modifier.weight(1f),
                ) {
                    haptics.toggle(true)
                    update { it.copy(theme = option.id) }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.appearance_accent), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Accent.entries.forEach { option ->
                AccentSwatch(option, selected = option == accent) {
                    haptics.toggle(true)
                    update { it.copy(accent = option.id) }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        LanguageRow()
    }
}

@Composable
private fun ThemeOption(mode: ThemeMode, accent: Accent, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val label = stringResource(themeLabel(mode))
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier
            .pop(selected, active = selected)
            .clip(shape)
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .padding(2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ThemePreview(
            mode, accent,
            Modifier.fillMaxWidth().aspectRatio(0.72f).clip(shape)
                .border(if (selected) 2.dp else 1.dp, if (selected) DA.volt else DA.line, shape),
        )
        Spacer(Modifier.height(6.dp))
        Text(
            label, style = MaterialTheme.typography.labelMedium, maxLines = 1, textAlign = TextAlign.Center,
            color = if (selected) DA.text else DA.text2,
        )
    }
}

/** A tiny phone: background, two cards and an accent bar, in that theme's own colours. */
@Composable
private fun ThemePreview(mode: ThemeMode, accent: Accent, modifier: Modifier) {
    val half = mode == ThemeMode.System
    val dark = Palettes.of(if (mode == ThemeMode.Amoled) ResolvedTheme.Amoled else ResolvedTheme.Dark, accent)
    val light = Palettes.of(ResolvedTheme.Light, accent)
    val main = if (mode == ThemeMode.Light) light else dark
    Canvas(modifier) {
        fun draw(p: Palette, left: Float, width: Float) {
            drawRect(p.bg, Offset(left, 0f), Size(width, size.height))
            val pad = size.width * 0.12f
            val cardW = size.width - pad * 2
            val r = CornerRadius(size.width * 0.06f)
            clipRect(left, 0f, left + width, size.height) {
                drawRoundRect(p.surface, Offset(pad, size.height * 0.14f), Size(cardW, size.height * 0.26f), r)
                drawRoundRect(p.volt, Offset(pad * 1.6f, size.height * 0.22f), Size(cardW * 0.55f, size.height * 0.05f), r)
                drawRoundRect(p.text2.copy(alpha = 0.6f), Offset(pad * 1.6f, size.height * 0.31f), Size(cardW * 0.35f, size.height * 0.03f), r)
                drawRoundRect(p.surface, Offset(pad, size.height * 0.46f), Size(cardW, size.height * 0.2f), r)
                drawRoundRect(p.surface2, Offset(pad, size.height * 0.72f), Size(cardW, size.height * 0.14f), r)
            }
        }
        if (half) {
            draw(dark, 0f, size.width / 2)
            draw(light, size.width / 2, size.width / 2)
        } else draw(main, 0f, size.width)
    }
}

@Composable
private fun AccentSwatch(accent: Accent, selected: Boolean, onClick: () -> Unit) {
    val color = Color(if (DA.isLight) accent.light else accent.dark)
    val ink = if (DA.isLight) Color.White else Color(0xFF0B0F0D)
    val name = stringResource(accentLabel(accent))
    Box(
        Modifier
            .size(40.dp)
            .pop(selected, active = selected)
            .clip(CircleShape)
            .border(if (selected) 2.dp else 0.dp, if (selected) DA.text else Color.Transparent, CircleShape)
            .padding(4.dp)
            .clip(CircleShape)
            .background(color)
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Icon(Icons.Rounded.Check, contentDescription = null, tint = ink, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun LanguageRow() {
    val activity = LocalActivity.current
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    val current = remember { AppLanguage.current(context) }
    val currentName = languageName(current)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { open = true }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.appearance_language), style = MaterialTheme.typography.titleSmall)
            Text(currentName, style = MaterialTheme.typography.bodySmall, color = DA.muted)
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = DA.muted)
    }
    if (open) {
        var choice by remember { mutableStateOf(current) }
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(stringResource(R.string.appearance_language)) },
            text = {
                Column {
                    AppLanguages.options.forEach { (tag, _) ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                .selectable(choice == tag, role = Role.RadioButton) { choice = tag }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(choice == tag, null, colors = RadioButtonDefaults.colors(selectedColor = DA.volt))
                            Spacer(Modifier.width(10.dp))
                            Text(languageName(tag), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton({
                    open = false
                    if (choice != current && activity != null) AppLanguage.set(activity, choice)
                }) { Text(stringResource(R.string.action_apply), color = DA.volt) }
            },
            dismissButton = { TextButton({ open = false }) { Text(stringResource(R.string.action_cancel), color = DA.text2) } },
        )
    }
}

@Composable
private fun languageName(tag: String): String =
    if (tag.isEmpty()) stringResource(R.string.appearance_language_system)
    else AppLanguages.options.first { it.first == tag }.second

private fun themeLabel(mode: ThemeMode) = when (mode) {
    ThemeMode.Dark -> R.string.theme_dark
    ThemeMode.Amoled -> R.string.theme_amoled
    ThemeMode.Light -> R.string.theme_light
    ThemeMode.System -> R.string.theme_system
}

private fun accentLabel(accent: Accent) = when (accent) {
    Accent.Volt -> R.string.accent_volt
    Accent.Sky -> R.string.accent_sky
    Accent.Sunrise -> R.string.accent_sunrise
    Accent.Rose -> R.string.accent_rose
    Accent.Violet -> R.string.accent_violet
    Accent.Mint -> R.string.accent_mint
}
