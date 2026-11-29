package com.varispeed.player.playback

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import com.varispeed.player.audio.VarispeedAudioProcessor
import com.varispeed.player.data.AppSettings
import com.varispeed.player.data.EXTRA_STATS_KEY
import com.varispeed.player.data.PlayLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.varispeed.player.data.StatsDao
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.min

/**
 * Counts plays, and loads/saves the per-song varispeed rate.
 *
 * A play counts once the song has actually been playing for min(30 s, half its length),
 * measured in wall-clock time so it doesn't depend on the current rate.
 */
class PlaybackTracker(
    private val player: Player,
    private val dao: StatsDao,
    private val prefs: SharedPreferences,
    private val scope: CoroutineScope,
    private val settings: AppSettings,
    private val log: PlayLog,
) : Player.Listener {

    /** When true the rate stays where you set it across songs, and nothing is saved per song. */
    var keepRate by mutableStateOf(prefs.getBoolean(KEY_KEEP_RATE, false))
        private set

    private var listenedMs = 0L
    private var counted = false

    init {
        player.addListener(this)
        scope.launch {
            while (true) {
                delay(1000)
                tick()
            }
        }
    }

    fun updateKeepRate(value: Boolean) {
        keepRate = value
        prefs.edit().putBoolean(KEY_KEEP_RATE, value).apply()
    }

    private var lastRequestedRate: Double? = null

    /** Live-applies a rate (slider drag). Call [persistRate] when the gesture ends. */
    fun applyRate(rate: Double) {
        val r = rate.coerceIn(VarispeedAudioProcessor.MIN_RATE, VarispeedAudioProcessor.MAX_RATE)
        lastRequestedRate = r
        player.setPlaybackSpeed(r.toFloat())
    }

    fun persistRate() {
        if (keepRate) return
        val path = keyOf(player.currentMediaItem) ?: return
        val r = lastRequestedRate ?: player.playbackParameters.speed.toDouble()
        scope.launch { dao.saveRate(path, if (abs(r - 1.0) < 1e-4) null else r) }
    }

    /** History key of a queue item (title+artist); falls back to the file path for items built without one. */
    private fun keyOf(item: MediaItem?): String? =
        item?.mediaMetadata?.extras?.getString(EXTRA_STATS_KEY) ?: item?.mediaId

    private fun tick() {
        if (!player.isPlaying || counted) return
        listenedMs += 1000
        val dur = player.duration
        val limit = settings.countAfterSeconds * 1000L
        val needed = if (dur > 0) min(limit, dur / 2) else limit
        if (listenedMs >= needed) {
            counted = true
            val path = keyOf(player.currentMediaItem) ?: return
            val now = System.currentTimeMillis()
            scope.launch {
                dao.recordPlay(path, now)
                withContext(Dispatchers.IO) { runCatching { log.append(path, now) } }
            }
        }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        listenedMs = 0
        counted = false
        if (mediaItem == null || keepRate) return
        scope.launch {
            val saved = keyOf(mediaItem)?.let { dao.get(it) }?.rate ?: 1.0
            if (player.currentMediaItem?.mediaId == mediaItem.mediaId) {
                player.setPlaybackSpeed(saved.toFloat())
            }
        }
    }

    override fun onPlayerError(error: PlaybackException) {
        // Skip unreadable/corrupt files instead of stopping the whole queue.
        if (player.hasNextMediaItem()) {
            player.seekToNextMediaItem()
            player.prepare()
        }
    }

    private companion object {
        const val KEY_KEEP_RATE = "keep_rate"
    }
}
