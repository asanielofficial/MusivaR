package com.varispeed.player.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

class VarispeedAudioProcessorTest {

    private val sampleRate = 44100
    private val freq = 440.0

    /** Runs a 2-second sine through the processor in odd-sized chunks and returns the output samples. */
    private fun run(rate: Double): ShortArray {
        val p = VarispeedAudioProcessor()
        p.setRate(rate)
        p.configure(AudioFormat(sampleRate, 1, C.ENCODING_PCM_16BIT))
        p.flush()

        val total = sampleRate * 2
        val input = ShortArray(total) { (sin(2 * PI * freq * it / sampleRate) * 12000).toInt().toShort() }
        val out = ArrayList<Short>()
        fun drain() {
            while (true) {
                val b = p.getOutput()
                if (!b.hasRemaining()) break
                while (b.remaining() >= 2) out.add(b.getShort())
            }
        }
        var i = 0
        while (i < total) {
            val n = minOf(3001, total - i)
            val bb = ByteBuffer.allocateDirect(n * 2).order(ByteOrder.nativeOrder())
            for (k in 0 until n) bb.putShort(input[i + k])
            bb.flip()
            p.queueInput(bb)
            drain()
            i += n
        }
        p.queueEndOfStream()
        drain()
        return out.toShortArray()
    }

    private fun measuredFrequency(s: ShortArray): Double {
        // Count upward zero crossings in the middle section, away from start/end effects.
        val from = s.size / 4
        val to = s.size * 3 / 4
        var crossings = 0
        var first = -1.0
        var last = -1.0
        for (i in from until to - 1) {
            if (s[i] < 0 && s[i + 1] >= 0) {
                val frac = -s[i].toDouble() / (s[i + 1] - s[i])
                val t = i + frac
                if (first < 0) first = t
                last = t
                crossings++
            }
        }
        return (crossings - 1) * sampleRate / (last - first)
    }

    @Test
    fun pitchAndLengthFollowRateTogether() {
        for (semitones in listOf(-5.0, -1.0, -0.1, 0.0, 0.37, 3.0, 7.0)) {
            val r = 2.0.pow(semitones / 12.0)
            val out = run(r)
            val expectedLen = (sampleRate * 2 / r).toInt()
            assertTrue("length at $semitones st: ${out.size} vs $expectedLen", kotlin.math.abs(out.size - expectedLen) < 80)
            val f = measuredFrequency(out)
            assertEquals("freq at $semitones st", freq * r, f, freq * r * 0.002)
        }
    }

    @Test
    fun unityRateIsTransparent() {
        val out = run(1.0)
        // Output (after the leading kernel delay is handled by construction) should match the input exactly.
        val ref = ShortArray(out.size) { (sin(2 * PI * freq * it / sampleRate) * 12000).toInt().toShort() }
        var maxErr = 0
        for (i in out.indices) maxErr = maxOf(maxErr, kotlin.math.abs(out[i] - ref[i]))
        assertTrue("max error $maxErr", maxErr <= 2)
    }
}
