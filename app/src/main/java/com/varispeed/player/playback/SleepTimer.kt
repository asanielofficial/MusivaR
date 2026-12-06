package com.varispeed.player.playback

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.varispeed.player.data.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Stops playback after a set time or at the end of the current song, either abruptly or with a volume fade
 * (see [AppSettings.sleepFade]). Lives in the app, so it keeps running with the screen off.
 */
@UnstableApi
class SleepTimer(
    private val player: ExoPlayer,
    private val mixer: VolumeMixer,
    private val settings: AppSettings,
    private val scope: CoroutineScope,
) {
    /** True while a timer is running. */
    var active by mutableStateOf(false)
        private set

    /** Set while waiting for the end of the song, album or queue rather than counting down. */
    var endMode by mutableStateOf<SleepEnd?>(null)
        private set

    /** True when waiting for a song to end rather than counting down. */
    val endOfSong: Boolean get() = endMode != null

    /** Whether the song playing now is the one the timer will stop after. */
    private var stopHere = false

    /** Milliseconds left (countdown mode only). */
    var remainingMs by mutableLongStateOf(0L)
        private set

    private var job: Job? = null
    private var endAt = 0L
    private var endListener: Player.Listener? = null

    fun startMinutes(minutes: Int) = startMs(minutes * 60_000L)

    /** Counts down to a time of day (today, or tomorrow if it has passed). */
    fun startAtClock(hour: Int, minute: Int) {
        val now = java.util.Calendar.getInstance()
        val t = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, hour); set(java.util.Calendar.MINUTE, minute); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
            if (timeInMillis <= now.timeInMillis) add(java.util.Calendar.DAY_OF_YEAR, 1)
        }
        startMs(t.timeInMillis - now.timeInMillis)
    }

    private fun startMs(ms: Long) {
        cancel()
        endAt = SystemClock.elapsedRealtime() + ms
        remainingMs = ms
        active = true
        Diag.log("sleep timer: ${ms / 60_000} min, fade=${settings.sleepFade}")
        job = scope.launch {
            while (true) {
                val rem = endAt - SystemClock.elapsedRealtime()
                remainingMs = rem.coerceAtLeast(0L)
                applyFade(rem)
                if (rem <= 0L) {
                    player.pause()
                    Diag.log("sleep timer: time is up, paused")
                    finish()
                    return@launch
                }
                delay(200)
            }
        }
    }

    /** Adds time to a running countdown (does nothing for the end-of-song mode). */
    fun extend(minutes: Int) {
        if (!active || endOfSong) return
        endAt += minutes * 60_000L
        remainingMs = (endAt - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        Diag.log("sleep timer: +$minutes min")
    }

    fun startEndOfSong() = startEnd(SleepEnd.Song)

    /** Stops at the end of the current song, the last song of the current album, or the last song of the queue. */
    fun startEnd(mode: SleepEnd) {
        cancel()
        endMode = mode
        active = true
        Diag.log("sleep timer: end of ${mode.label}, fade=${settings.sleepFade}")
        refresh()
        val l = object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                    Diag.log("sleep timer: ${mode.label} ended, paused")
                    finish()
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (stopHere && (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)) {
                    // The song ended on its own without the pause taking effect: stop here.
                    player.pause()
                    Diag.log("sleep timer: ended (transition), paused")
                    finish()
                } else {
                    refresh() // moved to another song: wait for the end of that one (or the album / queue)
                }
            }

            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) { refresh() }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) { refresh() }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) finish()
            }
        }
        endListener = l
        player.addListener(l)
        job = scope.launch {
            while (true) {
                if (player.mediaItemCount == 0 || player.playbackState == Player.STATE_IDLE) { finish(); return@launch }
                val dur = player.duration
                if (stopHere && dur > 0 && player.isPlaying) {
                    val speed = player.playbackParameters.speed.coerceAtLeast(0.1f)
                    applyFade(((dur - player.currentPosition) / speed).toLong())
                }
                delay(200)
            }
        }
    }

    /** Works out whether the song playing now is the last one to play, and tells the player to pause after it if so. */
    private fun refresh() {
        val mode = endMode ?: return
        stopHere = stopsAfterCurrent(mode)
        player.pauseAtEndOfMediaItems = stopHere
        if (!stopHere) mixer.setSleep(1f)
    }

    private fun stopsAfterCurrent(mode: SleepEnd): Boolean {
        if (mode == SleepEnd.Song) return true
        val tl = player.currentTimeline
        if (tl.isEmpty || player.mediaItemCount == 0) return true
        val cur = player.currentMediaItemIndex
        if (mode == SleepEnd.Queue) return cur == tl.getLastWindowIndex(player.shuffleModeEnabled)
        val next = player.nextMediaItemIndex
        if (next == androidx.media3.common.C.INDEX_UNSET || next == cur) return true
        val a = player.getMediaItemAt(cur).mediaMetadata.albumTitle?.toString().orEmpty()
        val b = player.getMediaItemAt(next).mediaMetadata.albumTitle?.toString().orEmpty()
        return a.isBlank() || !a.equals(b, ignoreCase = true)
    }

    fun cancel() = finish()

    /** [remainingWallMs] is real time left, so a faster varispeed rate doesn't shorten the fade. Outside the fade the volume is full. */
    private fun applyFade(remainingWallMs: Long) {
        val fade = settings.sleepFadeSeconds * 1000L
        if (!settings.sleepFade || fade <= 0L || remainingWallMs >= fade) {
            mixer.setSleep(1f)
            return
        }
        val x = (remainingWallMs.toFloat() / fade).coerceIn(0f, 1f)
        mixer.setSleep(x * x) // squared: sounds more even than a straight line
    }

    private fun finish() {
        job?.cancel()
        job = null
        endListener?.let { player.removeListener(it) }
        endListener = null
        player.pauseAtEndOfMediaItems = false
        mixer.setSleep(1f)
        active = false
        endMode = null
        stopHere = false
        remainingMs = 0L
    }
}

enum class SleepEnd(val label: String) { Song("this song"), Album("this album"), Queue("the queue") }
