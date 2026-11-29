package com.varispeed.player.audio

import android.content.Context
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink

/**
 * Replaces ExoPlayer's default Sonic-based (time-stretching) speed handling with the plain
 * varispeed resampler. ExoPlayer's "speed" value becomes the single varispeed rate; the "pitch"
 * value is ignored because pitch always follows speed.
 */
@UnstableApi
class VarispeedChain(
    val processor: VarispeedAudioProcessor,
    private val effects: AudioProcessor? = null,
) : DefaultAudioSink.AudioProcessorChain {

    override fun getAudioProcessors(): Array<AudioProcessor> = if (effects == null) arrayOf(processor) else arrayOf(processor, effects)

    override fun applyPlaybackParameters(playbackParameters: PlaybackParameters): PlaybackParameters {
        val r = processor.setRate(playbackParameters.speed.toDouble())
        return PlaybackParameters(r.toFloat(), playbackParameters.pitch)
    }

    override fun applySkipSilenceEnabled(skipSilenceEnabled: Boolean): Boolean = false

    /** Media time consumed for a given amount of audio played out at the current rate. */
    override fun getMediaDuration(playoutDuration: Long): Long =
        (playoutDuration * processor.getRate()).toLong()

    override fun getSkippedOutputFrameCount(): Long = 0L
}

@UnstableApi
class VarispeedRenderersFactory(
    context: Context,
    private val chain: VarispeedChain,
) : DefaultRenderersFactory(context) {

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
    ): AudioSink =
        DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioTrackPlaybackParams(false)
            .setAudioProcessorChain(chain)
            .build()
}
