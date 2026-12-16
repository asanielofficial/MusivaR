package com.varispeed.player.data

import android.content.Context
import java.io.File

data class PlayEntry(val at: Long, val key: String)

/**
 * Append-only list of every counted play ("epoch-ms TAB song-key" per line), used for the stats screen.
 * A plain file rather than a database table, so it can never get in the way of the stats database.
 * History from before this log existed is not in it; play counts themselves are unaffected.
 */
class PlayLog(context: Context, name: String = "plays.log") {
    private val file = File(context.filesDir, name)
    private val lock = Any()

    fun append(key: String, at: Long) {
        synchronized(lock) {
            file.appendText("$at\t${key.replace('\t', ' ').replace('\n', ' ')}\n")
        }
    }

    fun readAll(): List<PlayEntry> {
        synchronized(lock) {
            if (!file.exists()) return emptyList()
            return file.useLines { lines ->
                lines.mapNotNull { line ->
                    val tab = line.indexOf('\t')
                    if (tab <= 0) return@mapNotNull null
                    val at = line.substring(0, tab).toLongOrNull() ?: return@mapNotNull null
                    PlayEntry(at, line.substring(tab + 1))
                }.toList()
            }
        }
    }

    /** Adds entries that are not already present (used when importing a backup). Returns how many were new. */
    fun merge(entries: List<PlayEntry>): Int {
        synchronized(lock) {
            val have = readAll().toHashSet()
            val fresh = entries.filter { it !in have }
            if (fresh.isEmpty()) return 0
            val all = (have + fresh).sortedBy { it.at }
            file.writeText(all.joinToString("") { "${it.at}\t${it.key.replace('\t', ' ').replace('\n', ' ')}\n" })
            return fresh.size
        }
    }

    /** Gives plays logged under [from] to [to] as well. [move] = true takes them away from [from]. Returns how many entries were affected. */
    fun rekey(from: String, to: String, move: Boolean): Int {
        synchronized(lock) {
            val all = readAll()
            val mine = all.filter { it.key == from }
            if (mine.isEmpty()) return 0
            val out = ArrayList<PlayEntry>(all.size + mine.size)
            for (e in all) {
                if (e.key == from) { if (!move) out += e; out += PlayEntry(e.at, to) } else out += e
            }
            val unique = out.distinct().sortedBy { it.at }
            file.writeText(unique.joinToString("") { "${it.at}\t${it.key.replace('\t', ' ').replace('\n', ' ')}\n" })
            return mine.size
        }
    }
}
