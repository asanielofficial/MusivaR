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
import com.varispeed.player.ytdl.Ytdl
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings as AndroidSettings

private val TABS = listOf("Appearance", "Playback", "Effects", "Library", "Downloads", "Backup", "About")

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
                        4 -> if (LocalContext.current.app.settings.offlineMode) Text("Offline mode is on, so downloading is switched off. Turn it off under Library → Offline mode.", style = MaterialTheme.typography.bodyMedium) else DownloadsTab()
                        5 -> BackupTab(onExport, onImport)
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
    val app = LocalContext.current.app
    Section("Theme") {
        Text("Mode", style = MaterialTheme.typography.bodyMedium)
        ChipRow(ThemeMode.entries, t.mode, { it.label }) { store.update(t.copy(mode = it)); app.widgetUpdater.refresh() }
        Text("Theme", style = MaterialTheme.typography.bodyMedium)
        ChipRow(ThemeStyle.entries, if (t.customId.isEmpty()) t.style else null, { it?.label.orEmpty() }) { it?.let { st -> store.update(t.copy(style = st, customId = "", custom = null)); app.widgetUpdater.refresh() } }
        if (t.style == ThemeStyle.Material) {
            Text(
                "Material You takes its colours from your wallpaper on Android 12 and newer (a standard purple palette on older versions). Pick a Color below to override the accent.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Text("Color", style = MaterialTheme.typography.bodyMedium)
        ChipRow(ThemeColours.all, ThemeColours.find(t.colour), { it.label }) { store.update(t.copy(colour = it.id)); app.widgetUpdater.refresh() }
        Text(
            "Color changes the highlights, title bars and borders of any theme. Each theme has a light and a dark version. The choice applies everywhere at once, including the home-screen widget.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
    CustomThemeSection(store)
    Section("Preview") { ThemePreview() }

    Section("Layout") {
        ToggleRow("Labels on the tab bar", t.tabLabels, { store.update(t.copy(tabLabels = it)) }, "Off: icons only.")
        ToggleRow("Mini player", settings.showMiniPlayer, { settings.showMiniPlayer = it }, "The now-playing strip above the tab bar.")
        Text("Text size", style = MaterialTheme.typography.bodyMedium)
        ChipRow(listOf(0.85f, 1f, 1.15f, 1.3f), t.textScale, { "${(it * 100f).roundToInt()}%" }) { store.update(t.copy(textScale = it)) }
        Text("Typeface", style = MaterialTheme.typography.bodyMedium)
        ChipRow(FONTS, FONTS.firstOrNull { it.first == t.font } ?: FONTS.first(), { it.second }) { store.update(t.copy(font = it.first)) }
        Text("List spacing", style = MaterialTheme.typography.bodyMedium)
        ChipRow(listOf(0, 1, 2), settings.rowDensity, { listOf("Compact", "Normal", "Roomy")[it] }) { settings.rowDensity = it }
    }

    Section("Tabs") { TabLayoutEditor() }

    Section("Now Playing") {
        Text("Cover size", style = MaterialTheme.typography.bodyMedium)
        ChipRow(listOf(60, 75, 90, 100), settings.npCoverPercent, { "$it%" }) { settings.npCoverPercent = it }
        ToggleRow("Lyrics button", settings.npShowLyricsButton, { settings.npShowLyricsButton = it })
        ToggleRow("Sleep timer button", settings.npShowSleepButton, { settings.npShowSleepButton = it })
        ToggleRow("Shuffle and repeat buttons", settings.npShowShuffleRepeat, { settings.npShowShuffleRepeat = it })
        ToggleRow("Speed and effects panel", settings.npShowEffects, { settings.npShowEffects = it }, "The varispeed dropdown under the buttons.")
        ToggleRow("Elapsed and total time", settings.npShowSeekTimes, { settings.npShowSeekTimes = it })
    }

    Section("Lists") {
        ToggleRow("Show album art", settings.showArt, { settings.showArt = it })
        if (settings.showArt) {
            Text("Art size", style = MaterialTheme.typography.bodyMedium)
            ChipRow(listOf(36, 48, 64, 80), settings.artSize, { "$it" }) { settings.artSize = it }
        }
        ToggleRow("Show play counts and saved speed", settings.showPlayCounts, { settings.showPlayCounts = it })
    }
}

/** Reorder, hide and choose the first of the bottom tabs. */
@Composable
private fun TabLayoutEditor() {
    val settings = LocalContext.current.app.settings
    val order = remember(settings.tabOrder) {
        val first = settings.tabOrder.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in 0..6 }.distinct()
        first + (0..6).filter { it !in first }
    }
    val hidden = settings.tabHidden.split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()
    fun save(o: List<Int>, h: Set<Int>) { settings.tabOrder = o.joinToString(","); settings.tabHidden = h.joinToString(",") }
    Text("Move tabs up or down and switch off the ones you don't use. At least one stays on.", style = MaterialTheme.typography.bodySmall)
    order.forEachIndexed { i, id ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(START_TABS[id], Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium.copy(color = if (id in hidden) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f) else MaterialTheme.colorScheme.onSurface))
            AppButton(onClick = { if (i > 0) save(order.toMutableList().also { it.add(i - 1, it.removeAt(i)) }, hidden) }, enabled = i > 0) { Text("↑") }
            AppButton(onClick = { if (i < order.lastIndex) save(order.toMutableList().also { it.add(i + 1, it.removeAt(i)) }, hidden) }, enabled = i < order.lastIndex) { Text("↓") }
            AppButton(onClick = {
                val h = if (id in hidden) hidden - id else hidden + id
                if (order.any { it !in h }) save(order, h)
            }, toggled = id !in hidden) { Text(if (id in hidden) "Off" else "On") }
        }
    }
    Text("Opens on tab", style = MaterialTheme.typography.bodyMedium)
    ChipRow(order.filter { it !in hidden }, settings.startTab, { START_TABS[it] }) { settings.startTab = it }
}


private val START_TABS = listOf("Songs", "Albums", "Artists", "Genres", "Folders", "Playlists", "Search")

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
        Text("Starting a playlist, album or song while a queue is active", style = MaterialTheme.typography.bodyMedium)
        ChipRow(listOf(0, 1, 2), settings.newQueueMode, { listOf("Open a new queue", "Replace the queue", "Ask me")[it] }) { settings.newQueueMode = it }
        Text(
            "A new queue leaves the current one in your queues list (the newest 8 automatic ones are kept). Tapping another song in the list that is already playing just jumps to it.",
            style = MaterialTheme.typography.bodySmall,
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
    Section("Offline mode") {
        ToggleRow(
            "Offline mode", appSettings.offlineMode, { appSettings.offlineMode = it },
            "Hides everything that needs the internet: saved online songs (they stay saved and come back when you turn this off), the Search tab, the download button and the lyrics download buttons. Your own files are not affected.",
        )
    }
    Section("File converter") {
        Text("Convert songs to Opus or FLAC from a song's menu, the Files button when songs are selected, or a folder's menu.")
        ToggleRow(
            "Delete originals after converting", appSettings.convReplace, { appSettings.convReplace = it },
            "The default for the checkbox in the converter dialog. Originals are only removed once their conversion worked.",
        )
    }
    UpdatesSection()
    Section("Widgets") {
        val ctxW = androidx.compose.ui.platform.LocalContext.current
        var opacity by remember { mutableStateOf(appSettings.widgetOpacity) }
        var radius by remember { mutableStateOf(appSettings.widgetRadius) }
        Text("Card opacity", style = MaterialTheme.typography.labelMedium)
        ChipRow(listOf(100, 85, 70, 50, 30), opacity, { "$it%" }) {
            opacity = it; appSettings.widgetOpacity = it; ctxW.app.widgetUpdater.refresh()
        }
        Text("Corner radius", style = MaterialTheme.typography.labelMedium)
        ChipRow(listOf(-1, 0, 8, 16, 24), radius, { if (it < 0) "Theme" else "$it dp" }) {
            radius = it; appSettings.widgetRadius = it; ctxW.app.widgetUpdater.refresh()
        }
        Text(
            "Widgets draw their background from the current theme (bevel, gel or glass edges, gradient and title stripe). " +
                "The progress line in the Bar and Big widgets can be tapped to seek.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
    Section("Artist tags") {
        AppTextField(appSettings.artistSeparators, { appSettings.artistSeparators = it }, "Characters that separate artists")
        Text(
            "A song tagged \"A; B\" has two artists when ; is listed here. Tapping the artist on Now playing then offers a choice, and each artist's page includes the song. Type several characters to use several separators, e.g. ;/ . Leave empty to treat the tag as one artist.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
    Section("Now Playing") {
        ToggleRow(
            "Swipe to skip", appSettings.swipeSkip, { appSettings.swipeSkip = it },
            "Swipe the cover (or lyrics) left for the next song and right for the previous one.",
        )
    }
    Section("Lyrics") {
        ToggleRow(
            "Download missing lyrics automatically", appSettings.lyricsAuto, { appSettings.lyricsAuto = it },
            "Opening the lyrics view on a song without lyrics fetches them from LRCLIB (lrclib.net, free, no account). Off by default; there is also a Download button.",
        )
        Text(
            "Lyrics are read from Song.lrc (or .txt) next to the song file, else from the app's own storage. Downloaded lyrics are saved the same way, " +
                "so other players can use them too when the app has access to the Music folder.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
    Section("Online tag matching") {
        AppTextField(appSettings.discogsToken, { appSettings.discogsToken = it.trim() }, "Discogs personal token (optional)")
        Text(
            "MusicBrainz needs no account. To also offer Discogs in Match online, create a personal access token at discogs.com/settings/developers and paste it here.",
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
    Section("Blocked songs") {
        val bl = LocalContext.current.app.blockList
        if (bl.entries.isEmpty()) Text("No blocked songs. Use \"Never play this song\" in the queue menu to skip a song whenever it comes up.", style = MaterialTheme.typography.bodySmall)
        else {
            bl.entries.entries.sortedBy { it.value.lowercase() }.forEach { e ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(e.value, Modifier.weight(1f), maxLines = 2, style = MaterialTheme.typography.bodyMedium)
                    AppButton(onClick = { bl.unblock(e.key) }, tonal = true) { Text("Allow") }
                }
            }
            Text("Blocked songs are skipped when the queue reaches them, including if you press next or tap them. Allow brings them back.", style = MaterialTheme.typography.bodySmall)
        }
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
                "Backups from earlier versions still import. You can also pick a Musicolet backup (.zip) directly: its play counts, " +
                "favorites and playlists are converted and merged.",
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
        HorizontalDivider(color = LocalLuna.current.p.shadow)
        Text(
            "Pitch readout assumes A4 = 440 Hz: at +1 st the A4 reference becomes 466.2 Hz.",
            style = MaterialTheme.typography.bodySmall,
        )
        HorizontalDivider(color = LocalLuna.current.p.shadow)
        AppButton(
            onClick = {
                val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("MusivaR playback log", com.varispeed.player.playback.Diag.dump()))
                android.widget.Toast.makeText(ctx, "Playback log copied", android.widget.Toast.LENGTH_SHORT).show()
            },
            tonal = true,
        ) { Text("Copy playback log") }
        Text(
            "Song changes, volume, speed, errors and timers since the app started (kept in memory only). Paste it into a message if something sounds wrong.",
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
internal fun <T> ChipRow(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o -> AppChoice(label(o), o == selected, { onSelect(o) }) }
    }
}

/** A title bar, a list with one selected row and a button, drawn with the current theme. */
@Composable
private fun ThemePreview() {
    val l = LocalLuna.current
    Column(Modifier.fillMaxWidth().raisedPanel()) {
        Row(Modifier.fillMaxWidth().titleBar().padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            ProvideTitleColors { Text("Preview", style = MaterialTheme.typography.titleSmall.copy(color = l.p.titleText)) }
        }
        Column(Modifier.padding(8.dp)) {
            Column(Modifier.fillMaxWidth().sunkenPanel()) {
                Text("Selected song", Modifier.fillMaxWidth().background(l.p.selection).padding(8.dp), color = l.p.selectionText)
                Text("Another song", Modifier.fillMaxWidth().padding(8.dp), color = l.p.text)
                Text("A third song", Modifier.fillMaxWidth().padding(8.dp), color = l.p.text)
            }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppButton(onClick = {}) { Text("Button") }
                AppButton(onClick = {}, tonal = true) { Text("Default") }
                AppChoice("Chosen", true, {})
            }
        }
    }
}

@Composable
private fun DownloadsTab() {
    val ctx = LocalContext.current
    val s = ctx.app.settings
    val mgr = ctx.app.downloads
    Section("Format") {
        ChipRow(listOf(0, 1, 2), s.dlFormat, { listOf("Opus", "MP3", "FLAC")[it] }) { s.dlFormat = it }
        Text(
            "Opus is usually the original stream, re-packed without re-encoding. MP3 and FLAC are converted. " +
                "Opus, MP3 and FLAC are the formats the tag writer supports.",
            style = MaterialTheme.typography.bodySmall,
        )
        if (s.dlFormat == 1) {
            Text("MP3 quality", style = MaterialTheme.typography.bodyMedium)
            ChipRow(listOf(0, 1, 2), s.dlMp3Quality, { listOf("Best (V0)", "192 kbps", "128 kbps")[it] }) { s.dlMp3Quality = it }
        }
    }
    Section("Tags and cover art") {
        ToggleRow("Embed cover art", s.dlCover, { s.dlCover = it }, "Uses the video or track thumbnail.")
        ToggleRow("Crop cover to a square", s.dlSquare, { s.dlSquare = it }, "Centers the crop, which suits album art.")
        Text(
            "Title, artist, album and track number come from yt-dlp's info. If only a video title like \"Artist - Song\" exists, it is split. " +
                "Several artists are joined with the first character of your artist separators.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
    Section("Spotify links") {
        AppTextField(s.spotifyClientId, { s.spotifyClientId = it.trim() }, "Spotify Client ID (optional)")
        AppTextField(s.spotifyClientSecret, { s.spotifyClientSecret = it.trim() }, "Spotify Client secret (optional)")
        Text(
            "Paste a Spotify track, album or playlist link on the download screen. MusivaR reads the song list and tags from Spotify, " +
                "then finds each song on YouTube Music with yt-dlp (Spotify's audio itself is never downloaded). " +
                "With your own keys (free: developer.spotify.com/dashboard, create an app) it uses Spotify's API; without them it reads the public page, " +
                "which is less reliable and may show only the first part of a long playlist. Spotify-made playlists may not be readable through the API.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
    Section("Folder") {
        var dirText by remember { mutableStateOf(s.dlDir) }
        val pickDir = androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree(),
        ) { uri ->
            val path = uri?.let { treeUriToPath(it) }
            if (path != null) { dirText = path; s.dlDir = path }
        }
        AppTextField(dirText, { dirText = it; s.dlDir = it }, "Folder (blank = Music/MusivaR)")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppButton(onClick = { runCatching { pickDir.launch(null) } }, tonal = true) { Text("Choose folder…") }
            if (dirText.isNotBlank()) AppButton(onClick = { dirText = ""; s.dlDir = "" }) { Text("Use default") }
        }
        ToggleRow(
            "Organize into Artist / Album folders", s.dlOrganize, { s.dlOrganize = it },
            "Artist/Album/Song. Without an album it is Artist/Song; without an artist the song goes straight into the folder above.",
        )
        ToggleRow(
            "Download on Wi-Fi only", s.dlWifiOnly, { s.dlWifiOnly = it },
            "Waiting downloads are held until you're on an unmetered connection. Streaming from the Search tab isn't affected.",
        )
        ToggleRow(
            "Resume the download queue on app start", s.dlAutoResume, { s.dlAutoResume = it },
            "The queue is always saved. When off, waiting downloads come back paused after a restart until you press Resume all.",
        )
        val (dir, why) = Ytdl.targetDir(ctx, s)
        Text("Saving to ${dir.absolutePath}", style = MaterialTheme.typography.bodySmall)
        if (why != null) {
            Text(why, style = MaterialTheme.typography.bodySmall)
            AppButton(onClick = {
                runCatching {
                    ctx.startActivity(
                        android.content.Intent(
                            android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            android.net.Uri.parse("package:" + ctx.packageName),
                        ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }) { Text("Grant all-files access") }
        }
    }
    Section("yt-dlp") {
        Text(
            "Sites change often, and downloads that stop working are usually fixed by updating yt-dlp.",
            style = MaterialTheme.typography.bodySmall,
        )
        Text("Channel", style = MaterialTheme.typography.bodyMedium)
        ChipRow(listOf(false, true), s.ytdlNightly, { if (it) "Nightly" else "Stable" }) { s.ytdlNightly = it }
        AppButton(onClick = { mgr.updateYtdlp(s.ytdlNightly) }, enabled = !mgr.updating) { Text(if (mgr.updating) "Updating…" else "Update yt-dlp") }
        mgr.updateMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

/** Turns a folder picked with the system chooser into a normal path (downloads write files directly, which needs All files access). */
internal fun treeUriToPath(uri: android.net.Uri): String? = runCatching {
    val id = android.provider.DocumentsContract.getTreeDocumentId(uri) // e.g. "primary:Music/Downloads" or "1234-ABCD:Music"
    val vol = id.substringBefore(':')
    val rel = id.substringAfter(':', "")
    val base = if (vol == "primary") android.os.Environment.getExternalStorageDirectory().path else "/storage/$vol"
    if (rel.isEmpty()) base else "$base/$rel"
}.getOrNull()
