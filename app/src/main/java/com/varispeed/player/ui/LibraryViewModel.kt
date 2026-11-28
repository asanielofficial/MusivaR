package com.varispeed.player.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.varispeed.player.app
import com.varispeed.player.data.Backup
import com.varispeed.player.data.MediaStoreLoader
import com.varispeed.player.data.PlaylistEntity
import com.varispeed.player.data.Song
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

    private val byPath: StateFlow<Map<String, Song>> =
        songs.map { list -> list.associateBy { it.path } }
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    fun refresh() {
        viewModelScope.launch {
            loading.value = true
            val loaded = withContext(Dispatchers.IO) { MediaStoreLoader.load(getApplication<Application>()) }
            runCatching { StatsKeys.migrateLegacy(db, loaded) }
            songs.value = loaded
            loading.value = false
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

    fun exportBackup(uri: android.net.Uri, onDone: (String) -> Unit) {
        viewModelScope.launch {
            val msg = runCatching {
                withContext(Dispatchers.IO) { Backup.export(getApplication<Application>().contentResolver, uri, db) }
                "Backup saved"
            }.getOrElse { "Export failed: ${it.message}" }
            onDone(msg)
        }
    }

    fun importBackup(uri: android.net.Uri, onDone: (String) -> Unit) {
        viewModelScope.launch {
            val msg = runCatching {
                val (s, p) = withContext(Dispatchers.IO) {
                    Backup.import(getApplication<Application>().contentResolver, uri, db, songs.value)
                }
                "Imported stats for $s songs and $p new playlists"
            }.getOrElse { "Import failed: ${it.message}" }
            onDone(msg)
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
