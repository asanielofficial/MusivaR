package com.varispeed.player.ui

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

private data class FolderRowData(val path: String, val label: String, val songCount: Int)

/** Folder tree: subfolders first, then the songs that sit directly in the current folder. */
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
) {
    val cur = if (current.isNotEmpty() && (current == root || current.startsWith("$root/"))) current else root
    val tokens = queryTokens(query)

    val data = remember(songs, cur, query) {
        val prefix = "$cur/"
        val under = ArrayList<Song>()
        val direct = ArrayList<Song>()
        val subCounts = HashMap<String, Int>() // immediate child folder name -> songs below it
        for (s in songs) {
            if (s.folder == cur) { under.add(s); direct.add(s) }
            else if (s.folder.startsWith(prefix)) {
                under.add(s)
                val name = s.folder.substring(prefix.length).substringBefore('/')
                subCounts[name] = (subCounts[name] ?: 0) + 1
            }
        }
        val byPath = compareBy<Song> { it.path.lowercase() }
        if (tokens.isEmpty()) {
            val folders = subCounts.entries.sortedBy { it.key.lowercase() }
                .map { FolderRowData("$cur/${it.key}", it.key, it.value) }
            Triple(folders, direct.sortedWith(byPath), under.sortedWith(byPath))
        } else {
            // Searching: any folder below here whose name matches, and any song below here that matches.
            val dirCounts = HashMap<String, Int>()
            for (s in under) {
                var d = s.folder
                while (d.length > cur.length) {
                    dirCounts[d] = (dirCounts[d] ?: 0) + 1
                    d = d.substringBeforeLast('/', cur)
                    if (d == s.folder) break
                }
            }
            val folders = dirCounts.entries
                .filter { matchesAll(normalizeForSearch(it.key.substringAfterLast('/')), tokens) }
                .sortedBy { it.key.lowercase() }
                .map { FolderRowData(it.key, it.key.removePrefix(prefix), it.value) }
            val hits = under.filter { matchesAll(it.searchKey, tokens) }.sortedWith(byPath)
            Triple(folders, hits, under.sortedWith(byPath))
        }
    }
    val (folders, shown, everything) = data

    Column(Modifier.fillMaxSize()) {
        Breadcrumb(root, cur, onOpen)
        SearchField(query, onQuery, "Search in this folder", Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp))
        if (everything.isNotEmpty()) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppButton(onClick = { playList(everything, 0) }) { Text("Play all ${everything.size}") }
                AppButton(onClick = { playList(everything.shuffled(), 0) }) { Text("Shuffle") }
            }
        }
        if (folders.isEmpty() && shown.isEmpty()) NoMatches() else {
            SongList(
                shown, stats, actions, Modifier.weight(1f), resetKey = cur to query,
                onPlay = { playList(shown, it) },
                headerContent = {
                    items(folders, key = { "d" + it.path }) { f ->
                        ListItem(
                            headlineContent = { Text(f.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = { Text("${f.songCount} songs", maxLines = 1) },
                            leadingContent = { Icon(Icons.Filled.Folder, null, tint = MaterialTheme.colorScheme.primary) },
                            colors = rowColors(),
                            modifier = Modifier.clickable { onQuery(""); onOpen(f.path) },
                        )
                    }
                },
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
