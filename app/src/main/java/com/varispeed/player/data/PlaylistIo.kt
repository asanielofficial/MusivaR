package com.varispeed.player.data

import android.content.ContentResolver
import android.net.Uri
import com.varispeed.player.playlist.M3u

/** M3U / M3U8 import (matched against the library) and export. */
object PlaylistIo {

    class Matched(val songs: List<Song>, val missing: Int)

    /**
     * Finds each entry in the library: exact path first, then file name (the closest folder match if several),
     * then the "Artist - Title" comment. Entries that match nothing are counted as missing.
     */
    fun match(entries: List<M3u.Entry>, library: List<Song>): Matched {
        val byPath = library.associateBy { it.path }
        val byName = library.groupBy { it.path.substringAfterLast('/').lowercase() }
        val byKey = library.groupBy { it.statsKey }
        val found = ArrayList<Song>()
        var missing = 0
        for (e in entries) {
            val p = clean(e.path)
            val song = byPath[p]
                ?: byName[p.substringAfterLast('/').lowercase()]?.let { c -> if (c.size == 1) c[0] else c.maxBy { sharedTail(it.path, p) } }
                ?: labelKey(e.label)?.let { byKey[it]?.firstOrNull() }
            if (song != null) found.add(song) else missing++
        }
        return Matched(found, missing)
    }

    private fun clean(raw: String): String {
        var p = raw.trim().replace('\\', '/')
        if (p.startsWith("file://")) p = Uri.decode(p.removePrefix("file://"))
        return p
    }

    /** "Artist - Title" -> history key, if the label has that shape. */
    private fun labelKey(label: String): String? {
        val i = label.indexOf(" - ")
        if (i <= 0) return null
        return statsKeyOf(label.substring(i + 3), label.substring(0, i))
    }

    /** How many trailing path segments two paths share. */
    private fun sharedTail(a: String, b: String): Int {
        val x = a.lowercase().split('/').asReversed()
        val y = b.lowercase().split('/').asReversed()
        var n = 0
        while (n < x.size && n < y.size && x[n] == y[n]) n++
        return n
    }

    fun nameFromFile(displayName: String?): String =
        (displayName ?: "Imported playlist").substringBeforeLast('.').ifBlank { "Imported playlist" }

    fun read(resolver: ContentResolver, uri: Uri): List<M3u.Entry> {
        val text = resolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } ?: error("Could not open the file")
        return M3u.parse(text)
    }

    fun write(resolver: ContentResolver, uri: Uri, songs: List<Song>) {
        val text = M3u.write(songs.filter { !it.isOnline }.map { M3u.Entry(it.path, "${it.artist} - ${it.title}", (it.durationMs / 1000).toInt()) })
        resolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) } ?: error("Could not open the destination file")
    }
}
