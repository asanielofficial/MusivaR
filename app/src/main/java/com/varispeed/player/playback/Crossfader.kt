package com.varispeed.player.playback

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.varispeed.player.data.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Crossfade between songs.
 *
 * The main player stays the single source of truth (queue, notification, play counts). Shortly before a song ends a
 * second, short-lived player starts the same song silently in step with it. At the fade point the main player jumps
 * to the next song, which fades in, while the second player fades out the tail of the old song.
 *
 * Only automatic transitions are crossfaded. Anything unexpected (a seek, a skip, an error) cancels the fade and
 * normal playback carries on, so the worst case is an ordinary song change.
 */
@UnstableApi
class Crossfader(
    private val main: ExoPlayer,
    private val mixer: VolumeMixer,
    private val settings: AppSettings,
    private val scope: CoroutineScope,
    private val sleepWaitsForSongEnd: () -> Boolean,
    private val newPlayer: () -> ExoPlayer,
) : Player.Listener {

    private enum class Phase { Idle, Armed, Blend, Fading }

    private var phase = Phase.Idle
    private var second: ExoPlayer? = null
    private var armedId: String? = null
    private var blockedId: String? = null
    private var startAt = 0L // media position (ms) the second player began at
    private var selfSeekUntil = 0L // events caused by our own seek arrive slightly later; ignore them for a moment
    private var elapsed = 0L // wall-clock ms spent in the current phase while actually playing
    private var lastTick = 0L
    private var fadeMs = 0L
    private var started = false

    fun start() {
        if (started) return
        started = true
        main.addListener(this)
        scope.launch {
            while (true) {
                try {
                    step()
                } catch (e: Exception) {
                    abort(blockCurrent = true)
                }
                delay(if (phase == Phase.Idle) 400L else 30L)
            }
        }
    }

    override fun onPositionDiscontinuity(
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int,
    ) {
        if (System.currentTimeMillis() < selfSeekUntil) return
        if (phase == Phase.Armed || phase == Phase.Blend || phase == Phase.Fading) abort(blockCurrent = false)
    }

    override fun onRepeatModeChanged(repeatMode: Int) {
        if (phase == Phase.Armed || phase == Phase.Blend) abort(blockCurrent = false)
    }

    private fun speed(): Float = main.playbackParameters.speed.coerceAtLeast(0.1f)

    private fun eligible(fade: Long): Boolean {
        if (fade <= 0L || main.playbackState != Player.STATE_READY) return false
        if (main.repeatMode == Player.REPEAT_MODE_ONE || !main.hasNextMediaItem()) return false
        if (sleepWaitsForSongEnd()) return false
        val dur = main.duration
        if (dur == C.TIME_UNSET || dur <= 0) return false
        return dur / speed() >= 3 * fade
    }

    private fun remainingWall(): Long = ((main.duration - main.currentPosition) / speed()).toLong()

    private fun step() {
        val now = System.currentTimeMillis()
        val dt = (now - lastTick).coerceIn(0L, 200L)
        lastTick = now
        fadeMs = settings.crossfadeSeconds * 1000L
        val id = main.currentMediaItem?.mediaId

        when (phase) {
            Phase.Idle -> {
                if (blockedId != null && id != blockedId) blockedId = null
                // Nothing is fading, so nothing may hold the volume down. This heals any fade left behind by an interrupted one.
                mixer.setFade(1f)
                if (!main.isPlaying || id == null || id == blockedId || !eligible(fadeMs)) return
                val rem = remainingWall()
                if (rem <= fadeMs + LEAD_MS && rem > fadeMs + BLEND_MS + JOIN_MS) arm(id)
            }

            Phase.Armed -> {
                val s = second ?: return abort(true)
                if (id != armedId || fadeMs <= 0L) return abort(false)
                if (s.playerError != null) return abort(true)
                if (!main.isPlaying) { if (s.isPlaying) s.pause(); return }
                if (s.playbackState == Player.STATE_READY && !s.isPlaying) {
                    val sp = speed()
                    if (main.currentPosition - startAt > 120L * sp) {
                        // Ready too late to join in step: pick a new join point a bit ahead and wait for it.
                        startAt = main.currentPosition + (500L * sp).toLong()
                        s.seekTo(startAt)
                    } else if (main.currentPosition >= startAt) {
                        s.play()
                    }
                }
                if (s.playbackParameters.speed != main.playbackParameters.speed) s.setPlaybackSpeed(main.playbackParameters.speed)
                if (remainingWall() <= fadeMs + BLEND_MS) {
                    if (!s.isPlaying) return abort(true) // second player wasn't ready in time: no crossfade this time
                    phase = Phase.Blend
                    elapsed = 0L
                }
            }

            Phase.Blend -> {
                val s = second ?: return abort(true)
                if (id != armedId) return abort(false)
                if (!main.isPlaying) { if (s.isPlaying) s.pause(); return } else if (!s.isPlaying) s.play()
                elapsed += dt
                val t = (elapsed.toFloat() / BLEND_MS).coerceIn(0f, 1f)
                // Short equal-power blend from the main player to the second one: hides any small timing offset.
                mixer.setFade(cos(t * PI / 2).toFloat())
                s.volume = sin(t * PI / 2).toFloat()
                if (t >= 1f) {
                    selfSeekUntil = System.currentTimeMillis() + 1000L
                    main.seekToNextMediaItem()
                    armedId = main.currentMediaItem?.mediaId
                    phase = Phase.Fading
                    elapsed = 0L
                }
            }

            Phase.Fading -> {
                val s = second ?: return abort(false)
                if (id != armedId) return finish() // user skipped during the fade
                if (!main.isPlaying) { if (s.isPlaying) s.pause(); return } else if (s.playbackState == Player.STATE_READY && !s.isPlaying) s.play()
                elapsed += dt
                val t = (elapsed.toFloat() / fadeMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
                mixer.setFade(sin(t * PI / 2).toFloat())
                s.volume = cos(t * PI / 2).toFloat()
                if (t >= 1f) finish()
            }
        }
    }

    private fun arm(id: String) {
        val item: MediaItem = main.currentMediaItem ?: return
        val s = second ?: newPlayer().also { second = it }
        val sp = speed()
        // Start a little ahead of where the main player is, so the second one is buffered and can join in step.
        startAt = main.currentPosition + (800L * sp).toLong()
        s.volume = 0f
        s.setPlaybackSpeed(sp)
        s.setMediaItem(item, startAt)
        s.playWhenReady = false
        s.prepare()
        armedId = id
        phase = Phase.Armed
        elapsed = 0L
        Diag.log("crossfade: armed")
    }

    private fun finish() {
        Diag.log("crossfade: done")
        second?.let { it.stop(); it.clearMediaItems() }
        mixer.setFade(1f)
        phase = Phase.Idle
        armedId = null
    }

    private fun abort(blockCurrent: Boolean) {
        Diag.log("crossfade: cancelled (block=$blockCurrent)")
        if (blockCurrent) blockedId = main.currentMediaItem?.mediaId
        second?.let { runCatching { it.stop(); it.clearMediaItems() } }
        mixer.setFade(1f)
        phase = Phase.Idle
        armedId = null
    }

    private companion object {
        const val LEAD_MS = 4000L // start preparing this long before the fade
        const val JOIN_MS = 1500L // ...but never later than this, so the second player has time to join
        const val BLEND_MS = 80L
    }
}
