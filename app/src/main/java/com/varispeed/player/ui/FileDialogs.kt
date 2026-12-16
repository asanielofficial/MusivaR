package com.varispeed.player.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.varispeed.player.data.FileOps
import com.varispeed.player.data.Song
import com.varispeed.player.data.matchesAll
import com.varispeed.player.data.queryTokens
import java.io.File
import com.varispeed.player.app
import com.varispeed.player.data.ConvFormat
import com.varispeed.player.data.ConvOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.platform.LocalContext

/** Something the person asked to do to files; [FileOpHost] shows the matching dialog. */
sealed interface FileOp {
    data class RenameSong(val song: Song) : FileOp
    data class MoveSongs(val songs: List<Song>) : FileOp
    data class DeleteSongs(val songs: List<Song>) : FileOp
    data class NewFolder(val parent: String) : FileOp
    data class RenameFolder(val path: String) : FileOp
    data class MoveFolder(val path: String) : FileOp
    data class DeleteFolder(val path: String) : FileOp
    data class TransferStats(val song: Song) : FileOp
    data class Info(val song: Song) : FileOp
    data class Convert(val songs: List<Song>, val what: String) : FileOp
}

@Composable
fun TextPromptDialog(title: String, label: String, initial: String, confirm: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { AppTextField(text, { text = it }, label) },
        confirmButton = { AppButton(onClick = { onConfirm(text) }, enabled = text.isNotBlank()) { Text(confirm) } },
        dismissButton = { AppButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Browse folders on the device and choose one. */
@Composable
fun FolderPickerDialog(title: String, start: String, confirm: String, onPick: (File) -> Unit, onDismiss: () -> Unit) {
    val ext = android.os.Environment.getExternalStorageDirectory().path
    val limit = if (start.startsWith(ext)) ext else "/storage"
    var cur by remember { mutableStateOf(if (File(start).isDirectory) start else ext) }
    var tick by remember { mutableStateOf(0) }
    var creating by remember { mutableStateOf(false) }
    val dirs = remember(cur, tick) { File(cur).listFiles { f -> f.isDirectory && !f.name.startsWith(".") }?.sortedBy { it.name.lowercase() }.orEmpty() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Text(cur, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppButton(onClick = { cur = cur.substringBeforeLast('/', limit) }, enabled = cur != limit && cur.length > limit.length) { Text("Up") }
                    AppButton(onClick = { creating = true }) { Text("New folder") }
                }
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    if (dirs.isEmpty()) item { Text("No subfolders", Modifier.padding(8.dp)) }
                    items(dirs, key = { it.path }) { d ->
                        ListItem(
                            headlineContent = { Text(d.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingContent = { Icon(Icons.Filled.Folder, null, tint = MaterialTheme.colorScheme.primary) },
                            colors = rowColors(),
                            modifier = Modifier.clickable { cur = d.path },
                        )
                    }
                }
            }
        },
        confirmButton = { AppButton(onClick = { onPick(File(cur)) }) { Text(confirm) } },
        dismissButton = { AppButton(onClick = onDismiss) { Text("Cancel") } },
    )
    if (creating) TextPromptDialog("New folder", "Name", "", "Create", onConfirm = { n ->
        creating = false
        val d = File(cur, n.replace('/', '-').trim())
        if (d.isDirectory || d.mkdirs()) { cur = d.path; tick++ }
    }, onDismiss = { creating = false })
}

/** Choose the song that should receive another song's stats. */
@Composable
private fun SongPickerDialog(title: String, songs: List<Song>, exclude: Song, onPick: (Song) -> Unit, onDismiss: () -> Unit) {
    var q by remember { mutableStateOf("") }
    val tokens = queryTokens(q)
    val shown = remember(songs, q) {
        songs.filter { !it.isOnline && it.path != exclude.path && (tokens.isEmpty() || matchesAll(it.searchKey, tokens)) }.take(60)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                SearchField(q, { q = it }, "Search songs")
                LazyColumn(Modifier.heightIn(max = 340.dp).padding(top = 6.dp)) {
                    items(shown, key = { it.path }) { s ->
                        ListItem(
                            headlineContent = { Text(s.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = { Text(s.path.removePrefix(s.folder.substringBeforeLast('/', "") + "/"), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                            colors = rowColors(),
                            modifier = Modifier.clickable { onPick(s) },
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { AppButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun FileOpHost(op: FileOp?, songs: List<Song>, vm: LibraryViewModel, toast: (String) -> Unit, onDone: () -> Unit) {
    when (op) {
        null -> {}
        is FileOp.RenameSong -> TextPromptDialog("Rename file", "File name (without extension)", File(op.song.path).nameWithoutExtension, "Rename",
            onConfirm = { n -> onDone(); vm.runFileOp(toast) { FileOps.renameSong(op.song, n) } }, onDismiss = onDone)
        is FileOp.MoveSongs -> FolderPickerDialog("Move ${op.songs.size} song${if (op.songs.size == 1) "" else "s"} to…", op.songs.first().folder, "Move here",
            onPick = { d -> onDone(); vm.runFileOp(toast) { FileOps.moveSongs(op.songs, d) } }, onDismiss = onDone)
        is FileOp.DeleteSongs -> AlertDialog(
            onDismissRequest = onDone,
            title = { Text(if (op.songs.size == 1) "Delete this song?" else "Delete ${op.songs.size} songs?") },
            text = { Text((if (op.songs.size == 1) op.songs[0].title + "\n\n" else "") + "The file${if (op.songs.size == 1) "" else "s"} will be removed from your device and can't be recovered. Listening stats are kept.") },
            confirmButton = { AppButton(onClick = { onDone(); vm.runFileOp(toast) { FileOps.delete(op.songs) } }) { Text("Delete") } },
            dismissButton = { AppButton(onClick = onDone) { Text("Cancel") } },
        )
        is FileOp.NewFolder -> TextPromptDialog("New folder", "Name", "", "Create",
            onConfirm = { n -> onDone(); vm.runFileOp(toast) { FileOps.newFolder(op.parent, n) } }, onDismiss = onDone)
        is FileOp.RenameFolder -> TextPromptDialog("Rename folder", "Name", op.path.substringAfterLast('/'), "Rename",
            onConfirm = { n -> onDone(); vm.runFileOp(toast) { FileOps.renameFolder(op.path, n, songs) } }, onDismiss = onDone)
        is FileOp.MoveFolder -> FolderPickerDialog("Move \"${op.path.substringAfterLast('/')}\" to…", op.path.substringBeforeLast('/'), "Move here",
            onPick = { d -> onDone(); vm.runFileOp(toast) { FileOps.moveFolder(op.path, d, songs) } }, onDismiss = onDone)
        is FileOp.DeleteFolder -> {
            val files = remember(op.path) { FileOps.fileCount(op.path) }
            AlertDialog(
                onDismissRequest = onDone,
                title = { Text("Delete \"${op.path.substringAfterLast('/')}\"?") },
                text = { Text("The folder and everything in it ($files file${if (files == 1) "" else "s"}) will be removed from your device and can't be recovered.") },
                confirmButton = { AppButton(onClick = { onDone(); vm.runFileOp(toast) { FileOps.deleteFolder(op.path, songs) } }) { Text("Delete") } },
                dismissButton = { AppButton(onClick = onDone) { Text("Cancel") } },
            )
        }
        is FileOp.Convert -> ConvertDialog(op, vm, onDone)
        is FileOp.Info -> {
            val a = LocalContext.current.app
            SongDetailsDialog(op.song, onLocate = { onDone(); a.pendingLocate = it }, onDismiss = onDone)
        }
        is FileOp.TransferStats -> {
            var target by remember(op) { mutableStateOf<Song?>(null) }
            val t = target
            if (t == null) SongPickerDialog("Send stats of \"${op.song.title}\" to…", songs, op.song, onPick = { target = it }, onDismiss = onDone)
            else AlertDialog(
                onDismissRequest = onDone,
                title = { Text("Transfer stats") },
                text = {
                    Text("From: ${op.song.title} – ${op.song.artist}\nTo: ${t.title} – ${t.artist}\n\nPlay count, last played, saved speed, favorite and play history are added to the target. " +
                        "Move empties the original; Copy leaves it as it is.")
                },
                confirmButton = {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppButton(onClick = { onDone(); vm.transferStats(op.song, t, true, toast) }) { Text("Move") }
                        AppButton(onClick = { onDone(); vm.transferStats(op.song, t, false, toast) }) { Text("Copy") }
                    }
                },
                dismissButton = { AppButton(onClick = onDone) { Text("Cancel") } },
            )
        }
    }
}


private val OPUS_PRESETS = listOf("Small" to 64, "Good" to 96, "High" to 128, "Best" to 192)
private val FLAC_PRESETS = listOf("Fastest" to 0, "Balanced" to 5, "Smallest" to 8)

@Composable
private fun ConvertDialog(op: FileOp.Convert, vm: LibraryViewModel, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.app
    val st = app.settings
    var format by remember { mutableStateOf(ConvFormat.entries.getOrElse(st.convFormat) { ConvFormat.Opus }) }
    var preset by remember { mutableStateOf(st.convPreset) }
    var advanced by remember { mutableStateOf(false) }
    var kbps by remember { mutableStateOf("") }
    var rate by remember { mutableStateOf(0) }
    var channels by remember { mutableStateOf(0) }
    var bit16 by remember { mutableStateOf(false) }
    var replace by remember { mutableStateOf(st.convReplace) }
    val presets = if (format == ConvFormat.Opus) OPUS_PRESETS else FLAC_PRESETS
    val idx = preset.coerceIn(0, presets.lastIndex)
    val local = op.songs.filter { !it.isOnline }
    val already = local.count { File(it.path).extension.equals(format.ext, true) }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Convert ${op.what}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${local.size} file${if (local.size == 1) "" else "s"}" + if (already > 0) " ($already already in ${format.ext.uppercase()} will be skipped)" else "")
                Text("Format", style = MaterialTheme.typography.labelMedium)
                ChipRow(ConvFormat.entries, format, { it.label }) { format = it }
                Text(if (format == ConvFormat.Opus) "Quality (bitrate)" else "Compression (size vs. speed; the sound is identical)", style = MaterialTheme.typography.labelMedium)
                ChipRow(presets.indices.toList(), idx, { if (format == ConvFormat.Opus) "${presets[it].first} ${presets[it].second}k" else presets[it].first }) { preset = it; kbps = "" }
                if (format == ConvFormat.Flac) Text("FLAC keeps the audio exactly as decoded. Converting from MP3, AAC or Opus makes files bigger without improving quality.", style = MaterialTheme.typography.bodySmall)
                AppButton(onClick = { advanced = !advanced }) { Text(if (advanced) "Hide advanced" else "Advanced…") }
                if (advanced) {
                    if (format == ConvFormat.Opus) AppTextField(kbps, { kbps = it.filter(Char::isDigit).take(3) }, "Bitrate in kbps (overrides the preset, 8–510)")
                    Text("Sample rate", style = MaterialTheme.typography.labelMedium)
                    val rates = if (format == ConvFormat.Opus) listOf(0, 16000, 24000, 48000) else listOf(0, 44100, 48000, 96000)
                    ChipRow(rates, rate, { if (it == 0) (if (format == ConvFormat.Opus) "Auto (48 kHz)" else "Keep") else "${it / 1000.0} kHz".replace(".0 ", " ") }) { rate = it }
                    Text("Channels", style = MaterialTheme.typography.labelMedium)
                    ChipRow(listOf(0, 1, 2), channels, { when (it) { 0 -> "Keep"; 1 -> "Mono"; else -> "Stereo" } }) { channels = it }
                    if (format == ConvFormat.Flac) ToggleRow("16-bit", bit16, { bit16 = it }, "Reduce 24-bit files to 16-bit for smaller files")
                }
                ToggleRow("Delete originals afterwards", replace, { replace = it }, "Each original is removed only after its conversion succeeded. Playlists switch to the new file.")
                Text("Tags and cover art are kept (a folder cover.jpg is used if the song has no embedded cover), and listening stats follow the file. You can hide the progress and let it run in the background.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            AppButton(onClick = {
                st.convFormat = format.ordinal; st.convPreset = idx; st.convReplace = replace
                val o = ConvOptions(
                    format, kbps = kbps.toIntOrNull() ?: (if (format == ConvFormat.Opus) presets[idx].second else 96),
                    flacLevel = if (format == ConvFormat.Flac) presets[idx].second else 5,
                    sampleRate = rate, channels = channels, bit16 = bit16, replace = replace,
                )
                onDone()
                app.converter.start(local, o) { vm.refresh() }
            }, enabled = local.isNotEmpty() && local.size > already) { Text("Convert") }
        },
        dismissButton = { AppButton(onClick = onDone) { Text("Cancel") } },
    )
}

/** Progress while converting, and the result afterwards. */
@Composable
fun ConvertProgressHost() {
    val c = LocalContext.current.app.converter
    if (c.active && !c.hidden) {
        AlertDialog(
            onDismissRequest = { c.hidden = true },
            title = { Text("Converting ${(c.done + 1).coerceAtMost(c.total)} of ${c.total}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(c.current, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    LinearProgressIndicator(progress = { if (c.total == 0) 0f else c.done / c.total.toFloat() }, modifier = Modifier.fillMaxWidth())
                    if (c.failures.isNotEmpty()) Text("${c.failures.size} failed so far", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { AppButton(onClick = { c.cancel() }) { Text("Stop") } },
            dismissButton = { AppButton(onClick = { c.hidden = true }) { Text("Run in background") } },
        )
    }
    c.summary?.let { msg ->
        AlertDialog(
            onDismissRequest = { c.dismissSummary() },
            title = { Text("Conversion") },
            text = { Text(msg) },
            confirmButton = { AppButton(onClick = { c.dismissSummary() }) { Text("OK") } },
        )
    }
}


/** Everything known about a song in the library: tags, file, and listening stats. */
@Composable
fun SongDetailsDialog(song: Song, onLocate: (String) -> Unit, onDismiss: () -> Unit) {
    val app = LocalContext.current.app
    val stats by androidx.compose.runtime.produceState<com.varispeed.player.data.StatsEntity?>(null, song.statsKey) {
        value = runCatching { app.db.statsDao().get(song.statsKey) }.getOrNull()
    }
    val fav = app.favorites.isFav(song.statsKey)
    val fmtDate = { ms: Long -> java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(ms)) }
    val rows = buildList {
        add("Artist" to song.artist)
        add("Album" to song.album)
        if (song.albumArtist.isNotBlank()) add("Album artist" to song.albumArtist)
        if (song.genre.isNotBlank()) add("Genre" to song.genre)
        if (song.year > 0) add("Year" to song.year.toString())
        if (song.trackNo > 0) add("Track" to (if (song.disc > 0) "${song.disc}-" else "") + song.trackNo)
        if (song.durationMs > 0) add("Length" to formatTime(song.durationMs))
        if (song.dateAdded > 0) add("Added" to fmtDate(song.dateAdded * 1000))
        val st = stats
        add("Plays" to ((st?.playCount ?: 0).toString() + if ((st?.lastPlayed ?: 0L) > 0) " (last ${fmtDate(st!!.lastPlayed)})" else ""))
        if (st?.rate != null && kotlin.math.abs(st.rate - 1.0) > 0.0005) add("Saved speed" to "%+.2f semitones".format(rateToSemitones(st.rate)))
        if (fav) add("Favorite" to "Yes")
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Info") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(song.title, style = MaterialTheme.typography.titleSmall)
                rows.forEach { (k, v) ->
                    Text(k, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelMedium)
                    Text(v)
                }
                if (song.isOnline) {
                    Text("Source", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelMedium)
                    Text(com.varispeed.player.ytdl.Stream.urlOf(song.path.removePrefix("ytm:")) ?: song.path)
                } else {
                    Text("File name", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelMedium)
                    Text(song.path.substringAfterLast('/'))
                    Text("Path (tap to show in Files)", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelMedium)
                    Text(
                        song.path, color = MaterialTheme.colorScheme.primary, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline,
                        modifier = Modifier.clickable { onLocate(song.folder) },
                    )
                }
            }
        },
        confirmButton = { AppButton(onClick = onDismiss) { Text("Close") } },
    )
}
