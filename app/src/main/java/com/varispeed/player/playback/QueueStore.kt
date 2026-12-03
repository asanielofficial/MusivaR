package com.varispeed.player.playback

import android.content.Context
import android.content.SharedPreferences
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import com.varispeed.player.app
import com.varispeed.player.data.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Saves the queue (as file paths), current song, position, shuffle/repeat so the app can pick up
 * where it left off. Restoring loads the queue paused.
 */
class QueueStore(
    context: Context,
    private val player: Player,
    private val prefs: SharedPreferences,
    private val scope: CoroutineScope,
) : Player.Listener {

    private val app = context.app
    private val file = File(context.filesDir, "queue.txt")
    private var saveJob: Job? = null

    init {
        player.addListener(this)
        scope.launch {
            while (true) {
                delay(10_000)
                if (player.isPlaying) savePosition()
            }
        }
    }

    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
        scheduleQueueSave()
        savePosition()
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = savePosition()

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (!isPlaying) savePosition()
    }

    override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = savePosition()

    override fun onRepeatModeChanged(repeatMode: Int) = savePosition()

    fun savePosition() {
        if (player.mediaItemCount == 0) return
        prefs.edit()
            .putInt(K_INDEX, player.currentMediaItemIndex)
            .putLong(K_POS, player.currentPosition.coerceAtLeast(0L))
            .putBoolean(K_SHUFFLE, player.shuffleModeEnabled)
            .putInt(K_REPEAT, player.repeatMode)
            .putFloat(K_SPEED, player.playbackParameters.speed)
            .apply()
    }

    private fun scheduleQueueSave() {
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(1500)
            val paths = List(player.mediaItemCount) {
                val mi = player.getMediaItemAt(it)
                val md = mi.mediaMetadata
                fun f(s: CharSequence?) = (s?.toString() ?: "").replace('\t', ' ').replace('\n', ' ')
                // Streamed songs aren't in the library, so their details are saved with them.
                if (mi.mediaId.startsWith("ytm:")) "${mi.mediaId}\t${f(md.title)}\t${f(md.artist)}\t${f(md.albumTitle)}"
                else mi.mediaId
            }
            withContext(Dispatchers.IO) { file.writeText(paths.joinToString("\n")) }
        }
    }

    /** Loads the saved queue, paused. Does nothing if something is already queued. Songs no longer on the device are skipped. */
    fun restore(songs: List<Song>) {
        if (player.mediaItemCount > 0 || !file.exists()) return
        scope.launch {
            val paths = withContext(Dispatchers.IO) { file.readLines().filter { it.isNotBlank() } }
            if (player.mediaItemCount > 0) return@launch
            val byPath = songs.associateBy { it.path }
            val savedIndex = prefs.getInt(K_INDEX, 0)
            val items = ArrayList<MediaItem>(paths.size)
            var startIndex = 0
            var currentFound = false
            paths.forEachIndexed { i, p ->
                val item: MediaItem = if (p.startsWith("ytm:")) {
                    val f = p.split('\t')
                    val id = f[0].removePrefix("ytm:")
                    (app.onlineLibrary.find(id)?.takeIf { it.localPath == null } ?: com.varispeed.player.ytdl.OnlineTrack(
                        id, f.getOrElse(1) { "" }, f.getOrElse(2) { "" }, f.getOrElse(3) { "" },
                    )).toMediaItem()
                } else (byPath[p] ?: return@forEachIndexed).toMediaItem()
                if (i == savedIndex) {
                    startIndex = items.size
                    currentFound = true
                }
                items.add(item)
            }
            if (items.isEmpty()) return@launch

            player.shuffleModeEnabled = prefs.getBoolean(K_SHUFFLE, false)
            player.repeatMode = prefs.getInt(K_REPEAT, Player.REPEAT_MODE_OFF)
            if (!prefs.getBoolean("per_song_rate", false)) {
                player.setPlaybackSpeed(prefs.getFloat(K_SPEED, 1f))
            }
            player.setMediaItems(items, startIndex, if (currentFound) prefs.getLong(K_POS, 0L) else 0L)
            player.prepare() // stays paused
        }
    }

    private companion object {
        const val K_INDEX = "q_index"
        const val K_POS = "q_pos"
        const val K_SHUFFLE = "q_shuffle"
        const val K_REPEAT = "q_repeat"
        const val K_SPEED = "q_speed"
    }
}
