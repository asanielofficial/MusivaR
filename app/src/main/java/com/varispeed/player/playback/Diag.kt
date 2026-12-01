package com.varispeed.player.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/**
 * A short in-memory log of what the player did (song changes, volume, speed, errors, underruns, sleep timer and crossfade
 * steps). It is never written to disk or sent anywhere; Settings > About can copy it so a playback problem can be diagnosed.
 */
@UnstableApi
object Diag {
    private const val MAX = 400
    private val lines = ArrayDeque<String>()
    private val clock = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private var attached = false

    @Synchronized
    fun log(msg: String) {
        if (lines.size >= MAX) lines.removeFirst()
        lines.addLast(clock.format(Date()) + "  " + msg)
    }

    @Synchronized
    fun dump(): String = lines.joinToString("\n").ifEmpty { "(empty)" }

    fun attach(player: ExoPlayer) {
        if (attached) return
        attached = true
        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onPlaybackStateChanged(eventTime: AnalyticsListener.EventTime, state: Int) {
                log("state ${listOf("IDLE", "BUFFERING", "READY", "ENDED").getOrElse(state) { "$state" }}")
            }

            override fun onPlayWhenReadyChanged(eventTime: AnalyticsListener.EventTime, playWhenReady: Boolean, reason: Int) {
                log("playWhenReady=$playWhenReady reason=$reason")
            }

            override fun onIsPlayingChanged(eventTime: AnalyticsListener.EventTime, isPlaying: Boolean) {
                log("isPlaying=$isPlaying")
            }

            override fun onMediaItemTransition(eventTime: AnalyticsListener.EventTime, mediaItem: MediaItem?, reason: Int) {
                log("song -> ${mediaItem?.mediaMetadata?.title} (reason $reason, volume ${player.volume}, speed ${player.playbackParameters.speed})")
            }

            override fun onPlaybackParametersChanged(eventTime: AnalyticsListener.EventTime, playbackParameters: PlaybackParameters) {
                log("speed=${playbackParameters.speed}")
            }

            override fun onVolumeChanged(eventTime: AnalyticsListener.EventTime, volume: Float) {
                log("player volume=$volume")
            }

            override fun onAudioUnderrun(eventTime: AnalyticsListener.EventTime, bufferSize: Int, bufferSizeMs: Long, elapsedSinceLastFeedMs: Long) {
                log("audio underrun (fed ${elapsedSinceLastFeedMs} ms ago)")
            }

            override fun onAudioSinkError(eventTime: AnalyticsListener.EventTime, audioSinkError: Exception) {
                log("audio sink error: $audioSinkError")
            }

            override fun onAudioSessionIdChanged(eventTime: AnalyticsListener.EventTime, audioSessionId: Int) {
                log("audio session $audioSessionId")
            }

            override fun onPlayerError(eventTime: AnalyticsListener.EventTime, error: PlaybackException) {
                log("PLAYER ERROR ${error.errorCodeName}: ${error.message}")
            }
        })
    }
}
