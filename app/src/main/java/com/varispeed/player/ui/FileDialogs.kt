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
