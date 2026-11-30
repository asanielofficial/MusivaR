package com.varispeed.player.data

import android.content.Context
import android.provider.MediaStore
import java.io.File

object MediaStoreLoader {

    @Suppress("DEPRECATION")
    fun load(context: Context): List<Song> {
        val out = ArrayList<Song>(12_000)
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.YEAR,
        ) + (if (android.os.Build.VERSION.SDK_INT >= 30) arrayOf("album_artist", "genre") else emptyArray())
        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            projection,
            "${MediaStore.Audio.Media.IS_MUSIC} != 0",
            null,
            null,
        )?.use { c ->
            val iId = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val iTitle = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val iArtist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val iAlbum = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val iAlbumId = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val iDur = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val iData = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
            val iTrack = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
            val iYear = c.getColumnIndex(MediaStore.Audio.Media.YEAR)
            val iAdded = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
            val iAlbumArtist = c.getColumnIndex("album_artist")
            val iGenre = c.getColumnIndex("genre")
            while (c.moveToNext()) {
                val path = c.getString(iData) ?: continue
                val artist = c.getString(iArtist)?.takeUnless { it == "<unknown>" } ?: "Unknown artist"
                val album = c.getString(iAlbum)?.takeUnless { it == "<unknown>" } ?: "Unknown album"
                out.add(
                    Song(
                        id = c.getLong(iId),
                        path = path,
                        title = c.getString(iTitle) ?: File(path).nameWithoutExtension,
                        artist = artist,
                        album = album,
                        albumId = c.getLong(iAlbumId),
                        durationMs = c.getLong(iDur),
                        folder = File(path).parent ?: "",
                        trackNo = c.getInt(iTrack) % 1000, // MediaStore packs disc number in thousands
                        disc = c.getInt(iTrack) / 1000,
                        year = if (iYear >= 0) c.getInt(iYear).takeIf { it in 1000..3000 } ?: 0 else 0,
                        dateAdded = c.getLong(iAdded),
                        albumArtist = (if (iAlbumArtist >= 0) c.getString(iAlbumArtist) else null)?.takeUnless { it == "<unknown>" }.orEmpty(),
                        genre = (if (iGenre >= 0) c.getString(iGenre) else null)?.takeUnless { it == "<unknown>" }.orEmpty(),
                    )
                )
            }
        }
        return out
    }
}
