package com.varispeed.player.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.varispeed.player.app
import com.varispeed.player.data.Backup
import com.varispeed.player.data.MediaStoreLoader
import com.varispeed.player.data.PlaylistEntity
import com.varispeed.player.data.Song
import com.varispeed.player.data.StatsEntity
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
            songs.value = withContext(Dispatchers.IO) { MediaStoreLoader.load(getApplication<Application>()) }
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
                    Backup.import(getApplication<Application>().contentResolver, uri, db)
                }
                "Imported stats for $s songs and $p new playlists"
            }.getOrElse { "Import failed: ${it.message}" }
            onDone(msg)
        }
    }
}
