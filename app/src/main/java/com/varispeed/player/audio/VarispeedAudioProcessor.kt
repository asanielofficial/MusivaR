package com.varispeed.player.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Classic "varispeed" processor: plain sample-rate conversion with no time-stretching.
 *
 * Output has the same sample rate as the input, but it is produced by reading the input at
 * `rate` input-frames per output-frame. Speed and pitch therefore change together by exactly
 * the same factor, like a turntable or tape machine. No windows, grains or overlap-add.
 *
 * Interpolation: band-limited windowed-sinc (Blackman window, 16 taps per side). When
 * rate > 1 (downsampling) the kernel is stretched so content above the new Nyquist is
 * filtered out instead of aliasing.
 */
@UnstableApi
class VarispeedAudioProcessor : BaseAudioProcessor() {

    companion object {
        const val MIN_RATE = 0.5
        const val MAX_RATE = 2.0

        private const val HALF_TAPS = 16
        private const val RES = 512
        private const val MAX_REACH = HALF_TAPS * 2 // kernel half-width in input frames at MAX_RATE

        // Table of sinc(x) * blackman(x / HALF_TAPS) for x in [0, HALF_TAPS], RES entries per unit.
        private val TABLE = FloatArray(HALF_TAPS * RES + 2).also { t ->
            for (k in t.indices) {
                val x = k.toDouble() / RES
                val s = if (k == 0) 1.0 else sin(PI * x) / (PI * x)
                val w = if (x >= HALF_TAPS) 0.0
                else 0.42 + 0.5 * cos(PI * x / HALF_TAPS) + 0.08 * cos(2.0 * PI * x / HALF_TAPS)
                t[k] = (s * w).toFloat()
            }
        }

        private fun kernel(x: Double): Double {
            val p = x * RES
            val i = p.toInt()
            val f = p - i
            return TABLE[i] + (TABLE[i + 1] - TABLE[i]) * f
        }
    }

    @Volatile
    private var rateValue = 1.0

    private var channels = 0
    private var pcm16 = true

    /** Interleaved float input history. Frame index 0 is MAX_REACH frames of leading silence. */
    private var buf = FloatArray(0)
    private var bufFrames = 0

    /** Position (in input frames, relative to buf) of the next output sample. */
    private var pos = 0.0

    private val weights = DoubleArray(2 * MAX_REACH + 8)

    /** Sets the playback rate (1.0 = unchanged, 2.0 = double speed and one octave up). */
    fun setRate(r: Double): Double {
        rateValue = r.coerceIn(MIN_RATE, MAX_RATE)
        return rateValue
    }

    fun getRate(): Double = rateValue

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
            inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT
        ) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        if (inputAudioFormat.channelCount < 1 || inputAudioFormat.channelCount > 8) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        // Same format out as in: the sample rate is unchanged, only the content is resampled.
        return inputAudioFormat
    }

    override fun onFlush() {
        if (inputAudioFormat.channelCount <= 0) return
        channels = inputAudioFormat.channelCount
        pcm16 = inputAudioFormat.encoding == C.ENCODING_PCM_16BIT
        ensure(MAX_REACH + 2)
        buf.fill(0f, 0, MAX_REACH * channels)
        bufFrames = MAX_REACH
        pos = MAX_REACH.toDouble()
    }

    override fun onReset() {
        buf = FloatArray(0)
        bufFrames = 0
        pos = 0.0
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val bytesPerSample = if (pcm16) 2 else 4
        val frames = inputBuffer.remaining() / (bytesPerSample * channels)
        if (frames == 0) {
            inputBuffer.position(inputBuffer.limit())
            return
        }
        ensure(bufFrames + frames + 2)
        var w = bufFrames * channels
        if (pcm16) {
            repeat(frames * channels) { buf[w++] = inputBuffer.getShort() / 32768f }
        } else {
            repeat(frames * channels) { buf[w++] = inputBuffer.getFloat() }
        }
        inputBuffer.position(inputBuffer.limit())
        bufFrames += frames
        render(Double.POSITIVE_INFINITY)
    }

    override fun onQueueEndOfStream() {
        if (channels == 0) return
        val realEnd = bufFrames.toDouble()
        val pad = MAX_REACH + 2
        ensure(bufFrames + pad + 2)
        buf.fill(0f, bufFrames * channels, (bufFrames + pad) * channels)
        bufFrames += pad
        render(realEnd)
    }

    private fun ensure(frames: Int) {
        val need = frames * channels
        if (buf.size < need) buf = buf.copyOf(maxOf(need, buf.size * 2))
    }

    /** Emits every output sample whose kernel is fully available and whose position is below limitPos. */
    private fun render(limitPos: Double) {
        val r = rateValue
        val fc = min(1.0, 1.0 / r)
        val reach = HALF_TAPS / fc
        val maxPos = min(limitPos, bufFrames - reach) - 1e-9
        if (pos >= maxPos) {
            compact()
            return
        }
        val count = ceil((maxPos - pos) / r).toInt()
        val ch = channels
        val out = replaceOutputBuffer(count * ch * (if (pcm16) 2 else 4))
        repeat(count) {
            val i0 = floor(pos - reach).toInt() + 1
            val i1 = floor(pos + reach).toInt()
            val n = i1 - i0 + 1
            var sum = 0.0
            for (j in 0 until n) {
                val x = abs((i0 + j - pos) * fc)
                val k = if (x >= HALF_TAPS) 0.0 else kernel(x)
                weights[j] = k
                sum += k
            }
            val norm = if (abs(sum) > 1e-9) 1.0 / sum else 1.0
            for (c in 0 until ch) {
                var acc = 0.0
                var idx = i0 * ch + c
                for (j in 0 until n) {
                    acc += buf[idx] * weights[j]
                    idx += ch
                }
                acc *= norm
                if (!acc.isFinite()) acc = 0.0
                if (pcm16) {
                    out.putShort((acc * 32768.0).roundToInt().coerceIn(-32768, 32767).toShort())
                } else {
                    out.putFloat(acc.toFloat())
                }
            }
            pos += r
        }
        out.flip()
        compact()
    }

    private fun compact() {
        val drop = floor(pos).toInt() - MAX_REACH - 2
        if (drop > 0) {
            System.arraycopy(buf, drop * channels, buf, 0, (bufFrames - drop) * channels)
            bufFrames -= drop
            pos -= drop
        }
    }
}
