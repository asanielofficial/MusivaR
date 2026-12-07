package com.varispeed.player.data

import android.content.Context
import androidx.compose.runtime.mutableStateMapOf
import androidx.media3.common.MediaItem
import java.io.File

/** Songs the player never plays: skipped automatically, and taken out of the queue when blocked. Keyed like play counts (title + artist). */
class BlockList(ctx: Context) {
    private val file = File(ctx.filesDir, "blocked.txt")
    /** statsKey -> "Title - Artist" for display. */
    val entries = mutableStateMapOf<String, String>()

    init {
        runCatching {
            file.readLines().forEach { l ->
                val p = l.split('\t', limit = 2)
                if (p.size == 2 && p[0].isNotBlank()) entries[p[0]] = p[1]
            }
        }
    }

    fun keyOf(item: MediaItem?): String? =
        item?.mediaMetadata?.extras?.getString(EXTRA_STATS_KEY) ?: item?.mediaId

    fun isBlocked(item: MediaItem?): Boolean = entries.isNotEmpty() && keyOf(item)?.let { it in entries } == true

    fun block(item: MediaItem) {
        val k = keyOf(item) ?: return
        val md = item.mediaMetadata
        entries[k] = listOf(md.title, md.artist).filter { !it.isNullOrBlank() }.joinToString(" - ").ifBlank { k }
        save()
    }

    fun unblock(key: String) { entries.remove(key); save() }

    private fun save() {
        val text = entries.entries.joinToString("\n") { "${it.key}\t${it.value.replace('\n', ' ')}" }
        runCatching { file.writeText(text) }
    }
}
