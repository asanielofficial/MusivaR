package com.varispeed.player.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.varispeed.player.data.Song
import com.varispeed.player.app
import com.varispeed.player.online.Discogs
import com.varispeed.player.online.MusicBrainz
import com.varispeed.player.online.Matcher
import com.varispeed.player.online.ReleaseHit
import com.varispeed.player.online.ReleaseInfo
import com.varispeed.player.online.TrackMatch
import com.varispeed.player.tags.TagEdit
import com.varispeed.player.online.RTrack
import kotlinx.coroutines.launch

private val FIELDS = listOf("Title", "Artist", "Album", "Album artist", "Track", "Disc", "Genre", "Year", "Cover")

/**
 * Looks the selected songs up on MusicBrainz, one album at a time: pick a release, review the before/after list
 * with per-field and per-song checkboxes, then write. Nothing is written until "Write" is pressed.
 */
@Composable
fun MatchScreen(
    songs: List<Song>,
    onApply: (List<Pair<Song, TagEdit>>, (String) -> Unit) -> Unit,
    onClose: () -> Unit,
) {
    val ctx = LocalContext.current
    var allowed by remember { mutableStateOf(canWriteFiles()) }
    val groups = remember(songs) {
        songs.groupBy { it.albumId }.values
            .map { g -> g.sortedWith(compareBy({ it.disc }, { it.trackNo }, { it.path })) }
    }
    var index by remember { mutableStateOf(0) }
    BackHandler { onClose() }

    AppBackground(Modifier.pointerInput(Unit) {}) {
        Column(Modifier.systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().titleBar(), verticalAlignment = Alignment.CenterVertically) {
                ProvideTitleColors {
                    TitleIconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                    Text(
                        if (groups.size > 1) "Match online (${index + 1}/${groups.size})" else "Match online",
                        style = titleTextStyle(),
                    )
                }
            }
            if (!allowed) {
                Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
                    Text("Writing tags needs \"All files access\". Open Edit tags on any song once to grant it, then come back.")
                    AppButton(onClick = { allowed = canWriteFiles() }, Modifier.padding(top = 16.dp), tonal = true) { Text("Check again") }
                }
            } else {
                val next = { if (index + 1 >= groups.size) onClose() else index += 1 }
                androidx.compose.runtime.key(index) {
                    MatchAlbum(
                        group = groups[index.coerceAtMost(groups.size - 1)],
                        onApply = { edits ->
                            if (edits.isEmpty()) next()
                            else onApply(edits) { msg ->
                                android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_SHORT).show()
                                next()
                            }
                        },
                        onSkip = next,
                    )
                }
            }
        }
    }
}

private fun <T> List<T>.mostCommon(): T? = groupingBy { it }.eachCount().maxByOrNull { it.value }?.key

@Composable
private fun MatchAlbum(group: List<Song>, onApply: (List<Pair<Song, TagEdit>>) -> Unit, onSkip: () -> Unit) {
    val scope = rememberCoroutineScope()
    var albumQ by remember { mutableStateOf(group.map { it.album }.filter { it.isNotBlank() }.mostCommon() ?: "") }
    var artistQ by remember {
        mutableStateOf(
            group.map { it.albumArtist }.filter { it.isNotBlank() }.mostCommon()
                ?: group.map { it.artist }.filter { it.isNotBlank() }.mostCommon() ?: ""
        )
    }
    val settings = LocalContext.current.app.settings
    // A single song can be looked up by its own title (finds every release it appears on), which also works when it has no album tag.
    val single = group.size == 1
    var bySong by remember { mutableStateOf(single && albumQ.isBlank()) }
    var songQ by remember { mutableStateOf(group.first().title) }
    var source by remember { mutableStateOf(if (settings.matchSource == 1 && settings.discogsToken.isNotBlank()) 1 else 0) }
    val token = settings.discogsToken.trim()
    var searchTick by remember { mutableStateOf(1) }
    var pickIdx by remember { mutableStateOf(-1) }
    var searching by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var hits by remember { mutableStateOf<List<ReleaseHit>>(emptyList()) }

    var loadingRelease by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf<ReleaseInfo?>(null) }
    var cover by remember { mutableStateOf<ByteArray?>(null) }
    var matches by remember { mutableStateOf<List<TrackMatch>>(emptyList()) }
    val fieldOn = remember { mutableStateListOf(*Array(FIELDS.size) { true }) }
    val songOn = remember { mutableStateListOf<Boolean>() }

    LaunchedEffect(searchTick, source) {
        if ((if (bySong) songQ else albumQ).isBlank()) return@LaunchedEffect
        if (source == 1 && token.isEmpty()) { hits = emptyList(); error = null; return@LaunchedEffect }
        searching = true; error = null
        try {
            hits = if (source == 1) Discogs.search(if (bySong) songQ else albumQ, artistQ.ifBlank { null }, token, bySong)
            else if (bySong) MusicBrainz.searchSong(songQ, artistQ.ifBlank { null })
            else MusicBrainz.search(albumQ, artistQ.ifBlank { null })
        } catch (e: MusicBrainz.NetworkException) {
            error = e.message; hits = emptyList()
        } catch (e: Exception) {
            error = e.message ?: "Lookup failed"; hits = emptyList()
        }
        searching = false
    }

    var findingCover by remember { mutableStateOf(false) }

    fun choose(h: ReleaseHit) {
        scope.launch {
            loadingRelease = true; error = null
            try {
                val r = if (source == 1) Discogs.release(h.id, token) else MusicBrainz.release(h.id)
                cover = if (source == 1) Discogs.cover(r.coverUrl, token) else MusicBrainz.cover(h.id)
                val m = Matcher.match(group, r)
                matches = m
                songOn.clear(); songOn.addAll(m.map { it.track != null && it.score >= 0.55f })
                info = r
            } catch (e: Exception) {
                error = e.message ?: "Lookup failed"
            }
            loadingRelease = false
        }
    }

    val r = info
    if (findingCover) {
        val name = if (single) songQ else albumQ.ifBlank { songQ }
        CoverPickerContent(
            initialQuery = "$artistQ $name".trim(),
            // From the search page the picture is written at once; from the review it replaces the release's cover.
            confirmLabel = if (r != null) "Use this cover" else if (single) "Write cover" else "Write to ${group.size} songs",
            onPick = { bytes ->
                findingCover = false
                if (r == null) onApply(group.map { it to TagEdit().apply { art = bytes } })
                else {
                    cover = bytes
                    fieldOn[8] = true
                }
            },
            onClose = { findingCover = false },
        )
        return
    }
    if (r == null) {
        BackHandler(enabled = false) {}
        Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${group.size} song${if (group.size == 1) "" else "s"} · pick the matching release", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Source", style = MaterialTheme.typography.bodySmall)
                AppChoice("MusicBrainz", source == 0, { source = 0; settings.matchSource = 0 })
                AppChoice("Discogs", source == 1, { source = 1; settings.matchSource = 1 })
            }
            if (source == 1 && token.isEmpty()) {
                Text("Discogs needs your personal token: create one at discogs.com/settings/developers and paste it in Settings > Library.", color = MaterialTheme.colorScheme.error)
            }
            if (single) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Search by", style = MaterialTheme.typography.bodySmall)
                AppChoice("Song title", bySong, { bySong = true })
                AppChoice("Album", !bySong, { bySong = false })
            }
            if (bySong) AppTextField(songQ, { songQ = it }, "Song title") else AppTextField(albumQ, { albumQ = it }, "Album")
            AppTextField(artistQ, { artistQ = it }, "Artist (optional)")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                AppButton({ searchTick++ }, enabled = (if (bySong) songQ else albumQ).isNotBlank() && !searching) { Text("Search") }
                AppButton(onSkip, tonal = true) { Text(if (single) "Skip" else "Skip album") }
                if (searching || loadingRelease) AppSpinner()
            }
            AppButton({ findingCover = true }, tonal = true) { Text("Cover from SoundCloud / Bandcamp…") }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (!searching && error == null && hits.isEmpty()) Text("No releases found. Try a shorter album name or drop the artist.", style = MaterialTheme.typography.bodySmall)
            LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                items(hits, key = { it.id }) { h ->
                    Column(Modifier.fillMaxWidth().clickable(enabled = !loadingRelease) { choose(h) }.padding(vertical = 8.dp)) {
                        Text(h.title + if (h.note.isNotEmpty()) " (${h.note})" else "", style = MaterialTheme.typography.bodyLarge)
                        val bits = listOf(h.artist, h.date, h.country, h.note.takeIf { source == 1 }.orEmpty(), "${h.trackCount} tracks", "${h.score}%").filter { it.isNotEmpty() && it != "0 tracks" && it != "0%" }
                        Text(
                            bits.joinToString(" · ") + if (h.trackCount == group.size) " · same track count" else "",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
        return
    }

    // Review
    BackHandler { info = null; matches = emptyList() }
    fun edits(): List<Pair<Song, TagEdit>> = matches.mapIndexedNotNull { i, m ->
        if (!songOn.getOrElse(i) { false }) return@mapIndexedNotNull null
        val s = m.song
        val t = m.track
        if (t == null) {
            // No track paired: the cover can still be written.
            if (!(fieldOn[8] && cover != null)) return@mapIndexedNotNull null
            return@mapIndexedNotNull s to TagEdit().apply { art = cover }
        }
        val e = TagEdit()
        if (fieldOn[0] && t.title.isNotBlank() && t.title != s.title) e.title = t.title
        val ta = t.artist.ifBlank { r.albumArtist }
        if (fieldOn[1] && ta.isNotBlank() && ta != s.artist) e.artist = ta
        if (fieldOn[2] && r.title.isNotBlank() && r.title != s.album) e.album = r.title
        if (fieldOn[3] && r.albumArtist.isNotBlank() && r.albumArtist != s.albumArtist) e.albumArtist = r.albumArtist
        if (fieldOn[4] && t.number > 0 && t.number != s.trackNo % 1000) e.track = t.number.toString()
        if (fieldOn[5] && t.disc > 0 && (t.disc != s.disc) && (t.disc > 1 || s.disc != 0)) e.disc = t.disc.toString()
        val g = r.genres.firstOrNull()
        if (fieldOn[6] && g != null && g != s.genre) e.genre = g
        if (fieldOn[7] && r.year.isNotEmpty() && r.year != s.year.toString()) e.year = r.year
        if (fieldOn[8] && cover != null) e.art = cover
        if (e.isEmpty) null else s to e
    }

    val matched = matches.count { it.track != null }
    if (pickIdx in matches.indices) {
        val i = pickIdx
        val taken = matches.mapNotNull { it.track }.toSet()
        fun assign(t: RTrack?) {
            val list = matches.toMutableList()
            if (t != null) {
                val other = list.indexOfFirst { it.track === t }
                if (other >= 0 && other != i) { list[other] = TrackMatch(list[other].song, null, 0f); if (other < songOn.size) songOn[other] = false }
            }
            list[i] = TrackMatch(list[i].song, t, if (t != null) 1f else 0f)
            matches = list
            if (i < songOn.size) songOn[i] = t != null
            pickIdx = -1
        }
        AlertDialog(
            onDismissRequest = { pickIdx = -1 },
            title = { Text(matches[i].song.title, maxLines = 2) },
            text = {
                LazyColumn(Modifier.fillMaxWidth()) {
                    items(r.tracks.size + 1) { n ->
                        val t = r.tracks.getOrNull(n - 1)
                        val label = if (t == null) "No match (leave this song alone)" else
                            "${if (r.tracks.any { it.disc > 1 }) "${t.disc}-" else ""}${t.number}. ${t.title}" + if (t in taken && matches[i].track !== t) "  (used)" else ""
                        Text(label, Modifier.fillMaxWidth().clickable { assign(t) }.padding(vertical = 10.dp), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            },
            confirmButton = {},
            dismissButton = { AppButton({ pickIdx = -1 }, tonal = true) { Text("Cancel") } },
        )
    }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(r.title, style = MaterialTheme.typography.titleMedium)
            Text(
                listOf(r.albumArtist, r.year, r.genres.firstOrNull() ?: "", if (cover != null) "cover found" else "no cover").filter { it.isNotEmpty() }.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
            )
            Text("Matched $matched of ${group.size} songs (release has ${r.tracks.size} tracks)", style = MaterialTheme.typography.bodySmall)
            // One song or a few from an album are expected not to match the release's track count.
            val lowQuality = matched < maxOf(1.0, group.size / 2.0) || (group.size > 3 && kotlin.math.abs(r.tracks.size - group.size) > maxOf(2, group.size / 4))
            if (lowQuality) {
                Text(
                    "This release may be the wrong one: " + (if (r.tracks.size != group.size) "it has ${r.tracks.size} tracks and you have ${group.size} songs" else "few songs matched") +
                        ". Go back to pick another, or check each song before writing.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                AppButton(
                    onClick = {
                        for (k in fieldOn.indices) fieldOn[k] = k == 8
                        for (k in songOn.indices) songOn[k] = true
                    },
                    enabled = cover != null, tonal = true,
                ) { Text("Cover only") }
                AppButton(onClick = { for (k in fieldOn.indices) fieldOn[k] = true }) { Text("All fields") }
                AppButton(onClick = { findingCover = true }, tonal = true) { Text("Other cover…") }
            }
            FIELDS.chunked(3).forEachIndexed { row, names ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    names.forEachIndexed { col, name ->
                        val idx = row * 3 + col
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            AppToggle(fieldOn[idx], { fieldOn[idx] = it })
                            Text(name, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                        }
                    }
                }
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp)) {
            items(matches.size) { i ->
                val m = matches[i]
                val t = m.track
                Row(Modifier.fillMaxWidth().clickable { pickIdx = i }.padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
                    AppToggle(songOn.getOrElse(i) { false }, { if (i < songOn.size) songOn[i] = it }, Modifier.padding(top = 2.dp))
                    Column(Modifier.weight(1f)) {
                        Text(m.song.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                        if (t == null) {
                            Text("No match in this release · tap to choose a track" + if (cover != null) " (or switch on to write only the cover)" else "", style = MaterialTheme.typography.bodySmall)
                        } else {
                            val ta = t.artist.ifBlank { r.albumArtist }
                            val lines = buildList {
                                if (fieldOn[0] && t.title != m.song.title) add("Title: ${m.song.title} → ${t.title}")
                                if (fieldOn[1] && ta != m.song.artist) add("Artist: ${m.song.artist} → $ta")
                                if (fieldOn[4] && t.number != m.song.trackNo % 1000) add("Track: ${m.song.trackNo % 1000} → ${t.number}")
                                if (fieldOn[5] && t.disc > 1 && t.disc != m.song.disc) add("Disc: ${m.song.disc} → ${t.disc}")
                            }
                            Text("→ ${if (r.tracks.any { it.disc > 1 }) "${t.disc}-" else ""}${t.number}. ${t.title}  (tap to change)", style = MaterialTheme.typography.bodySmall)
                            if (lines.isEmpty()) Text("Already matches", style = MaterialTheme.typography.bodySmall)
                            lines.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            AppButton({ info = null; matches = emptyList() }) { Text("Back") }
            AppButton(onSkip, tonal = true) { Text("Skip") }
            val list = edits()
            AppButton({ onApply(list) }, enabled = list.isNotEmpty(), tonal = true) {
                Text("Write ${list.size} file${if (list.size == 1) "" else "s"}")
            }
        }
    }
}
