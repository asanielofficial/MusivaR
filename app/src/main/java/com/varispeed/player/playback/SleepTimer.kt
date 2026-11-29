package com.varispeed.player.playback

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.Player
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
    private var endListener: Player.Listener? = null

    fun startMinutes(minutes: Int) {
        cancel()
        val end = SystemClock.elapsedRealtime() + minutes * 60_000L
        remainingMs = minutes * 60_000L
        active = true
        job = scope.launch {
            while (true) {
                val rem = end - SystemClock.elapsedRealtime()
                remainingMs = rem.coerceAtLeast(0L)
                applyFade(rem)
                if (rem <= 0L) {
                    player.pause()
                    finish()
                    return@launch
                }
                delay(200)
            }
        }
    }

    fun startEndOfSong() {
        cancel()
        endOfSong = true
        active = true
        player.pauseAtEndOfMediaItems = true
        val l = object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) finish()
            }
        }
        endListener = l
        player.addListener(l)
        job = scope.launch {
            while (true) {
                val dur = player.duration
                if (dur > 0) {
                    val speed = player.playbackParameters.speed.coerceAtLeast(0.1f)
                    applyFade(((dur - player.currentPosition) / speed).toLong())
                }
                delay(200)
            }
        }
    }

    fun cancel() = finish()

    /** [remainingWallMs] is real time left, so a faster varispeed rate doesn't shorten the fade. */
    private fun applyFade(remainingWallMs: Long) {
        if (!settings.sleepFade) return
        val fade = settings.sleepFadeSeconds * 1000L
        if (remainingWallMs < fade) {
            val x = (remainingWallMs.toFloat() / fade).coerceIn(0f, 1f)
            mixer.setSleep(x * x) // squared: sounds more even than a straight line
        }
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
