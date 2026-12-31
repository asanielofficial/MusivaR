package com.varispeed.player.playback

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import com.varispeed.player.data.Song
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class QueueInfo(val id: Long, val name: String, val count: Int, val active: Boolean)

/**
 * Any number of named queues. The active queue lives in the player (and is saved by [QueueStore]); the others are kept
 * here as lists of file paths, with the song and position they were left at. Switching swaps them.
 */
class QueueManager(context: Context, private val player: Player) : Player.Listener {

    /** [auto] queues were made by starting something new while a queue was active; the oldest are tidied away. */
    private class Q(val id: Long, var name: String, var paths: List<String>, var index: Int, var pos: Long, var auto: Boolean = false)

    private val file = File(context.filesDir, "queues.json")
    private val queues = ArrayList<Q>()
    private var activeId = 0L
    private var songs: Map<String, Song> = emptyMap()

    /** Snapshot for the UI; rebuilt whenever a queue changes. */
    var infos by mutableStateOf(listOf<QueueInfo>())
        private set

    val activeName: String get() = infos.firstOrNull { it.active }?.name ?: "Queue"

    init {
        load()
        player.addListener(this)
        publish()
    }

    /** The queue in use now. */
    val currentId: Long get() = activeId

    /** Every song in the library, by path. */
    val library: Map<String, Song> get() = songs

    fun setSongs(list: List<Song>) {
        songs = list.associateBy { it.path }
    }

    override fun onTimelineChanged(timeline: Timeline, reason: Int) = publish()

    private fun active(): Q = queues.first { it.id == activeId }

    private fun snapshotActive() {
        val q = active()
        q.paths = List(player.mediaItemCount) { player.getMediaItemAt(it).mediaId }
        q.index = player.currentMediaItemIndex
        q.pos = player.currentPosition.coerceAtLeast(0L)
    }

    private fun publish() {
        infos = queues.map { q ->
            QueueInfo(q.id, q.name, if (q.id == activeId) player.mediaItemCount else q.paths.size, q.id == activeId)
        }
    }

    private fun nextName(): String {
        var n = queues.size + 1
        while (queues.any { it.name.equals("Queue $n", ignoreCase = true) }) n++
        return "Queue $n"
    }

    private fun load() {
        runCatching {
            if (file.exists()) {
                val root = JSONObject(file.readText())
                activeId = root.getLong("active")
                val arr = root.getJSONArray("queues")
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val p = o.getJSONArray("paths")
                    queues.add(Q(o.getLong("id"), o.getString("name"), List(p.length()) { p.getString(it) }, o.optInt("index"), o.optLong("pos"), o.optBoolean("auto")))
                }
            }
        }
        if (queues.none { it.id == activeId }) {
            queues.clear()
            queues.add(Q(1L, "Queue 1", emptyList(), 0, 0L))
            activeId = 1L
        }
    }

    fun save() {
        runCatching {
            if (player.mediaItemCount > 0 || queues.size == 1) snapshotActive()
            val arr = JSONArray()
            for (q in queues) {
                arr.put(
                    JSONObject().put("id", q.id).put("name", q.name).put("index", q.index).put("pos", q.pos).put("auto", q.auto)
                        .put("paths", JSONArray(q.paths))
                )
            }
            file.writeText(JSONObject().put("active", activeId).put("queues", arr).toString())
        }
    }

    /** Puts [q]'s songs into the player. Keeps playing if something was playing. */
    private fun loadIntoPlayer(q: Q): Boolean {
        val wasPlaying = player.playWhenReady
        val items = ArrayList<MediaItem>(q.paths.size)
        var start = 0
        q.paths.forEachIndexed { i, p ->
            val s = songs[p] ?: return@forEachIndexed
            if (i == q.index) start = items.size
            items.add(s.toMediaItem())
        }
        if (items.isEmpty()) {
            player.clearMediaItems()
            return q.paths.isEmpty()
        }
        player.setMediaItems(items, start.coerceIn(0, items.size - 1), q.pos)
        player.prepare()
        player.playWhenReady = wasPlaying
        return true
    }

    /** Returns false when the queue's songs can't be found yet (library still loading). */
    fun switchTo(id: Long): Boolean {
        if (id == activeId) return true
        val target = queues.firstOrNull { it.id == id } ?: return false
        if (songs.isEmpty() && target.paths.isNotEmpty()) return false
        snapshotActive()
        activeId = id
        loadIntoPlayer(target)
        save()
        publish()
        return true
    }

    /** A new empty queue becomes the active one; the old queue keeps its songs. */
    fun create(name: String, auto: Boolean = false) {
        snapshotActive()
        val q = Q((queues.maxOfOrNull { it.id } ?: 0L) + 1L, name.trim().ifEmpty { nextName() }, emptyList(), 0, 0L, auto)
        queues.add(q)
        // Keep the list from filling up: only the newest few automatic queues stay.
        val old = queues.filter { it.auto && it.id != q.id }.sortedBy { it.id }
        if (old.size >= MAX_AUTO) old.take(old.size - MAX_AUTO + 1).forEach { queues.remove(it) }
        activeId = q.id
        player.clearMediaItems()
        save()
        publish()
    }

    fun rename(id: Long, name: String) {
        val q = queues.firstOrNull { it.id == id } ?: return
        if (name.isNotBlank()) { q.name = name.trim(); q.auto = false }
        save()
        publish()
    }

    /** The last remaining queue can't be deleted. Deleting the active queue switches to another one. */
    fun delete(id: Long): Boolean {
        if (queues.size <= 1) return false
        val q = queues.firstOrNull { it.id == id } ?: return false
        if (id == activeId) {
            val other = queues.first { it.id != id }
            if (songs.isEmpty() && other.paths.isNotEmpty()) return false
            queues.remove(q)
            activeId = other.id
            loadIntoPlayer(other)
        } else {
            queues.remove(q)
        }
        save()
        publish()
        return true
    }

    /** Deletes several queues at once. If that would leave none, a fresh empty queue takes their place. */
    fun deleteMany(ids: Set<Long>): Boolean {
        val gone = queues.filter { it.id in ids }
        if (gone.isEmpty()) return false
        if (activeId in ids) {
            val other = queues.firstOrNull { it.id !in ids }
            if (other == null) {
                queues.removeAll(gone.toSet())
                val q = Q((gone.maxOf { it.id }) + 1L, "Queue 1", emptyList(), 0, 0L)
                queues.add(q)
                activeId = q.id
                player.clearMediaItems()
            } else {
                if (songs.isEmpty() && other.paths.isNotEmpty()) return false
                queues.removeAll(gone.toSet())
                activeId = other.id
                loadIntoPlayer(other)
            }
        } else {
            queues.removeAll(gone.toSet())
        }
        save()
        publish()
        return true
    }

    /** Joins several queues (in list order, each song once) into a new queue and switches to it. The originals stay. */
    fun merge(ids: Set<Long>): Boolean {
        if (songs.isEmpty()) return false
        snapshotActive()
        val paths = queues.filter { it.id in ids }.flatMap { it.paths }.distinct()
        if (paths.isEmpty()) return false
        val q = Q((queues.maxOfOrNull { it.id } ?: 0L) + 1L, nextName(), paths, 0, 0L)
        queues.add(q)
        activeId = q.id
        loadIntoPlayer(q)
        save()
        publish()
        return true
    }

    private companion object {
        const val MAX_AUTO = 8
    }
}
