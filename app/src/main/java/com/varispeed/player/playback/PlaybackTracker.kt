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
    private val skipLog: PlayLog? = null,
) : Player.Listener {

    /** When true the rate stays where you set it across songs, and nothing is saved per song. */
    val keepRate: Boolean get() = !settings.perSongRate

    private var listenedMs = 0L
    private var counted = false
    private var curKey: String? = null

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
        settings.perSongRate = !value
    }

    private var lastRequestedRate: Double? = null

    /** Set while listening together as a listener: the host's speed rules, so saved speeds are left alone. */
    var onUserRate: ((Double) -> Unit)? = null

    /** Live-applies a rate (slider drag). Call [persistRate] when the gesture ends. */
    fun applyRate(rate: Double) {
        val r = rate.coerceIn(VarispeedAudioProcessor.MIN_RATE, VarispeedAudioProcessor.MAX_RATE)
        lastRequestedRate = r
        player.setPlaybackSpeed(r.toFloat())
        onUserRate?.invoke(r)
    }

    fun persistRate() {
        if (keepRate || onUserRate != null) return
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
        val prev = curKey
        if (prev != null && !counted && reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK && skipLog != null) {
            val now = System.currentTimeMillis()
            scope.launch(Dispatchers.IO) { runCatching { skipLog.append(prev, now) } }
        }
        curKey = keyOf(mediaItem)
        listenedMs = 0
        counted = false
        if (mediaItem == null || keepRate || onUserRate != null) return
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
