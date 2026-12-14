package com.varispeed.player.data

import android.content.ContentUris
import android.net.Uri
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata

private val ACCENTS = Regex("\\p{M}+")

/** Lowercase and strip accents so "Beyoncé" matches "beyonce". */
fun normalizeForSearch(s: String): String =
    ACCENTS.replace(java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD), "").lowercase()

/** Splits a query into normalized words; an item matches when it contains every word. */
fun queryTokens(q: String): List<String> =
    normalizeForSearch(q).split(' ', '\t').filter { it.isNotEmpty() }

private val SPACES = Regex("\\s+")

/**
 * Identity of a song for listening history: title + artist, ignoring case, accents and extra spaces.
 * Two files with the same title and artist share one history; renaming or moving the file doesn't matter.
 */
fun statsKeyOf(title: String, artist: String): String =
    normalizeForSearch(title).trim().replace(SPACES, " ") + "\u0001" + normalizeForSearch(artist).trim().replace(SPACES, " ")

fun isStatsKey(k: String): Boolean = k.contains('\u0001')

fun matchesAll(key: String, tokens: List<String>): Boolean = tokens.all { key.contains(it) }

data class Song(
    val id: Long,
    /** Absolute file path. Used as the stable key for stats and playlists (MediaStore ids can change on rescans). */
    val path: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val durationMs: Long,
    val folder: String,
    val trackNo: Int,
    val dateAdded: Long,
    /** Album artist tag, empty when the file has none. */
    val albumArtist: String = "",
    /** Genre tag, empty when the file has none. */
    val genre: String = "",
    /** Release year, 0 when unknown. */
    val year: Int = 0,
    /** Disc number, 0 when the file has none. */
    val disc: Int = 0,
) {
    /** Lowercased, accent-free "title artist album" used by search. */
    val searchKey: String = normalizeForSearch("$title $artist $album $genre")

    /** Key for play counts / saved speed. See [statsKeyOf]. */
    val statsKey: String = statsKeyOf(title, artist)

    /** True for a saved YouTube Music song that is not a file on this device (its path is "ytm:VIDEOID"). */
    val isOnline: Boolean get() = path.startsWith("ytm:")

    val uri: Uri
        get() = if (isOnline) Uri.parse(path) else ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)

    fun toMediaItem(): MediaItem {
        if (isOnline) {
            val vid = path.removePrefix("ytm:")
            com.varispeed.player.ytdl.OnlineLibrary.current?.find(vid)?.let { return it.toMediaItem() }
        }
        return buildItem()
    }

    private fun buildItem(): MediaItem =
        MediaItem.Builder()
            .setMediaId(path)
            .setUri(uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(artist)
                    .setAlbumTitle(album)
                    .setDurationMs(durationMs)
                    .setArtworkUri(Uri.parse("content://media/external/audio/albumart/$albumId")) // notification / lock screen cover
                    .setExtras(android.os.Bundle().apply { putString(EXTRA_STATS_KEY, statsKey); putLong(EXTRA_ALBUM_ID, albumId) })
                    .build()
            )
            .build()
}

const val EXTRA_STATS_KEY = "statsKey"
const val EXTRA_ALBUM_ID = "albumId"

/** Splits "A; B" into its artists using any of the [separators] characters. With no separators the tag is one artist. */
fun splitArtists(artist: String, separators: String): List<String> {
    if (separators.isEmpty()) return listOf(artist)
    val parts = artist.split(*separators.toCharArray()).map { it.trim() }.filter { it.isNotEmpty() }
    return if (parts.isEmpty()) listOf(artist) else parts.distinct()
}
