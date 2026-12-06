package com.varispeed.player.ytdl

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.varispeed.player.app
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Brings a playlist from elsewhere into the saved list: a Spotify link, a YouTube / YouTube Music playlist link, or a CSV file
 * (Exportify and similar exports, which also cover Apple Music, Deezer and Tidal). Songs from Spotify and CSV files have no YouTube
 * address, so each is found on YouTube Music first, one at a time, which takes a few seconds per song.
 */
class OnlineImport(private val ctx: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val app get() = ctx.app
    private var job: Job? = null

    var running by mutableStateOf(false)
        private set
    var total by mutableIntStateOf(0)
        private set
    var done by mutableIntStateOf(0)
        private set
    var added by mutableIntStateOf(0)
        private set
    var current by mutableStateOf("")
        private set
    var message by mutableStateOf<String?>(null)
        private set
    val failed = mutableListOf<String>()

    private fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_LONG).show()

    fun cancel() { job?.cancel() }

    fun fromLink(input: String) {
        val text = input.trim()
        if (text.isEmpty() || running) return
        begin()
        job = scope.launch {
            try {
                if (Spotify.isSpotify(text)) {
                    val l = withContext(Dispatchers.IO) { Spotify.lookup(app.settings, text) }
                    importMatched(l.entries.mapNotNull { it.sp }, l.title)
                } else {
                    val l = withContext(Dispatchers.IO) { Ytdl.lookup(ctx, text, SearchSource.YouTube, 1000) }
                    val tracks = l.entries.mapIndexedNotNull { i, e ->
                        val id = Stream.videoIdOf(e.url) ?: return@mapIndexedNotNull null
                        OnlineTrack(id, e.title, e.uploader.removeSuffix(" - Topic").trim(), "", e.durationSec, "", "", 0, null, l.title)
                    }
                    total = tracks.size; done = tracks.size
                    added = app.onlineLibrary.add(tracks)
                    finish(l.title)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                message = "Cancelled after $added added."; running = false
            } catch (e: Exception) {
                message = e.message ?: "Import failed"; running = false
            }
        }
    }

    fun fromCsv(uri: Uri, name: String) {
        if (running) return
        begin()
        job = scope.launch {
            try {
                val tracks = withContext(Dispatchers.IO) {
                    val text = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: throw IOException("Couldn't open the file")
                    parseCsv(text)
                }
                if (tracks.isEmpty()) throw IOException("No songs found. The file needs a header row with columns such as Track Name and Artist Name.")
                importMatched(tracks, name)
            } catch (e: kotlinx.coroutines.CancellationException) {
                message = "Cancelled after $added added."; running = false
            } catch (e: Exception) {
                message = e.message ?: "Import failed"; running = false
            }
        }
    }

    private fun begin() {
        running = true; total = 0; done = 0; added = 0; current = ""; message = null; failed.clear()
    }

    private suspend fun importMatched(tracks: List<SpTrack>, group: String) {
        total = tracks.size
        val sep = (app.settings.artistSeparators.firstOrNull() ?: ';').toString() + " "
        for ((i, sp) in tracks.withIndex()) {
            current = "${sp.artists.firstOrNull().orEmpty()} - ${sp.title}"
            val r = withContext(Dispatchers.IO) { runCatching { SpotifyMatch.find(ctx, sp, -(i + 1L)) } }
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            val found = r.getOrNull()
            val id = found?.first?.let { Stream.videoIdOf(it) }
            if (id != null) {
                val t = OnlineTrack(
                    id, sp.title, sp.artists.joinToString(sep), sp.album, sp.durationSec, sp.coverUrl, sp.year, sp.trackNo, null, group,
                )
                added += app.onlineLibrary.add(listOf(t))
            } else failed.add(current)
            done = i + 1
        }
        finish(group)
    }

    private fun finish(group: String) {
        running = false
        current = ""
        message = "Imported $added of $total from \"$group\"" + if (failed.isNotEmpty()) "; ${failed.size} not found." else "."
        toast(message ?: "")
    }

    /** Reads a CSV with a header row; understands Exportify and plain title/artist/album files. */
    internal fun parseCsv(text: String): List<SpTrack> {
        val rows = ArrayList<List<String>>()
        var field = StringBuilder()
        var row = ArrayList<String>()
        var quoted = false
        var i = 0
        val t = text.removePrefix("﻿")
        while (i < t.length) {
            val c = t[i]
            when {
                quoted && c == '"' && i + 1 < t.length && t[i + 1] == '"' -> { field.append('"'); i++ }
                c == '"' -> quoted = !quoted
                !quoted && c == ',' -> { row.add(field.toString()); field = StringBuilder() }
                !quoted && (c == '\n' || c == '\r') -> {
                    if (c == '\r' && i + 1 < t.length && t[i + 1] == '\n') i++
                    row.add(field.toString()); field = StringBuilder()
                    if (row.any { it.isNotBlank() }) rows.add(row)
                    row = ArrayList()
                }
                else -> field.append(c)
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) { row.add(field.toString()); if (row.any { it.isNotBlank() }) rows.add(row) }
        if (rows.size < 2) return emptyList()
        val head = rows[0].map { it.trim().lowercase() }
        fun col(vararg names: String) = head.indexOfFirst { h -> names.any { h == it || h.startsWith(it) } }
        val cTitle = col("track name", "title", "song", "name", "track")
        val cArtist = col("artist name", "artist", "artists")
        val cAlbum = col("album name", "album")
        val cDur = col("duration (ms)", "duration_ms", "duration")
        val cDate = col("release date", "year")
        if (cTitle < 0) return emptyList()
        return rows.drop(1).mapIndexedNotNull { n, r ->
            val title = r.getOrNull(cTitle)?.trim().orEmpty()
            if (title.isEmpty()) return@mapIndexedNotNull null
            val artists = r.getOrNull(cArtist)?.split(';', ',')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()
            val dur = r.getOrNull(cDur)?.trim()?.toDoubleOrNull()?.let { if (it > 10_000) (it / 1000).toInt() else it.toInt() } ?: 0
            SpTrack("csv$n", title, artists, r.getOrNull(cAlbum)?.trim().orEmpty(), "", 0, 0, r.getOrNull(cDate)?.trim().orEmpty().take(4), dur, "")
        }
    }
}
