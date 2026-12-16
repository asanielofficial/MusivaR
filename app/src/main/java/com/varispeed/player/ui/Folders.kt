package com.varispeed.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material.icons.filled.MoreVert
import com.varispeed.player.app
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.varispeed.player.data.Song
import com.varispeed.player.data.StatsEntity
import com.varispeed.player.data.matchesAll
import com.varispeed.player.data.normalizeForSearch
import com.varispeed.player.data.queryTokens

/** The deepest folder that contains every song (so the tree doesn't start with /storage/emulated/0 clutter). */
fun commonRoot(songs: List<Song>): String {
    val dirs = songs.map { it.folder }.distinct()
    if (dirs.isEmpty()) return ""
    var parts = dirs.first().split('/')
    for (d in dirs.drop(1)) {
        val q = d.split('/')
        var i = 0
        while (i < parts.size && i < q.size && parts[i] == q[i]) i++
        parts = parts.take(i)
    }
    return parts.joinToString("/")
}

private data class FolderRowData(val path: String, val label: String, val songCount: Int, val songs: List<Song> = emptyList())

/** Folder tree: subfolders first, then the songs that sit directly in the current folder. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun FoldersTab(
    songs: List<Song>,
    stats: Map<String, StatsEntity>,
    actions: SongActions,
    playList: (List<Song>, Int) -> Unit,
    root: String,
    current: String,
    onOpen: (String) -> Unit,
    query: String,
    onQuery: (String) -> Unit,
    onFileOp: (FileOp) -> Unit = {},
) {
    val tick = androidx.compose.ui.platform.LocalContext.current.app.fileTick
    val cur = if (current.isNotEmpty() && (current == root || current.startsWith("$root/"))) current else root
    val tokens = queryTokens(query)
    val sortH = rememberSort("folders", Sort(SortField.Path, true))
    val sort = sortH.value

    val data = remember(songs, cur, query, sort, stats, tick) {
        val prefix = "$cur/"
        val under = ArrayList<Song>()
        val direct = ArrayList<Song>()
        val subSongs = HashMap<String, MutableList<Song>>() // immediate child folder name -> songs below it
        for (s in songs) {
            if (s.folder == cur) { under.add(s); direct.add(s) }
            else if (s.folder.startsWith(prefix)) {
                under.add(s)
                val name = s.folder.substring(prefix.length).substringBefore('/')
                subSongs.getOrPut(name) { ArrayList() }.add(s)
            }
        }
        fun sortedFolders(l: List<FolderRowData>) = sortByGroup(l, sort, { it.label }, { it.songs }, stats)
        if (tokens.isEmpty()) {
            // Folders on disk with no songs (new or empty ones) are listed too.
            val empty = runCatching { java.io.File(cur).listFiles { f -> f.isDirectory && !f.name.startsWith(".") && f.name !in subSongs }?.map { FolderRowData(it.path, it.name, 0) } }.getOrNull().orEmpty()
            val folders = sortedFolders(subSongs.entries.map { FolderRowData("$cur/${it.key}", it.key, it.value.size, it.value) } + empty)
            Triple(folders, sortSongs(direct, sort, stats), sortSongs(under, sort, stats))
        } else {
            // Searching: any folder below here whose name matches, and any song below here that matches.
            val dirSongs = HashMap<String, MutableList<Song>>()
            for (s in under) {
                var d = s.folder
                while (d.length > cur.length) {
                    dirSongs.getOrPut(d) { ArrayList() }.add(s)
                    d = d.substringBeforeLast('/', cur)
                    if (d == s.folder) break
                }
            }
            val folders = sortedFolders(
                dirSongs.entries
                    .filter { matchesAll(normalizeForSearch(it.key.substringAfterLast('/')), tokens) }
                    .map { FolderRowData(it.key, it.key.removePrefix(prefix), it.value.size, it.value) },
            )
            val hits = sortSongs(under.filter { matchesAll(it.searchKey, tokens) }, sort, stats)
            Triple(folders, hits, sortSongs(under, sort, stats))
        }
    }
    val (folders, shown, everything) = data
    var pickedFolders by remember(cur) { mutableStateOf(setOf<String>()) }

    Column(Modifier.fillMaxSize()) {
        Breadcrumb(root, cur, onOpen)
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            SearchField(query, onQuery, "Search in this folder", Modifier.weight(1f))
            SortButton(sort, FOLDER_FIELDS, Modifier.padding(start = 8.dp)) { sortH.set(it) }
        }
        Row(Modifier.padding(horizontal = 12.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (everything.isNotEmpty()) {
                AppButton(onClick = { playList(everything, 0) }) { Text("Play all ${everything.size}") }
                AppButton(onClick = { playList(everything.shuffled(), 0) }) { Text("Shuffle") }
            }
            AppButton(onClick = { onFileOp(FileOp.NewFolder(cur)) }) { Text("+ Folder") }
        }
        if (folders.isEmpty() && shown.isEmpty()) NoMatches() else {
            SongList(
                shown, stats, actions, Modifier.weight(1f), resetKey = Triple(cur, query, sort),
                onPlay = { playList(shown, it) }, info = { songInfo(it, sort.field, stats) },
                headerContent = {
                    items(folders, key = { "d" + it.path }) { f ->
                        ListItem(
                            headlineContent = { Text(f.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = {
                                Column {
                                    Text("${f.songCount} songs", maxLines = 1)
                                    if (sort.field != SortField.Tracks) InfoLine(groupInfo(f.songs, sort.field, stats))
                                }
                            },
                            leadingContent = { Icon(Icons.Filled.Folder, null, tint = MaterialTheme.colorScheme.primary) },
                            trailingContent = {
                                var menu by remember { mutableStateOf(false) }
                                androidx.compose.foundation.layout.Box {
                                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Folder actions") }
                                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                        if (f.songCount > 0) DropdownMenuItem(text = { Text("Convert…") }, onClick = { menu = false; onFileOp(FileOp.Convert(com.varispeed.player.data.FileOps.underFolder(songs, f.path), "folder ${f.label}")) })
                                        DropdownMenuItem(text = { Text("Rename…") }, onClick = { menu = false; onFileOp(FileOp.RenameFolder(f.path)) })
                                        DropdownMenuItem(text = { Text("Move to…") }, onClick = { menu = false; onFileOp(FileOp.MoveFolder(f.path)) })
                                        DropdownMenuItem(text = { Text("Delete…") }, onClick = { menu = false; onFileOp(FileOp.DeleteFolder(f.path)) })
                                    }
                                }
                            },
                            colors = rowColors(),
                            modifier = Modifier
                                .background(if (f.path in pickedFolders) LocalLuna.current.p.selection.copy(alpha = 0.35f) else androidx.compose.ui.graphics.Color.Transparent)
                                .combinedClickable(
                                    onClick = {
                                        if (pickedFolders.isNotEmpty()) pickedFolders = if (f.path in pickedFolders) pickedFolders - f.path else pickedFolders + f.path
                                        else { onQuery(""); onOpen(f.path) }
                                    },
                                    onLongClick = { pickedFolders = if (f.path in pickedFolders) pickedFolders - f.path else pickedFolders + f.path },
                                ),
                        )
                    }
                },
            )
        }
        if (pickedFolders.isNotEmpty()) {
            val chosen = songs.filter { s -> pickedFolders.any { s.folder == it || s.folder.startsWith("$it/") } }
                .sortedWith(compareBy({ it.folder.lowercase() }, { it.trackNo }, { it.path.lowercase() }))
            SelectionBar(
                label = "${pickedFolders.size} folder" + (if (pickedFolders.size == 1) "" else "s"),
                songs = chosen, actions = actions, playList = playList,
                onAll = { pickedFolders = if (pickedFolders.size < folders.size) folders.map { it.path }.toSet() else emptySet() },
                onClear = { pickedFolders = emptySet() },
            )
        }
    }
}

/** Path from the root to the current folder; every part is tappable. */
@Composable
private fun Breadcrumb(root: String, cur: String, onOpen: (String) -> Unit) {
    val rootName = root.substringAfterLast('/').ifEmpty { "Storage" }
    val rel = cur.removePrefix(root).trim('/').split('/').filter { it.isNotEmpty() }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppChoice(rootName, rel.isEmpty(), { onOpen(root) })
        var path = root
        rel.forEachIndexed { i, seg ->
            path = "$path/$seg"
            val target = path
            Text("›", Modifier.padding(horizontal = 4.dp))
            AppChoice(seg, i == rel.lastIndex, { onOpen(target) })
        }
    }
}
