package com.varispeed.player.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.varispeed.player.app
import com.varispeed.player.data.Backup
import com.varispeed.player.data.LibraryCache
import com.varispeed.player.data.MediaStoreLoader
import com.varispeed.player.data.PlaylistEntity
import com.varispeed.player.data.StatsKeys
import com.varispeed.player.data.PlaylistIo
import com.varispeed.player.data.Song
import androidx.compose.runtime.snapshotFlow
import com.varispeed.player.data.statsKeyOf
import com.varispeed.player.data.StatsEntity
import com.varispeed.player.data.StatsKeys
import com.varispeed.player.tags.AudioTags
import com.varispeed.player.tags.TagEdit
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PlaylistEntry(val itemId: Long, val song: Song?)

class LibraryViewModel(application: Application) : AndroidViewModel(application) {

    private val db = application.app.db

    val songs = MutableStateFlow<List<Song>>(emptyList())
    val loading = MutableStateFlow(false)

    val stats: StateFlow<Map<String, StatsEntity>> =
        db.statsDao().observeAll()
            .map { list -> list.associateBy { it.path } }
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val playlists: StateFlow<List<PlaylistEntity>> =
        db.playlistDao().observePlaylists()
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Every playlist's song paths, for sorting playlists by size and length. */
    val playlistPaths: StateFlow<Map<Long, List<String>>> =
        db.playlistDao().observeAllItems().map { all -> all.groupBy { it.playlistId }.mapValues { e -> e.value.map { it.path } } }
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    private val byPath: StateFlow<Map<String, Song>> =
        combine(songs, getApplication<Application>().app.onlineLibrary.changes, snapshotFlow { getApplication<Application>().app.settings.offlineMode }) { list, _, offline ->
            val m = HashMap<String, Song>(list.size + 64)
            list.forEach { m[it.path] = it }
            if (!offline) getApplication<Application>().app.onlineLibrary.tracks.toList().forEach { t -> m["ytm:${t.id}"] = t.toSong() }
            m as Map<String, Song>
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    init {
        // Show the last known library right away; refresh() replaces it with the real one a moment later.
        viewModelScope.launch {
            val cached = withContext(Dispatchers.IO) { LibraryCache.read(getApplication<Application>()) }
            if (cached != null && songs.value.isEmpty()) songs.value = cached
        }
    }

    fun refresh() {
        viewModelScope.launch {
            loading.value = true
            val loaded = withContext(Dispatchers.IO) { MediaStoreLoader.load(getApplication<Application>()) }
            runCatching { StatsKeys.migrateLegacy(db, loaded) }
            songs.value = loaded
            loading.value = false
            withContext(Dispatchers.IO) { LibraryCache.write(getApplication<Application>(), loaded) }
        }
    }

    /** Gives [to] the listening history of [from] (play count, last played, saved speed, favorite, play log). [move] clears [from] afterwards. */
    fun transferStats(from: Song, to: Song, move: Boolean, toast: (String) -> Unit) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val a = from.statsKey
            val b = to.statsKey
            if (a == b) { toast("These two songs already share their stats"); return@launch }
            val n = withContext(Dispatchers.IO) {
                StatsKeys.carryOver(db, a, b, move)
                ctx.app.playLog.rekey(a, b, move)
                ctx.app.skipLog.rekey(a, b, move)
            }
            val favs = ctx.app.favorites
            if (favs.isFav(a)) { favs.set(b, true); if (move) favs.set(a, false) }
            toast((if (move) "Moved" else "Copied") + " the stats of \"${from.title}\" to \"${to.title}\"" + if (n > 0) " ($n logged plays)" else "")
        }
    }

    /** Runs a file operation off the main thread, fixes playlists that pointed at moved files, rescans and reloads the library. */
    fun runFileOp(toast: (String) -> Unit, op: () -> com.varispeed.player.data.FileOps.Out) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val out = withContext(Dispatchers.IO) {
                val o = runCatching(op).getOrElse { com.varispeed.player.data.FileOps.Out("Failed: ${it.message}") }
                o.repaths.forEach { (a, b) -> runCatching { db.playlistDao().repath(a, b) } }
                val paths = o.scan.distinct().toTypedArray()
                if (paths.isNotEmpty()) {
                    val latch = java.util.concurrent.CountDownLatch(paths.size)
                    android.media.MediaScannerConnection.scanFile(ctx, paths, null) { _, _ -> latch.countDown() }
                    latch.await(30, java.util.concurrent.TimeUnit.SECONDS)
                }
                o
            }
            ctx.app.fileTick++
            refresh()
            toast(out.message)
        }
    }

    fun playlistEntries(id: Long): Flow<List<PlaylistEntry>> =
        combine(db.playlistDao().observeItems(id), byPath) { items, map ->
            items.map { PlaylistEntry(it.id, map[it.path]) }
        }

    fun createPlaylist(name: String, firstSong: Song? = null) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            val id = db.playlistDao().insertPlaylist(PlaylistEntity(name = clean))
            if (firstSong != null) db.playlistDao().addPath(id, firstSong.path)
        }
    }

    /** New playlist from file paths in order (used by "save queue as playlist"). */
    fun savePlaylist(name: String, paths: List<String>) {
        val clean = name.trim()
        if (clean.isEmpty() || paths.isEmpty()) return
        viewModelScope.launch {
            val id = db.playlistDao().insertPlaylist(PlaylistEntity(name = clean))
            paths.forEach { db.playlistDao().addPath(id, it) }
        }
    }

    fun addToPlaylist(playlistId: Long, song: Song) {
        viewModelScope.launch { db.playlistDao().addPath(playlistId, song.path) }
    }

    fun removeFromPlaylist(itemId: Long) {
        viewModelScope.launch { db.playlistDao().deleteItem(itemId) }
    }

    fun deletePlaylist(id: Long) {
        viewModelScope.launch { db.playlistDao().deletePlaylist(id) }
    }

    /** Writes the playlist as an .m3u file. Songs missing from the library are left out. */
    fun exportPlaylist(playlistId: Long, uri: android.net.Uri, onDone: (String) -> Unit) {
        viewModelScope.launch {
            val msg = runCatching {
                val songsInList = withContext(Dispatchers.IO) {
                    val map = byPath.value
                    db.playlistDao().items(playlistId).mapNotNull { map[it.path] }
                }
                withContext(Dispatchers.IO) { PlaylistIo.write(getApplication<Application>().contentResolver, uri, songsInList) }
                "Exported ${songsInList.size} songs"
            }.getOrElse { "Export failed: ${it.message}" }
            onDone(msg)
        }
    }

    /** Reads an .m3u/.m3u8 file into a new playlist named after the file. */
    fun importPlaylist(uri: android.net.Uri, onDone: (String) -> Unit) {
        viewModelScope.launch {
            val resolver = getApplication<Application>().contentResolver
            val msg = runCatching {
                val name = PlaylistIo.nameFromFile(
                    resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                        if (it.moveToFirst()) it.getString(0) else null
                    }
                )
                val entries = withContext(Dispatchers.IO) { PlaylistIo.read(resolver, uri) }
                val m = PlaylistIo.match(entries, songs.value)
                if (m.songs.isEmpty()) {
                    "No songs from \"$name\" were found in your library (${entries.size} entries)"
                } else {
                    val id = db.playlistDao().insertPlaylist(PlaylistEntity(name = name))
                    m.songs.forEach { db.playlistDao().addPath(id, it.path) }
                    "Imported \"$name\": ${m.songs.size} songs" + if (m.missing > 0) ", ${m.missing} not found" else ""
                }
            }.getOrElse { "Import failed: ${it.message}" }
            onDone(msg)
        }
    }

    fun exportBackup(uri: android.net.Uri, onDone: (String) -> Unit) {
        viewModelScope.launch {
            val msg = runCatching {
                withContext(Dispatchers.IO) { Backup.export(getApplication<Application>().contentResolver, uri, db, getApplication<Application>().app.playLog, getApplication<Application>().app.favorites) }
                "Backup saved"
            }.getOrElse { "Export failed: ${it.message}" }
            onDone(msg)
        }
    }

    fun importBackup(uri: android.net.Uri, onDone: (String) -> Unit) {
        viewModelScope.launch {
            val msg = runCatching {
                val (s, p) = withContext(Dispatchers.IO) {
                    Backup.import(getApplication<Application>().contentResolver, uri, db, songs.value, getApplication<Application>().app.playLog, getApplication<Application>().app.favorites)
                }
                "Imported stats for $s songs and $p new playlists"
            }.getOrElse { "Import failed: ${it.message}" }
            onDone(msg)
        }
    }

    /** Sets [artist] and/or [album] (null = keep) on every song, carrying play history along when the artist changes. */
    fun saveTagsBatch(list: List<Song>, artist: String?, album: String?, albumArtist: String?, genre: String?, year: String?, onDone: (String) -> Unit) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val written = mutableListOf<Song>()
            val problems = mutableListOf<String>()
            withContext(Dispatchers.IO) {
                for (s in list) {
                    val edit = TagEdit().apply { this.artist = artist; this.album = album; this.albumArtist = albumArtist; this.genre = genre; this.year = year }
                    runCatching { AudioTags.write(File(s.path), edit) }
                        .onSuccess { written += s }
                        .onFailure { problems += "${s.title}: ${it.message ?: it.javaClass.simpleName}" }
                }
            }
            if (artist != null) {
                val writtenPaths = written.map { it.path }.toSet()
                for (s in written) {
                    val newKey = statsKeyOf(s.title, artist)
                    if (newKey == s.statsKey) continue
                    val sharedElsewhere = songs.value.any { it.path !in writtenPaths && it.statsKey == s.statsKey }
                    runCatching { StatsKeys.carryOver(db, s.statsKey, newKey, move = !sharedElsewhere) }
                    ctx.app.favorites.let { f -> if (f.isFav(s.statsKey)) { f.set(newKey, true); if (!sharedElsewhere) f.set(s.statsKey, false) } }
                }
            }
            if (written.isEmpty()) {
                onDone("Could not save: " + problems.take(3).joinToString("; "))
                return@launch
            }
            val remaining = java.util.concurrent.atomic.AtomicInteger(written.size)
            android.media.MediaScannerConnection.scanFile(ctx, written.map { it.path }.toTypedArray(), null) { _, _ ->
                if (remaining.decrementAndGet() == 0) viewModelScope.launch { ArtCache.invalidate(); refresh() }
            }
            val msg = "Saved ${written.size} file" + (if (written.size == 1) "" else "s")
            onDone(if (problems.isEmpty()) msg else "$msg. Failed: " + problems.take(3).joinToString("; "))
        }
    }

    /** Writes a different [TagEdit] into each song (used by online matching), then moves history and refreshes. */
    fun applyEdits(edits: List<Pair<Song, TagEdit>>, onDone: (String) -> Unit) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val written = mutableListOf<Pair<Song, TagEdit>>()
            val problems = mutableListOf<String>()
            withContext(Dispatchers.IO) {
                for ((s, e) in edits) {
                    runCatching { AudioTags.write(File(s.path), e) }
                        .onSuccess { written += s to e }
                        .onFailure { problems += "${s.title}: ${it.message ?: it.javaClass.simpleName}" }
                }
            }
            val writtenPaths = written.map { it.first.path }.toSet()
            for ((s, e) in written) {
                val newKey = statsKeyOf(e.title ?: s.title, e.artist ?: s.artist)
                if (newKey == s.statsKey) continue
                val sharedElsewhere = songs.value.any { it.path !in writtenPaths && it.statsKey == s.statsKey }
                runCatching { StatsKeys.carryOver(db, s.statsKey, newKey, move = !sharedElsewhere) }
                ctx.app.favorites.let { f -> if (f.isFav(s.statsKey)) { f.set(newKey, true); if (!sharedElsewhere) f.set(s.statsKey, false) } }
            }
            if (written.isEmpty()) {
                onDone("Could not save: " + problems.take(3).joinToString("; "))
                return@launch
            }
            val remaining = java.util.concurrent.atomic.AtomicInteger(written.size)
            android.media.MediaScannerConnection.scanFile(ctx, written.map { it.first.path }.toTypedArray(), null) { _, _ ->
                if (remaining.decrementAndGet() == 0) viewModelScope.launch { ArtCache.invalidate(); refresh() }
            }
            val msg = "Saved ${written.size} file" + (if (written.size == 1) "" else "s")
            onDone(if (problems.isEmpty()) msg else "$msg. Failed: " + problems.take(3).joinToString("; "))
        }
    }

    /**
     * Writes tags into the file(s), refreshes the library, and moves listening history along when title/artist changed.
     * [coverTargets] are extra songs (the rest of the album) that only get the cover art.
     */
    fun saveTags(song: Song, edit: TagEdit, coverTargets: List<Song>, onDone: (String) -> Unit) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val problems = mutableListOf<String>()
            val written = mutableListOf<String>()
            withContext(Dispatchers.IO) {
                runCatching { AudioTags.write(File(song.path), edit) }
                    .onSuccess { written += song.path }
                    .onFailure { problems += "${song.title}: ${it.message ?: it.javaClass.simpleName}" }
                if (edit.art != null || edit.removeArt) {
                    val artOnly = TagEdit().apply { art = edit.art; removeArt = edit.removeArt }
                    for (other in coverTargets) {
                        if (other.path == song.path) continue
                        runCatching { AudioTags.write(File(other.path), artOnly) }
                            .onSuccess { written += other.path }
                            .onFailure { problems += "${other.title}: ${it.message ?: it.javaClass.simpleName}" }
                    }
                }
            }
            if (song.path in written) {
                val newKey = statsKeyOf(edit.title ?: song.title, edit.artist ?: song.artist)
                if (newKey != song.statsKey) {
                    val sharedElsewhere = songs.value.any { it.path != song.path && it.statsKey == song.statsKey }
                    runCatching { StatsKeys.carryOver(db, song.statsKey, newKey, move = !sharedElsewhere) }
                }
            }
            if (written.isEmpty()) {
                onDone("Could not save: " + problems.joinToString("; "))
                return@launch
            }
            // Let MediaStore pick up the changes, then reload the list and art.
            val remaining = java.util.concurrent.atomic.AtomicInteger(written.size)
            android.media.MediaScannerConnection.scanFile(ctx, written.toTypedArray(), null) { _, _ ->
                if (remaining.decrementAndGet() == 0) {
                    viewModelScope.launch { ArtCache.invalidate(); refresh() }
                }
            }
            val msg = "Saved ${written.size} file" + (if (written.size == 1) "" else "s")
            onDone(if (problems.isEmpty()) msg else "$msg. Failed: " + problems.joinToString("; "))
        }
    }
}
