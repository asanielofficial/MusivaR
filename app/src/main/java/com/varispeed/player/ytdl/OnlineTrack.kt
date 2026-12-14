package com.varispeed.player.ytdl

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.compose.runtime.mutableStateListOf
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.varispeed.player.data.EXTRA_ALBUM_ID
import com.varispeed.player.data.EXTRA_STATS_KEY
import com.varispeed.player.data.statsKeyOf
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A YouTube Music song that is streamed, saved to the library, or both. [localPath] is set once it has been downloaded. */
data class OnlineTrack(
    val id: String,
    val title: String,
    val artist: String = "",
    val album: String = "",
    val durationSec: Int = 0,
    val thumb: String = "",
    val year: String = "",
    val trackNo: Int = 0,
    val localPath: String? = null,
    /** Name of the import it came from (a playlist title), or empty. */
    val group: String = "",
    /** When it was saved, in epoch milliseconds (0 for songs saved before this was recorded). */
    val addedAt: Long = 0L,
) {
    val watchUrl: String get() = Stream.urlOf(id)

    /** Uses the downloaded file when it still exists, otherwise streams. */
    fun toMediaItem(): MediaItem {
        if (thumb.isNotBlank()) Stream.thumbs[id] = thumb
        val local = localPath?.takeIf { File(it).isFile }
        val extras = Bundle().apply {
            putString(EXTRA_STATS_KEY, statsKeyOf(title, artist))
            putLong(EXTRA_ALBUM_ID, -1L)
        }
        val uri = if (local != null) Uri.fromFile(File(local)) else Uri.parse("ytm:$id")
        return MediaItem.Builder()
            .setMediaId(local ?: "ytm:$id")
            .setUri(uri)
            .setMediaMetadata(
                MediaMetadata.Builder().setTitle(title).setArtist(artist).setAlbumTitle(album)
                    .also { if (durationSec > 0) it.setDurationMs(durationSec * 1000L) }
                    .setArtworkUri(Uri.parse(Stream.thumbFor(id))).setExtras(extras).build(),
            )
            .build()
    }

    /** This track as a library entry, so playlists and the Songs tab can list it. */
    fun toSong(): com.varispeed.player.data.Song = com.varispeed.player.data.Song(
        id = -(kotlin.math.abs(id.hashCode().toLong()) + 1), path = "ytm:$id", title = title, artist = artist, album = album,
        albumId = -(kotlin.math.abs("${album.lowercase()}|${artist.lowercase()}".hashCode().toLong()) + 2),
        durationMs = durationSec * 1000L, folder = "", trackNo = trackNo, dateAdded = addedAt / 1000, year = year.take(4).toIntOrNull() ?: 0,
    )

    /** For the download pipeline: a track whose YouTube address is already known. */
    fun toSp(separator: Char): SpTrack {
        val cover = thumb.takeIf { it.isNotBlank() && !it.contains("ytimg.com") }.orEmpty() // real album art only; video thumbnails are not square
        val artists = artist.split(separator).map { it.trim() }.filter { it.isNotEmpty() }
        return SpTrack(id, title, artists, album, "", trackNo, 0, year, durationSec, cover)
    }

    fun toJson(): JSONObject = JSONObject().put("id", id).put("title", title).put("artist", artist).put("album", album)
        .put("dur", durationSec).put("thumb", thumb).put("year", year).put("no", trackNo).put("local", localPath ?: JSONObject.NULL).put("group", group).put("at", addedAt)

    companion object {
        fun fromJson(o: JSONObject) = OnlineTrack(
            o.optString("id"), o.optString("title"), o.optString("artist"), o.optString("album"), o.optInt("dur"),
            o.optString("thumb"), o.optString("year"), o.optInt("no"), if (o.isNull("local")) null else o.optString("local"), o.optString("group"), o.optLong("at"),
        )
    }
}

/** Songs added from the Search tab, kept on this device. */
class OnlineLibrary(ctx: Context) {
    val tracks = mutableStateListOf<OnlineTrack>()

    /** Bumped on every change, for code that watches the library as a flow. */
    val changes = kotlinx.coroutines.flow.MutableStateFlow(0)
    private val file = File(ctx.filesDir, "online_library.json")
    private val io = java.util.concurrent.Executors.newSingleThreadExecutor()

    init {
        current = this
        runCatching {
            val arr = JSONArray(file.readText())
            for (i in 0 until arr.length()) tracks.add(OnlineTrack.fromJson(arr.getJSONObject(i)))
        }
        tracks.forEach { if (it.thumb.isNotBlank()) Stream.thumbs[it.id] = it.thumb }
    }

    private fun save() {
        changes.value++
        val arr = JSONArray()
        tracks.forEach { arr.put(it.toJson()) }
        val text = arr.toString()
        io.execute { runCatching { file.writeText(text) } }
    }

    fun find(id: String): OnlineTrack? = tracks.firstOrNull { it.id == id }
    fun contains(id: String) = tracks.any { it.id == id }

    fun add(list: List<OnlineTrack>): Int {
        var n = 0
        val now = System.currentTimeMillis()
        for (t in list) if (!contains(t.id)) { tracks.add(0, if (t.addedAt > 0) t else t.copy(addedAt = now)); n++ }
        if (n > 0) save()
        return n
    }

    fun remove(id: String) {
        tracks.removeAll { it.id == id }
        save()
    }

    /** Fills in details learned later (after a play) without losing what is already known. */
    fun update(t: OnlineTrack) {
        val i = tracks.indexOfFirst { it.id == t.id }
        if (i < 0) return
        val o = tracks[i]
        tracks[i] = o.copy(
            title = t.title.ifBlank { o.title }, artist = t.artist.ifBlank { o.artist }, album = o.album.ifBlank { t.album },
            durationSec = if (t.durationSec > 0) t.durationSec else o.durationSec, thumb = t.thumb.ifBlank { o.thumb },
            year = t.year.ifBlank { o.year }, trackNo = if (o.trackNo > 0) o.trackNo else t.trackNo,
        )
        save()
    }

    fun markDownloaded(id: String?, path: String) {
        if (id == null) return
        val i = tracks.indexOfFirst { it.id == id }
        if (i < 0) return
        tracks[i] = tracks[i].copy(localPath = path)
        save()
    }

    companion object {
        @Volatile var current: OnlineLibrary? = null
    }
}
