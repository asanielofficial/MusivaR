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

    /** True when waiting for the song to end rather than counting down. */
    var endOfSong by mutableStateOf(false)
        private set

    /** Milliseconds left (countdown mode only). */
    var remainingMs by mutableLongStateOf(0L)
        private set

    private var job: Job? = null
    private var endAt = 0L
    private var endListener: Player.Listener? = null

    fun startMinutes(minutes: Int) {
        cancel()
        endAt = SystemClock.elapsedRealtime() + minutes * 60_000L
        remainingMs = minutes * 60_000L
        active = true
        Diag.log("sleep timer: $minutes min, fade=${settings.sleepFade}")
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

    fun startEndOfSong() {
        cancel()
        endOfSong = true
        active = true
        Diag.log("sleep timer: end of song, fade=${settings.sleepFade}")
        player.pauseAtEndOfMediaItems = true
        val l = object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                    Diag.log("sleep timer: song ended, paused")
                    finish()
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) {
                    // The song ended on its own without the pause above taking effect: stop here.
                    player.pause()
                    Diag.log("sleep timer: song ended (transition), paused")
                    finish()
                } else {
                    // Skipped or jumped: the timer now waits for the end of the new song, so undo any fade of the old one.
                    mixer.setSleep(1f)
                }
            }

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
                if (dur > 0 && player.isPlaying) {
                    val speed = player.playbackParameters.speed.coerceAtLeast(0.1f)
                    applyFade(((dur - player.currentPosition) / speed).toLong())
                }
                delay(200)
            }
        }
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
        endOfSong = false
        remainingMs = 0L
    }
}
