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
import kotlin.math.roundToInt
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.fillMaxSize
import com.varispeed.player.app
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings as AndroidSettings
import androidx.compose.material3.HorizontalDivider

private val SWATCHES = listOf(
    0xFF6C8CFF, 0xFFB48CFF, 0xFFFF6B9A, 0xFFFF7A59, 0xFFFFB340,
    0xFF4CD08A, 0xFF2FC4D8, 0xFF3A8DFF, 0xFFE5E5EA,
).map { it.toInt() }

private val TABS = listOf("Appearance", "Playback", "Effects", "Library", "Backup", "About")

@Composable
fun SettingsScreen(
    store: ThemeStore,
    songCount: Int,
    onRescan: () -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
    onBack: () -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf(0) }
    val luna = LocalLuna.current
    AppBackground(Modifier.pointerInput(Unit) {}) {
        Column(Modifier.systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().titleBar(), verticalAlignment = Alignment.CenterVertically) {
                ProvideTitleColors {
                    TitleIconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                    Text("Settings", style = titleTextStyle())
                }
            }
            Column(Modifier.weight(1f).fillMaxWidth().padding(if (luna.enabled) 6.dp else 0.dp)) {
                AppTabs(TABS, tab, { tab = it })
                // In Luna the page under the tabs is one raised sheet, like an XP properties dialog.
                Column(
                    Modifier.weight(1f).fillMaxWidth().then(if (luna.enabled) Modifier.raisedPanel() else Modifier)
                        .verticalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                ) {
                    when (tab) {
                        0 -> AppearanceTab(store)
                        1 -> PlaybackTab()
                        2 -> EffectsTab()
                        3 -> LibraryTab(songCount, onRescan)
                        4 -> BackupTab(onExport, onImport)
                        else -> AboutTab()
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

@Composable
private fun AppearanceTab(store: ThemeStore) {
    val t = store.theme
    val settings = LocalContext.current.app.settings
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

    if (t.style == ThemeStyle.Aero) {
        Section("Luna look") {
            Text("Panel and button color", style = MaterialTheme.typography.bodyMedium)
            ChipRow(Tone.entries, t.tone, { it.label }) { store.update(t.copy(tone = it)) }
            Text(
                "Match palette tints the grays toward the title bar color, Match accent toward your accent. " +
                    "Classic beige is the original XP look.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text("Bevel", style = MaterialTheme.typography.bodyMedium)
            ChipRow(listOf(0, 1, 2), t.bevel, { BEVELS[it] }) { store.update(t.copy(bevel = it)) }
            Text("Corners", style = MaterialTheme.typography.bodyMedium)
            ChipRow(listOf(0, 1, 2), t.rounding, { CORNERS[it] }) { store.update(t.copy(rounding = it)) }
            ToggleRow("Glossy title and tab bars", t.gloss, { store.update(t.copy(gloss = it)) })
        }
    }

    if (t.style == ThemeStyle.Classic) {
        Section("Dark mode") {
            ToggleRow("True black background", t.amoled, { store.update(t.copy(amoled = it)) }, "Saves power on OLED screens. Dark mode only.")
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
            AppTextField(
                value = hex,
                onChange = { v ->
                    val clean = v.trim().removePrefix("#").uppercase().take(6)
                    hex = clean
                    if (clean.length == 6 && clean.all { it in "0123456789ABCDEF" }) {
                        store.update(t.copy(accent = (0xFF000000 or clean.toLong(16)).toInt()))
                    }
                },
                label = "Hex color (RRGGBB)",
            )
            Text(
                "If a color is too light or dark to read as text, the app shifts it just enough to stay readable.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }

    Section("Layout") {
        ToggleRow("Labels on the tab bar", t.tabLabels, { store.update(t.copy(tabLabels = it)) }, "Off: icons only.")
        ToggleRow("Mini player", settings.showMiniPlayer, { settings.showMiniPlayer = it }, "The now-playing strip above the tab bar.")
        Text("Text size", style = MaterialTheme.typography.bodyMedium)
        ChipRow(listOf(0.85f, 1f, 1.15f, 1.3f), t.textScale, { "${(it * 100f).roundToInt()}%" }) { store.update(t.copy(textScale = it)) }
    }

    Section("Lists") {
        ToggleRow("Show album art", settings.showArt, { settings.showArt = it })
        if (settings.showArt) {
            Text("Art size", style = MaterialTheme.typography.bodyMedium)
            ChipRow(listOf(36, 48, 64, 80), settings.artSize, { "$it" }) { settings.artSize = it }
        }
        ToggleRow("Show play counts and saved speed", settings.showPlayCounts, { settings.showPlayCounts = it })
        Text("Opens on tab", style = MaterialTheme.typography.bodyMedium)
        ChipRow(listOf(0, 1, 2, 3, 4), settings.startTab, { START_TABS[it] }) { settings.startTab = it }
    }
}

private val BEVELS = listOf("Flat", "Subtle", "Full")
private val CORNERS = listOf("Square", "Slight", "Round")

private val START_TABS = listOf("Songs", "Albums", "Artists", "Folders", "Playlists")

@Composable
private fun PlaybackTab() {
    val app = LocalContext.current.app
    val settings = app.settings
    Section("Playback") {
        ToggleRow(
            "One varispeed setting for all songs",
            app.tracker.keepRate, { app.tracker.updateKeepRate(it) },
            "Off: each song remembers its own speed/pitch.",
        )
        ToggleRow(
            "Pause when headphones disconnect",
            settings.pauseOnUnplug,
            { settings.pauseOnUnplug = it; app.player.setHandleAudioBecomingNoisy(it) },
        )
        ToggleRow(
            "Restore the queue when the app starts",
            settings.resumeQueue, { settings.resumeQueue = it },
            "Comes back paused at the same position. Applies from the next launch.",
        )
    }
    Section("Song transitions") {
        Text("Songs always play gapless. Crossfade overlaps the end of one song with the start of the next.", style = MaterialTheme.typography.bodySmall)
        Text("Crossfade length", style = MaterialTheme.typography.bodyMedium)
        ChipRow(listOf(0, 2, 4, 6, 8, 12), settings.crossfadeSeconds, { if (it == 0) "Off" else "$it s" }) { settings.crossfadeSeconds = it }
        Text("Skipping, seeking and repeat-one never crossfade. Uses a little extra CPU while fading.", style = MaterialTheme.typography.bodySmall)
    }
    Section("Play counts") {
        Text("Count a play after listening for", style = MaterialTheme.typography.bodyMedium)
        ChipRow(listOf(10, 20, 30, 60), settings.countAfterSeconds, { "$it s" }) { settings.countAfterSeconds = it }
        Text("Or half the song, if it is shorter. Time is real time, not affected by varispeed.", style = MaterialTheme.typography.bodySmall)
    }
    Section("Sleep timer") {
        ToggleRow(
            "Fade out at the end",
            settings.sleepFade, { settings.sleepFade = it },
            "Off: playback stops abruptly.",
        )
        if (settings.sleepFade) {
            Text("Fade length", style = MaterialTheme.typography.bodyMedium)
            ChipRow(listOf(3, 5, 10, 20, 30), settings.sleepFadeSeconds, { "$it s" }) { settings.sleepFadeSeconds = it }
        }
        Text("Start the timer from the clock button on the Now playing screen.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun LibraryTab(songCount: Int, onRescan: () -> Unit) {
    val ctx = LocalContext.current
    val appSettings = ctx.app.settings
    Section("Artist tags") {
        AppTextField(appSettings.artistSeparators, { appSettings.artistSeparators = it }, "Characters that separate artists")
        Text(
            "A song tagged \"A; B\" has two artists when ; is listed here. Tapping the artist on Now playing then offers a choice, and each artist's page includes the song. Type several characters to use several separators, e.g. ;/ . Leave empty to treat the tag as one artist.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
    Section("Library") {
        Text("$songCount songs found.", style = MaterialTheme.typography.bodyMedium)
        AppButton(onClick = onRescan, Modifier.fillMaxWidth()) { Text("Rescan library") }
        Text(
            "Songs come from Android's media index. New files appear after a rescan.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
    Section("Listening history") {
        Text(
            "Play counts, last played and saved speed are matched by title + artist (ignoring case and accents), " +
                "not by file name. Two files of the same song share one history, and editing a song's title or artist " +
                "in the tag editor moves its history along.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
    Section("Tag editing") {
        val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()
        Text(
            if (granted) "All files access: granted. The tag editor can write to your music files."
            else "All files access: not granted. Needed once so the tag editor can write to your music files.",
            style = MaterialTheme.typography.bodyMedium,
        )
        if (!granted) {
            AppButton(
                onClick = {
                    val i = Intent(AndroidSettings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                    runCatching { ctx.startActivity(i) }.onFailure {
                        ctx.startActivity(Intent(AndroidSettings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                    }
                },
                Modifier.fillMaxWidth(), tonal = true,
            ) { Text("Open permission settings") }
        }
    }
}

@Composable
private fun BackupTab(onExport: () -> Unit, onImport: () -> Unit) {
    Section("Backup") {
        Text(
            "Play counts, saved speeds and playlists live in this app's own database. Export a backup now and then " +
                "so they survive a reinstall or a new phone.",
            style = MaterialTheme.typography.bodySmall,
        )
        AppButton(onClick = onExport, Modifier.fillMaxWidth()) { Text("Export backup") }
        AppButton(onClick = onImport, Modifier.fillMaxWidth()) { Text("Import backup") }
        Text(
            "Importing merges: higher play counts win, newer last-played wins, existing playlists are left alone. " +
                "Backups from earlier versions still import.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun AboutTab() {
    val ctx = LocalContext.current
    val version = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?" }
    Section("MusivaR $version") {
        Text(
            "A local music player with a classic varispeed: speed and pitch move together, like a turntable or tape. " +
                "It resamples the audio (16-tap windowed sinc); there is no time-stretching, so no grains or phasing. " +
                "The slider covers ±12 semitones.",
            style = MaterialTheme.typography.bodySmall,
        )
        HorizontalDivider()
        Text(
            "Pitch readout assumes A4 = 440 Hz: at +1 st the A4 reference becomes 466.2 Hz.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
fun Section(title: String, content: @Composable () -> Unit) {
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
        options.forEach { o -> AppChoice(label(o), o == selected, { onSelect(o) }) }
    }
}
