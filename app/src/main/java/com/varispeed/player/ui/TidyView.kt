package com.varispeed.player.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.varispeed.player.data.Issue
import com.varispeed.player.data.SmartKind
import com.varispeed.player.data.Song
import com.varispeed.player.data.TidyGroup
import com.varispeed.player.data.coverKey
import com.varispeed.player.data.filterTidy
import com.varispeed.player.data.tidyGroups

private class CoverScan(val missing: Set<String>, val done: Boolean)

/** The problem list: pick a kind of problem or search, open an album, and fix it from there. */
@Composable
fun TidyView(
    songs: List<Song>,
    query: String,
    actions: SongActions,
    onFindCover: (List<Song>) -> Unit,
    onOpenList: (SmartKind) -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current.applicationContext
    // Looking inside every album for a picture takes a while, so results arrive as they are found.
    val scan by produceState(CoverScan(emptySet(), false), songs, ArtCache.version) {
        val missing = HashSet(value.missing)
        val firsts = songs.distinctBy { coverKey(it) }
        missing.retainAll(firsts.mapTo(HashSet()) { coverKey(it) })
        firsts.forEachIndexed { i, s ->
            if (ArtCache.get(ctx, "tidy" + s.id, s.uri, s.folder, 48) == null) missing.add(coverKey(s)) else missing.remove(coverKey(s))
            if (i % 40 == 39) value = CoverScan(HashSet(missing), false)
        }
        value = CoverScan(missing, true)
    }
    var filterName by rememberSaveable { mutableStateOf("") }
    val filter = Issue.entries.firstOrNull { it.name == filterName }
    val all = remember(songs, scan.missing) { tidyGroups(songs, scan.missing) }
    val shown = remember(all, filter, query) { filterTidy(all, filter, query) }
    val counts = remember(all) { Issue.entries.associateWith { i -> all.count { i in it.issues } } }
    val needFixing = remember(all) { all.count { it.issues.isNotEmpty() } }
    val open = remember { mutableStateMapOf<String, Boolean>() }

    LazyColumn(modifier.fillMaxWidth()) {
        item(key = "filters") {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AppChoice("Everything ($needFixing)", filter == null, { filterName = "" })
                Issue.entries.forEach { i ->
                    val n = counts[i] ?: 0
                    if (n > 0 || filter == i) AppChoice("${i.label} ($n)", filter == i, { filterName = i.name })
                }
            }
        }
        item(key = "summary") {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "${shown.size} " + (if (query.isBlank()) "to fix" else "found") + " · tap one to fix it" +
                        if (scan.done) "" else " · still checking covers…",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val albums = shown.filter { !it.loose && !it.copies }
                    if (albums.isNotEmpty()) {
                        AppButton(onClick = { actions.matchOnline(albums.flatMap { it.songs }) }) {
                            Text("Match ${albums.size} album${if (albums.size == 1) "" else "s"}")
                        }
                    }
                    listKind(filter)?.let { kind -> AppButton(onClick = { onOpenList(kind) }, tonal = true) { Text("Song list") } }
                }
            }
        }
        if (shown.isEmpty()) item(key = "empty") {
            Text(
                if (query.isNotBlank()) "Nothing matches that search." else if (scan.done) "Nothing to fix here." else "Checking…",
                Modifier.padding(16.dp),
            )
        }
        shown.forEach { g ->
            val expanded = open[g.key] == true
            item(key = "g" + g.key) { GroupRow(g, expanded) { open[g.key] = !expanded } }
            if (expanded) {
                if (!g.copies) item(key = "a" + g.key) {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()).padding(start = 16.dp, end = 12.dp, bottom = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AppButton(onClick = { actions.matchOnline(g.songs) }) { Text("Match online") }
                        AppButton(onClick = { onFindCover(g.songs) }) { Text("Find cover") }
                        AppButton(onClick = { if (g.songs.size == 1) actions.editTags(g.songs[0]) else actions.batchTags(g.songs) }, tonal = true) {
                            Text(if (g.songs.size == 1) "Edit tags" else "Edit all")
                        }
                    }
                }
                items(g.songs, key = { "s" + it.path }) { s ->
                    SongRow(s, g.songIssues[s.path].orEmpty(), actions)
                }
            }
        }
    }
}

private fun listKind(issue: Issue?): SmartKind? = when (issue) {
    Issue.NoAlbum -> SmartKind.NoAlbum
    Issue.NoArtist -> SmartKind.NoArtist
    Issue.NoAlbumArtist -> SmartKind.NoAlbumArtist
    Issue.NoYear -> SmartKind.NoYear
    Issue.NoGenre -> SmartKind.NoGenre
    Issue.Duplicate -> SmartKind.Duplicates
    Issue.NoCover, null -> null
}

@Composable
private fun GroupRow(g: TidyGroup, expanded: Boolean, onToggle: () -> Unit) {
    val first = g.songs[0]
    val problems = g.issues.joinToString(", ") { i ->
        val n = g.count(i)
        if (n == g.songs.size) i.short else "${i.short} ($n)"
    }
    ListItem(
        headlineContent = { Text(g.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Column {
                val size = when {
                    g.copies -> "${g.songs.size} copies"
                    g.loose -> "no album"
                    else -> "${g.songs.size} song${if (g.songs.size == 1) "" else "s"}"
                }
                Text("${g.artist} · $size", maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (problems.isNotEmpty() && !g.copies) Text("Fix: $problems", color = MaterialTheme.colorScheme.error, maxLines = 2)
            }
        },
        leadingContent = { ArtImage("tidyart" + first.id, first.uri, first.folder, 48.dp) },
        trailingContent = { Icon(if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, if (expanded) "Close" else "Open") },
        colors = rowColors(),
        modifier = Modifier.clickable(onClick = onToggle),
    )
}

@Composable
private fun SongRow(s: Song, issues: Set<Issue>, actions: SongActions) {
    Row(
        Modifier.fillMaxWidth().clickable { actions.editTags(s) }.padding(start = 28.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(s.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val missing = issues.filter { it != Issue.NoCover && it != Issue.Duplicate }.joinToString(", ") { it.short }
            // Duplicates look alike, so their file paths are what tells them apart.
            val line = if (Issue.Duplicate in issues) s.path else if (missing.isEmpty()) "Tap to edit" else "Missing $missing"
            Text(line, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (Issue.Duplicate in issues) {
            IconButton(onClick = { actions.fileOp(FileOp.Info(s)) }) { Icon(Icons.Filled.Info, "Info") }
            IconButton(onClick = { actions.fileOp(FileOp.DeleteSongs(listOf(s))) }) { Icon(Icons.Filled.Delete, "Delete file") }
        } else {
            IconButton(onClick = { actions.matchOnline(listOf(s)) }) { Icon(Icons.Filled.AutoAwesome, "Match this song online") }
        }
    }
}
