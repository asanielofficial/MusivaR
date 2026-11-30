package com.varispeed.player.data

import android.content.Context
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/** The song list saved to a private file, so the library shows instantly at launch while MediaStore is re-read. */
object LibraryCache {
    private const val VERSION = 4

    private fun file(ctx: Context) = File(ctx.filesDir, "library.cache")

    fun read(ctx: Context): List<Song>? = runCatching {
        val f = file(ctx)
        if (!f.exists()) return null
        DataInputStream(f.inputStream().buffered(1 shl 16)).use { d ->
            if (d.readInt() != VERSION) return null
            val n = d.readInt()
            if (n < 0 || n > 2_000_000) return null
            val out = ArrayList<Song>(n)
            repeat(n) {
                out.add(
                    Song(
                        id = d.readLong(), path = d.readUTF(), title = d.readUTF(), artist = d.readUTF(),
                        album = d.readUTF(), albumId = d.readLong(), durationMs = d.readLong(),
                        folder = d.readUTF(), trackNo = d.readInt(), dateAdded = d.readLong(), albumArtist = d.readUTF(), genre = d.readUTF(), year = d.readInt(), disc = d.readInt(),
                    )
                )
            }
            out
        }
    }.getOrNull()

    fun write(ctx: Context, songs: List<Song>) {
        runCatching {
            val tmp = File(ctx.filesDir, "library.cache.tmp")
            DataOutputStream(tmp.outputStream().buffered(1 shl 16)).use { d ->
                d.writeInt(VERSION)
                d.writeInt(songs.size)
                for (s in songs) {
                    d.writeLong(s.id); d.writeUTF(s.path); d.writeUTF(s.title); d.writeUTF(s.artist)
                    d.writeUTF(s.album); d.writeLong(s.albumId); d.writeLong(s.durationMs)
                    d.writeUTF(s.folder); d.writeInt(s.trackNo); d.writeLong(s.dateAdded); d.writeUTF(s.albumArtist); d.writeUTF(s.genre); d.writeInt(s.year); d.writeInt(s.disc)
                }
            }
            tmp.renameTo(file(ctx))
        }
    }
}
