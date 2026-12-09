package com.varispeed.player.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.varispeed.player.audio.EffectsParams
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Safety net for "the next song plays but makes no sound until I pause / seek". If the player reports that it is playing,
 * nothing is holding the volume down, yet no sound has come out of the audio chain for several seconds, it does what
 * you would do by hand: restarts the audio output at the same position (once per song). Every step is logged.
 */
@UnstableApi
class SilenceWatchdog(
    private val player: Player,
    private val params: EffectsParams,
    private val mixer: VolumeMixer,
    private val scope: CoroutineScope,
) {
    private var playingSince = 0L
    private var songSince = 0L
    private var nudgedFor: String? = null

    fun start() {
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playingSince = if (isPlaying) android.os.SystemClock.uptimeMillis() else 0L
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                songSince = android.os.SystemClock.uptimeMillis()
                Diag.log("song start: sound=${if (params.lastSoundAt > 0) "ok" else "none yet"}, volume=${player.volume}, fx rg=${params.fx.rgDb}")
            }
        })
        scope.launch {
            while (true) {
                delay(1000)
                try { check() } catch (_: Exception) {}
            }
        }
    }

    private fun check() {
        val now = android.os.SystemClock.uptimeMillis()
        val id = player.currentMediaItem?.mediaId ?: return
        if (!player.isPlaying || playingSince == 0L || nudgedFor == id) return
        if (mixer.fading || player.volume < 0.99f) {
            if (!mixer.fading && player.volume < 0.99f) { Diag.log("watchdog: volume stuck at ${player.volume}, restoring"); mixer.reset() }
            return
        }
        val since = maxOf(playingSince, songSince)
        if (now - since < 5000L) return
        if (now - params.lastSoundAt < 5000L) return
        nudgedFor = id
        Diag.log("watchdog: playing for ${now - since} ms with no sound (fed ${now - params.lastFedAt} ms ago); restarting audio output")
        player.seekTo(player.currentPosition)
    }
}
