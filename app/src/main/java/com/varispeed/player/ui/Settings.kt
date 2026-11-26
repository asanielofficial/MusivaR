package com.varispeed.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

private val SWATCHES = listOf(
    0xFF6C8CFF, 0xFFB48CFF, 0xFFFF6B9A, 0xFFFF7A59, 0xFFFFB340,
    0xFF4CD08A, 0xFF2FC4D8, 0xFF3A8DFF, 0xFFE5E5EA,
).map { it.toInt() }

@Composable
fun SettingsScreen(
    store: ThemeStore,
    songCount: Int,
    onRescan: () -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
    onBack: () -> Unit,
) {
    val t = store.theme
    AppBackground(Modifier.pointerInput(Unit) {}) {
        Column(Modifier.systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().titleBar(), verticalAlignment = Alignment.CenterVertically) {
                ProvideTitleColors {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                    Text("Settings", style = titleTextStyle())
                }
            }

            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
                Section("Theme") {
                    ChipRow(ThemeMode.entries, t.mode, { it.label }) { store.update(t.copy(mode = it)) }
                    ChipRow(ThemeStyle.entries, t.style, { it.label }) { store.update(t.copy(style = it)) }
                    if (t.style == ThemeStyle.MaterialYou) {
                        Text(
                            "Colors come from your wallpaper (Android 12 and newer). Pick Classic or Luna to choose your own accent.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }

                if (t.style == ThemeStyle.Aero) {
                    Section("Luna palette") {
                        ChipRow(Backdrop.entries, t.backdrop, { it.label }) { store.update(t.copy(backdrop = it)) }
                        Text(
                            "Windows XP style: beveled panels, gradient buttons, blue title bar. Dark mode switches to a charcoal version.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }

                if (t.style != ThemeStyle.MaterialYou) {
                    Section("Accent color") {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            SWATCHES.forEach { c ->
                                val selected = t.accent == c
                                Box(
                                    Modifier.size(38.dp).clip(CircleShape).background(Color(c))
                                        .border(
                                            if (selected) 3.dp else 1.dp,
                                            if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline,
                                            CircleShape,
                                        )
                                        .clickable { store.update(t.copy(accent = c)) },
                                )
                            }
                        }
                        var hex by remember(t.accent) { mutableStateOf("%06X".format(t.accent and 0xFFFFFF)) }
                        OutlinedTextField(
                            value = hex,
                            onValueChange = { v ->
                                val clean = v.trim().removePrefix("#").uppercase().take(6)
                                hex = clean
                                if (clean.length == 6 && clean.all { it in "0123456789ABCDEF" }) {
                                    store.update(t.copy(accent = (0xFF000000 or clean.toLong(16)).toInt()))
                                }
                            },
                            label = { Text("Hex color") },
                            prefix = { Text("#") },
                            singleLine = true,
                        )
                        Text(
                            "If a color is too light or dark to read as text, the app shifts it just enough to stay readable.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }

                Section("Library and backup") {
                    Text(
                        "$songCount songs. Play counts and saved rates live in this app's own database; export a backup now and then so they survive a reinstall.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    AppButton(onClick = onRescan, Modifier.fillMaxWidth()) { Text("Rescan library") }
                    AppButton(onClick = onExport, Modifier.fillMaxWidth()) { Text("Export backup") }
                    AppButton(onClick = onImport, Modifier.fillMaxWidth()) { Text("Import backup") }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    val luna = LocalLuna.current
    val look = if (luna.enabled) Modifier.raisedPanel()
    else Modifier.clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
    Column(
        Modifier.fillMaxWidth().padding(vertical = 6.dp).then(look).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        content()
    }
}

@Composable
private fun <T> ChipRow(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o ->
            FilterChip(selected = o == selected, onClick = { onSelect(o) }, label = { Text(label(o)) })
        }
    }
}
