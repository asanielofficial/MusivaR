package com.varispeed.player.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import com.varispeed.player.data.statsKeyOf
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import com.varispeed.player.app
import com.varispeed.player.ytdl.LookupEntry
import com.varispeed.player.ytdl.OnlineSearch
import com.varispeed.player.ytdl.OnlineSection
import com.varispeed.player.ytdl.OnlineTrack
import com.varispeed.player.ytdl.Stream
import com.varispeed.player.ytdl.isCollection
import com.varispeed.player.ytdl.sectionsOf
import com.varispeed.player.ytdl.SearchSource

/** What the Info option on an online row shows. */
private class OnlineInfoData(val title: String, val artist: String, val lines: List<Pair<String, String>>)
private var onlineInfo by androidx.compose.runtime.mutableStateOf<OnlineInfoData?>(null)

private fun infoOf(title: String, vararg lines: Pair<String, String>) = OnlineInfoData(
    title, lines.firstOrNull { it.first == "Artist" || it.first == "Uploader" }?.second.orEmpty(), lines.filter { it.second.isNotBlank() },
)

@Composable
private fun OnlineInfoDialog() {
    val d = onlineInfo ?: return
    val app = LocalContext.current.app
    val key = com.varispeed.player.data.statsKeyOf(d.title, d.artist)
    val stats by androidx.compose.runtime.produceState<com.varispeed.player.data.StatsEntity?>(null, key) {
        value = runCatching { app.db.statsDao().get(key) }.getOrNull()
    }
    AlertDialog(
        onDismissRequest = { onlineInfo = null },
        title = { Text("Info") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(d.title, style = MaterialTheme.typography.titleSmall)
                (d.lines + ("Plays" to playsText(stats))).forEach { (k, v) ->
                    Text(k, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelMedium)
                    Text(v)
                }
            }
        },
        confirmButton = { AppButton(onClick = { onlineInfo = null }) { Text("Close") } },
    )
}

private fun fmt(sec: Int) = if (sec <= 0) "" else "%d:%02d".format(sec / 60, sec % 60)

/** Bottom bar while rows are ticked: how many, their total length, and what to do with them. */
@Composable
private fun PickBar(count: Int, totalSec: Int, actions: List<Pair<String, () -> Unit>>, onAll: () -> Unit, onClear: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().raisedPanel().padding(horizontal = 6.dp, vertical = 6.dp).horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("$count selected" + if (totalSec > 0) " · " + formatTime(totalSec * 1000L) else "", style = MaterialTheme.typography.titleSmall)
        val pad = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
        actions.forEach { (label, run) -> AppButton({ run(); onClear() }, contentPadding = pad) { Text(label, maxLines = 1) } }
        AppButton(onAll, tonal = true, contentPadding = pad) { Text("All", maxLines = 1) }
        AppButton(onClear, tonal = true, contentPadding = pad) { Text("✕", maxLines = 1) }
    }
}

@Composable
private fun RowButtons(
    onPlay: () -> Unit, saved: Boolean, onAdd: (() -> Unit)?, onDownload: () -> Unit, downloaded: Boolean = false,
    onNext: (() -> Unit)? = null, onQueue: (() -> Unit)? = null,
    fav: Boolean? = null, onFav: (() -> Unit)? = null,
    info: (() -> OnlineInfoData)? = null,
) {
    if (fav != null && onFav != null) IconButton(onClick = onFav, modifier = Modifier.size(40.dp)) {
        Icon(if (fav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, if (fav) "Remove from favorites" else "Add to favorites")
    }
    if ((onNext != null && onQueue != null) || info != null) {
        var open by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
        Box {
            IconButton(onClick = { open = true }, modifier = Modifier.size(40.dp)) { Icon(Icons.Filled.MoreVert, "More") }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                if (onNext != null && onQueue != null) {
                    DropdownMenuItem(text = { Text("Play next") }, onClick = { open = false; onNext() })
                    DropdownMenuItem(text = { Text("Add to queue") }, onClick = { open = false; onQueue() })
                }
                if (info != null) DropdownMenuItem(text = { Text("Info") }, onClick = { open = false; onlineInfo = info() })
            }
        }
    }
    IconButton(onClick = onPlay, modifier = Modifier.size(40.dp)) { Icon(Icons.Filled.PlayArrow, "Play") }
    if (onAdd != null) IconButton(onClick = onAdd, enabled = !saved, modifier = Modifier.size(40.dp)) {
        Icon(if (saved) Icons.Filled.Check else Icons.Filled.Add, if (saved) "In library" else "Add to library")
    }
    IconButton(onClick = onDownload, enabled = !downloaded, modifier = Modifier.size(40.dp)) {
        Icon(if (downloaded) Icons.Filled.Check else Icons.Filled.Download, if (downloaded) "Downloaded" else "Download")
    }
}

/** The rows ticked by holding one (or tapping once something is ticked). */
private class Picks {
    var set by androidx.compose.runtime.mutableStateOf(setOf<String>())
    val any get() = set.isNotEmpty()
    fun toggle(k: String) { set = if (k in set) set - k else set + k }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun EntryRow(title: String, sub: String, onClick: (() -> Unit)?, key: String? = null, picks: Picks? = null, buttons: @Composable () -> Unit) {
    val rowMod = if (key != null && picks != null) Modifier
        .pickedLook(key in picks.set)
        .combinedClickable(onClick = { if (picks.any) picks.toggle(key) else onClick?.invoke() }, onLongClick = { picks.toggle(key) })
    else if (onClick != null) Modifier.clickableRow(onClick) else Modifier
    val picked = key != null && picks != null && key in picks.set
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.material3.LocalContentColor provides if (picked) LocalLuna.current.p.selectionText else androidx.compose.material3.LocalContentColor.current,
    ) {
        Row(
            Modifier.fillMaxWidth()
                .then(rowMod)
                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                if (sub.isNotBlank()) Text(sub, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            }
            buttons()
        }
    }
}

private fun Modifier.clickableRow(onClick: () -> Unit) = this.then(Modifier.clickable(onClick = onClick))

/** Search YouTube Music (songs, albums, playlists), stream, add to the library or download. */
@UnstableApi
@Composable
fun OnlineSearchTab(search: OnlineSearch) {
    OnlineInfoDialog()
    val ctx = LocalContext.current
    val lib = ctx.app.onlineLibrary
    val favs = ctx.app.favorites
    val detail = search.detail
    BackHandler(enabled = detail != null) { search.closeDetail() }
    val picks = androidx.compose.runtime.remember { Picks() }
    // A different list (new results, another section, a detail page, Saved) starts with nothing ticked.
    androidx.compose.runtime.LaunchedEffect(search.results, detail?.title, search.showSaved, search.showImport, search.savedGroup) { picks.set = emptySet() }

    Column(Modifier.fillMaxSize().padding(8.dp)) {
        if (detail != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { search.closeDetail() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                Text(detail.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            }
            val album = if (detail.isAlbum) detail.title else ""
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppButton(onClick = { search.playEntry(detail.entries, 0) }, enabled = detail.entries.isNotEmpty()) { Text("Play all") }
                AppButton(onClick = { search.addMany(detail.entries, album) }, enabled = detail.entries.isNotEmpty()) { Text("Add all") }
                AppButton(onClick = { search.downloadMany(detail.entries, album) }, enabled = detail.entries.isNotEmpty()) { Text("Download all") }
            }
            when {
                detail.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { AppSpinner() }
                detail.error != null -> Text(detail.error ?: "", Modifier.padding(12.dp))
                else -> LazyColumn(Modifier.weight(1f)) {
                    items(detail.entries.size) { i ->
                        val e = detail.entries[i]
                        val id = Stream.idOf(e.url)
                        val t = id?.let { lib.find(it) }
                        EntryRow(
                            (if (detail.isAlbum) "${i + 1}. " else "") + e.title,
                            listOf(e.uploader.removeSuffix(" - Topic"), fmt(e.durationSec)).filter { it.isNotBlank() }.joinToString(" · "),
                            null, e.url, picks,
                        ) {
                            RowButtons(
                                onPlay = { search.playEntry(detail.entries, i) }, saved = t != null, onAdd = { search.addEntry(e) },
                                onDownload = { search.downloadEntry(e) }, downloaded = t?.localPath != null,
                                onNext = { search.queueEntry(e, true) }, onQueue = { search.queueEntry(e, false) },
                                fav = t?.let { favs.isFav(statsKeyOf(it.title, it.artist)) }, onFav = t?.let { x -> { favs.toggle(statsKeyOf(x.title, x.artist)) } },
                                info = { infoOf(e.title, "Uploader" to e.uploader.removeSuffix(" - Topic"), "Length" to fmt(e.durationSec), "Link" to e.url, "In library" to if (t != null) (if (t.localPath != null) "Yes, downloaded" else "Yes, streams") else "") },
                            )
                        }
                    }
                }
            }
            if (picks.any && !detail.loading) {
                val chosen = detail.entries.filter { it.url in picks.set }
                PickBar(
                    chosen.size, chosen.sumOf { it.durationSec },
                    listOf(
                        "Play" to { search.playEntry(chosen, 0) }, "Next" to { search.queueEntries(chosen, true) },
                        "Queue" to { search.queueEntries(chosen, false) }, "Add" to { search.addMany(chosen, album) },
                        "Download" to { search.downloadMany(chosen, album) },
                    ),
                    { picks.set = detail.entries.map { it.url }.toSet() }, { picks.set = emptySet() },
                )
            }
            return@Column
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppTextField(search.query, { search.query = it }, "Search ${search.site.label}", Modifier.weight(1f))
            SiteDropdown(search.site, { search.pickSite(it) })
            AppButton(onClick = { search.search() }, tonal = true, enabled = search.query.isNotBlank() && !search.loading) { Text("Search") }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            sectionsOf(search.site).forEach { s ->
                AppChoice(s.label, !search.showSaved && !search.showImport && search.section == s, {
                    val changed = search.section != s || search.showSaved || search.showImport
                    search.section = s
                    search.showSaved = false
                    search.showImport = false
                    if (changed && search.query.isNotBlank()) search.search()
                })
            }
            AppChoice("Saved (${lib.tracks.size})", search.showSaved && !search.showImport, { search.showSaved = true; search.showImport = false })
            AppChoice("Import", search.showImport, { search.showImport = true; search.showSaved = false })
        }

        if (search.showImport) {
            ImportPanel(search)
            return@Column
        }

        if (search.showSaved) {
            var filter by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf("") }
            val groups = lib.tracks.map { it.group }.filter { it.isNotBlank() }.distinct()
            val shown = lib.tracks.filter {
                (search.savedGroup.isBlank() || it.group == search.savedGroup) && (filter.isBlank() || listOf(it.title, it.artist, it.album).joinToString(" ").contains(filter.trim(), ignoreCase = true))
            }
            if (lib.tracks.isNotEmpty()) {
                if (groups.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AppChoice("All", search.savedGroup.isBlank(), { search.savedGroup = "" })
                    groups.forEach { g -> AppChoice(g, search.savedGroup == g, { search.savedGroup = g }) }
                }
                AppTextField(filter, { filter = it }, "Filter saved songs")
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppButton(onClick = { search.playSaved(shown, 0) }, enabled = shown.isNotEmpty()) { Text("Play all") }
                    AppButton(onClick = { search.playSavedShuffled(shown) }, enabled = shown.isNotEmpty()) { Text("Shuffle") }
                    AppButton(onClick = { search.downloadMissing(shown) }, enabled = shown.any { it.localPath == null }) { Text("Download not downloaded") }
                }
            }
            if (lib.tracks.isEmpty()) {
                Text("Nothing saved yet. Use + on a song, album or playlist to add it here. Downloaded songs also appear here, and play from the file.", Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
            } else LazyColumn(Modifier.weight(1f)) {
                items(shown.size) { i ->
                    val t: OnlineTrack = shown[i]
                    EntryRow(
                        t.title,
                        listOf(t.artist, t.album, if (t.localPath != null) "Downloaded" else "Streams", fmt(t.durationSec)).filter { it.isNotBlank() }.joinToString(" · "),
                        null, t.id, picks,
                    ) {
                        RowButtons(
                            onPlay = { search.playSaved(shown, i) }, saved = true, onAdd = null,
                            onDownload = { search.downloadSaved(t) }, downloaded = t.localPath != null,
                            onNext = { search.queueSaved(t, true) }, onQueue = { search.queueSaved(t, false) },
                            fav = favs.isFav(statsKeyOf(t.title, t.artist)), onFav = { favs.toggle(statsKeyOf(t.title, t.artist)) },
                            info = { infoOf(t.title, "Artist" to t.artist, "Album" to t.album, "Length" to fmt(t.durationSec), "Link" to (Stream.urlOf(t.id) ?: t.id), "Downloaded file" to (t.localPath ?: "")) },
                        )
                        IconButton(onClick = { lib.remove(t.id) }, modifier = Modifier.size(40.dp)) { Icon(Icons.Filled.Close, "Remove") }
                    }
                }
            }
            if (picks.any) {
                val chosen = shown.filter { it.id in picks.set }
                PickBar(
                    chosen.size, chosen.sumOf { it.durationSec },
                    listOf(
                        "Play" to { search.playSaved(chosen, 0) }, "Next" to { search.queueTracks(chosen, true) },
                        "Queue" to { search.queueTracks(chosen, false) }, "Download" to { search.downloadSavedMany(chosen.filter { it.localPath == null }) },
                        "Remove" to { chosen.forEach { lib.remove(it.id) } },
                    ),
                    { picks.set = shown.map { it.id }.toSet() }, { picks.set = emptySet() },
                )
            }
            return@Column
        }

        when {
            search.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { AppSpinner() }
            search.error != null -> Text(search.error ?: "", Modifier.padding(12.dp))
            search.results.isEmpty() -> Column(Modifier.padding(12.dp)) {
                Text("Search ${search.site.label} for songs${if (sectionsOf(search.site).size > 1) ", albums or playlists" else ""}. Pick another site from the list next to the search box.", style = MaterialTheme.typography.bodyMedium)
                if (search.recents.isNotEmpty()) {
                    Text("Recent searches", Modifier.padding(top = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall)
                    search.recents.forEach { r ->
                        Text(r, Modifier.fillMaxWidth().clickable { search.searchFor(r) }.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyLarge)
                    }
                    AppButton(onClick = { search.clearRecents() }, modifier = Modifier.padding(top = 4.dp)) { Text("Clear recent searches") }
                }
            }
            else -> Column(Modifier.weight(1f)) {
              LazyColumn(Modifier.weight(1f)) {
                items(search.results.size) { i ->
                    val e = search.results[i]
                    val sub = listOf(e.uploader.removeSuffix(" - Topic"), fmt(e.durationSec)).filter { it.isNotBlank() }.joinToString(" · ")
                    if (isCollection(e.url)) {
                        EntryRow(e.title, sub.ifBlank { if (search.section == OnlineSection.Albums) "Album" else "Playlist" }, { search.open(e) }, e.url, picks) {
                            RowButtons(
                                onPlay = { search.playCollection(e) }, saved = false, onAdd = { search.addCollection(e) },
                                onDownload = { search.downloadCollection(e) },
                                info = { infoOf(e.title, "Uploader" to e.uploader.removeSuffix(" - Topic"), "Link" to e.url) },
                            )
                        }
                    } else {
                        val t = Stream.idOf(e.url)?.let { lib.find(it) }
                        EntryRow(e.title, sub, null, e.url, picks) {
                            RowButtons(
                                onPlay = { search.playEntry(search.results.filter { !isCollection(it.url) }, search.results.filter { !isCollection(it.url) }.indexOf(e)) },
                                saved = t != null, onAdd = { search.addEntry(e) }, onDownload = { search.downloadEntry(e) },
                                downloaded = t?.localPath != null,
                                onNext = { search.queueEntry(e, true) }, onQueue = { search.queueEntry(e, false) },
                                fav = t?.let { favs.isFav(statsKeyOf(it.title, it.artist)) }, onFav = t?.let { x -> { favs.toggle(statsKeyOf(x.title, x.artist)) } },
                                info = { infoOf(e.title, "Uploader" to e.uploader.removeSuffix(" - Topic"), "Length" to fmt(e.durationSec), "Link" to e.url, "In library" to if (t != null) (if (t.localPath != null) "Yes, downloaded" else "Yes, streams") else "") },
                            )
                        }
                    }
                }
                item {
                    if (search.results.size >= search.limit && search.limit < 200) {
                        AppButton(onClick = { search.search(more = true) }, modifier = Modifier.fillMaxWidth().padding(8.dp)) { Text("More results") }
                    }
                }
            }
            if (picks.any && !search.loading && search.error == null) {
                val chosen = search.results.filter { it.url in picks.set }
                val tracks = chosen.filter { !isCollection(it.url) }
                val albums = chosen.filter { isCollection(it.url) }
                PickBar(
                    chosen.size, tracks.sumOf { it.durationSec },
                    listOf(
                        "Play" to { search.playEntry(tracks, 0) }, "Next" to { search.queueEntries(tracks, true) },
                        "Queue" to { search.queueEntries(tracks, false) },
                        "Add" to { if (tracks.isNotEmpty()) search.addMany(tracks, ""); albums.forEach { search.addCollection(it) } },
                        "Download" to { if (tracks.isNotEmpty()) search.downloadMany(tracks, ""); albums.forEach { search.downloadCollection(it) } },
                    ),
                    { picks.set = search.results.map { it.url }.toSet() }, { picks.set = emptySet() },
                )
            }
            }
        }
    }
}

@Composable
private fun ImportPanel(search: OnlineSearch) {
    val ctx = LocalContext.current
    val imp = ctx.app.onlineImport
    var link by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf("") }
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            val name = runCatching {
                ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            }.getOrNull()?.substringBeforeLast('.') ?: "Imported playlist"
            imp.fromCsv(uri, name)
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Import a playlist", style = MaterialTheme.typography.titleMedium)
        Text(
            "Paste a Spotify or YouTube / YouTube Music playlist or album link, or choose a CSV file (for example an Exportify export of a Spotify, " +
                "Apple Music, Deezer or Tidal playlist). Songs are added to Saved under the playlist's name. Spotify and CSV songs have to be found on YouTube Music one by one, " +
                "about a few seconds each, so keep the app open for long lists.",
            style = MaterialTheme.typography.bodySmall,
        )
        AppTextField(link, { link = it }, "Playlist link")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppButton(onClick = { imp.fromLink(link) }, enabled = link.isNotBlank() && !imp.running, tonal = true) { Text("Import link") }
            AppButton(onClick = { runCatching { pick.launch(arrayOf("text/*", "application/csv", "application/vnd.ms-excel", "application/octet-stream")) } }, enabled = !imp.running) { Text("Choose CSV file…") }
        }
        if (imp.running) {
            Text(
                if (imp.total == 0) "Reading the playlist…" else "${imp.done} of ${imp.total} · ${imp.added} added",
                style = MaterialTheme.typography.bodyMedium,
            )
            if (imp.current.isNotBlank()) Text(imp.current, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            AppButton(onClick = { imp.cancel() }) { Text("Cancel") }
        }
        imp.message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        if (!imp.running && imp.failed.isNotEmpty()) {
            Text("Not found on YouTube Music:", style = MaterialTheme.typography.titleSmall)
            imp.failed.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

/** Drop-down that picks the site searches go to. */
@Composable
fun SiteDropdown(site: SearchSource, onPick: (SearchSource) -> Unit, modifier: Modifier = Modifier) {
    var open by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    Box(modifier) {
        AppButton(onClick = { open = true }) { Text(site.label + " ▾") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            SearchSource.entries.forEach { s ->
                DropdownMenuItem(text = { Text(s.label + if (s == site) "  ✓" else "") }, onClick = { open = false; onPick(s) })
            }
        }
    }
}
