package com.varispeed.player.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.varispeed.player.data.AppSettings
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** One immutable snapshot of every effect setting. Percent values are 0..100, gains are in dB. */
class Fx(
    val eqOn: Boolean = false,
    val gains: IntArray = IntArray(5),
    val bassDb: Int = 0,
    val reverbOn: Boolean = false,
    val mix: Int = 20,
    val size: Int = 50,
    val decay: Int = 50,
    val damping: Int = 50,
    val preMs: Int = 10,
    /** Gain before the equalizer, in dB. */
    val inGainDb: Int = 0,
    /** Output stage after everything else: 0 = off, 1 = limiter, 2 = hard clip. */
    val outMode: Int = 0,
    val ceilingDb: Int = -1,
    val releaseMs: Int = 150,
    /** ReplayGain levelling for the current song, in dB (added to the input gain). */
    val rgDb: Double = 0.0,
) {
    val eqActive get() = (eqOn && gains.any { it != 0 }) || bassDb != 0
    val bypass get() = !eqActive && !reverbOn && inGainDb == 0 && rgDb == 0.0 && outMode == 0
}

/** Shared by every player's [EffectsProcessor]; the audio thread picks up a new snapshot at the next buffer. */
class EffectsParams {
    @Volatile
    var fx: Fx = Fx()
        private set

    private var src: AppSettings? = null
    @Volatile private var rgDb = 0.0

    /** Uptime (ms) when audio with actual sound last went through the effects stage; read by the silence watchdog. */
    @Volatile var lastSoundAt = 0L
    /** Uptime (ms) when any audio last went through the effects stage. */
    @Volatile var lastFedAt = 0L

    /** Sets the ReplayGain levelling for the current song and publishes it to the audio thread. */
    fun setReplayGain(db: Double) {
        if (db == rgDb) return
        rgDb = db
        src?.let { load(it) }
    }

    fun load(s: AppSettings) {
        src = s
        fx = Fx(
            rgDb = rgDb,
            eqOn = s.eqOn,
            gains = intArrayOf(s.eq0, s.eq1, s.eq2, s.eq3, s.eq4),
            bassDb = s.bassDb,
            reverbOn = s.reverbOn,
            mix = s.revMix, size = s.revSize, decay = s.revDecay, damping = s.revDamp, preMs = s.revPre,
            inGainDb = s.inGainDb, outMode = s.outMode, ceilingDb = s.ceilingDb, releaseMs = s.limRelease,
        )
    }
}

val EQ_FREQS = intArrayOf(60, 230, 910, 3600, 14000)

/** Direct-form-II-transposed biquad with per-channel state. */
private class Biquad {
    var b0 = 1.0; var b1 = 0.0; var b2 = 0.0; var a1 = 0.0; var a2 = 0.0
    val z1 = DoubleArray(8)
    val z2 = DoubleArray(8)

    fun process(c: Int, x: Double): Double {
        val y = b0 * x + z1[c]
        z1[c] = b1 * x - a1 * y + z2[c]
        z2[c] = b2 * x - a2 * y
        return y
    }

    fun reset() { z1.fill(0.0); z2.fill(0.0) }

    fun peaking(sr: Int, f: Double, gainDb: Double, q: Double) {
        val a = 10.0.pow(gainDb / 40.0)
        val w = 2 * PI * f / sr
        val alpha = sin(w) / (2 * q)
        val cw = cos(w)
        val a0 = 1 + alpha / a
        b0 = (1 + alpha * a) / a0; b1 = -2 * cw / a0; b2 = (1 - alpha * a) / a0
        a1 = -2 * cw / a0; a2 = (1 - alpha / a) / a0
    }

    fun lowShelf(sr: Int, f: Double, gainDb: Double) {
        val a = 10.0.pow(gainDb / 40.0)
        val w = 2 * PI * f / sr
        val cw = cos(w)
        val alpha = sin(w) / 2 * sqrt(2.0)
        val t = 2 * sqrt(a) * alpha
        val a0 = (a + 1) + (a - 1) * cw + t
        b0 = a * ((a + 1) - (a - 1) * cw + t) / a0
        b1 = 2 * a * ((a - 1) - (a + 1) * cw) / a0
        b2 = a * ((a + 1) - (a - 1) * cw - t) / a0
        a1 = -2 * ((a - 1) + (a + 1) * cw) / a0
        a2 = ((a + 1) + (a - 1) * cw - t) / a0
    }
}

/** Freeverb-style reverb for one channel: 8 damped comb filters in parallel, then 4 allpass filters. */
private class ReverbChannel(private val sr: Int, private val spread: Int, private val scale: Double, preMs: Int) {
    private val combLens = intArrayOf(1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617)
    private val apLens = intArrayOf(556, 441, 341, 225)
    private fun len(base: Int) = ((base + spread) * sr / 44100.0 * scale).toInt().coerceAtLeast(8)
    private val combs = Array(8) { FloatArray(len(combLens[it])) }
    private val combPos = IntArray(8)
    private val combStore = FloatArray(8)
    private val aps = Array(4) { FloatArray(len(apLens[it])) }
    private val apPos = IntArray(4)
    private val pre = FloatArray((preMs * sr / 1000).coerceAtLeast(1))
    private var prePos = 0

    fun process(x: Float, feedback: Float, damp: Float): Float {
        val d: Float
        if (pre.size > 1) { d = pre[prePos]; pre[prePos] = x; prePos = (prePos + 1) % pre.size } else d = x
        val input = d * 0.015f
        var sum = 0f
        for (i in 0 until 8) {
            val buf = combs[i]
            val p = combPos[i]
            val out = buf[p]
            combStore[i] = out * (1f - damp) + combStore[i] * damp + 1e-20f // tiny offset keeps values out of denormals
            buf[p] = input + combStore[i] * feedback
            combPos[i] = if (p + 1 >= buf.size) 0 else p + 1
            sum += out
        }
        for (i in 0 until 4) {
            val buf = aps[i]
            val p = apPos[i]
            val b = buf[p]
            val o = -sum + b
            buf[p] = sum + b * 0.5f
            apPos[i] = if (p + 1 >= buf.size) 0 else p + 1
            sum = o
        }
        return sum
    }
}

/**
 * Equalizer (5 peaking bands + a bass shelf) followed by a reverb. Sits after the varispeed stage, so the effects
 * act on the already pitch-shifted sound. When everything is off the audio passes through untouched.
 */
@UnstableApi
class EffectsProcessor(private val params: EffectsParams) : BaseAudioProcessor() {

    private var seen: Fx? = null
    private var ch = 0
    private var sr = 44100
    private var pcm16 = true
    private val bands = Array(5) { Biquad() }
    private val shelf = Biquad()
    private var useBand = BooleanArray(5)
    private var useShelf = false
    private var rev: Array<ReverbChannel>? = null
    private var revSize = -1
    private var revPre = -1
    private var feedback = 0.8f
    private var damp = 0.3f
    private var wet = 0f
    private var dry = 1f
    private var gainLin = 1.0
    private var ceilLin = 0.89
    private var relCoef = 0.999
    private var atkCoef = 0.9
    private var limGain = 1.0
    private var look = 1
    private var ring = DoubleArray(0)
    private var ringPos = 0
    private var frame = DoubleArray(8)

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        if (inputAudioFormat.channelCount < 1 || inputAudioFormat.channelCount > 8) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        return inputAudioFormat
    }

    override fun onFlush() {
        ch = inputAudioFormat.channelCount
        sr = inputAudioFormat.sampleRate.coerceAtLeast(8000)
        pcm16 = inputAudioFormat.encoding == C.ENCODING_PCM_16BIT
        bands.forEach { it.reset() }
        shelf.reset()
        look = (sr * 0.002).toInt().coerceAtLeast(2)
        ring = DoubleArray(look * ch)
        ringPos = 0
        limGain = 1.0
        rev = null
        revSize = -1
        seen = null
    }

    override fun onReset() {
        rev = null
        seen = null
    }

    /** Records (for the silence watchdog) whether this buffer carries any sound; looks at a sample of it only. */
    private fun noteSound(b: ByteBuffer) {
        val now = android.os.SystemClock.uptimeMillis()
        params.lastFedAt = now
        val d = b.duplicate().order(b.order())
        var sound = false
        if (pcm16) {
            var i = d.position()
            while (i + 1 < d.limit()) { if (d.getShort(i).toInt() != 0) { sound = true; break }; i += 14 }
        } else {
            var i = d.position()
            while (i + 3 < d.limit()) { if (kotlin.math.abs(d.getFloat(i)) > 1e-6f) { sound = true; break }; i += 28 }
        }
        if (sound) params.lastSoundAt = now
    }

    private fun refresh(fx: Fx) {
        seen = fx
        for (i in 0 until 5) {
            val g = if (fx.eqOn) fx.gains[i] else 0
            useBand[i] = g != 0
            if (g != 0) bands[i].peaking(sr, EQ_FREQS[i].toDouble().coerceAtMost(sr * 0.45), g.toDouble(), 1.0)
        }
        gainLin = 10.0.pow((fx.inGainDb + fx.rgDb) / 20.0)
        ceilLin = 10.0.pow(fx.ceilingDb.coerceIn(-24, 0) / 20.0)
        relCoef = kotlin.math.exp(-1.0 / (sr * fx.releaseMs.coerceAtLeast(5) / 1000.0))
        atkCoef = 1.0 - kotlin.math.exp(-1.0 / (sr * 0.0005))
        useShelf = fx.bassDb != 0
        if (useShelf) shelf.lowShelf(sr, 110.0, fx.bassDb.toDouble())
        if (fx.reverbOn) {
            val scale = 0.6 + fx.size / 100.0 * 1.0
            if (rev == null || fx.size != revSize || fx.preMs != revPre) {
                val n = minOf(ch, 2)
                rev = Array(n) { ReverbChannel(sr, if (it == 1) 23 else 0, scale, fx.preMs) }
                revSize = fx.size
                revPre = fx.preMs
            }
            feedback = 0.60f + 0.37f * (fx.decay / 100f)
            damp = 0.05f + 0.85f * (fx.damping / 100f)
            wet = fx.mix / 100f * 3f
            dry = 1f - fx.mix / 100f * 0.5f
        } else {
            rev = null
            revSize = -1
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val fx = params.fx
        if (fx !== seen) refresh(fx)
        val n = inputBuffer.remaining()
        if (n == 0) return
        noteSound(inputBuffer)
        val out = replaceOutputBuffer(n)
        if (fx.bypass) {
            out.put(inputBuffer)
            out.flip()
            return
        }
        val bps = if (pcm16) 2 else 4
        val frames = n / (bps * ch)
        val reverb = if (fx.reverbOn) rev else null
        val eq = fx.eqActive
        val mode = if (fx.outMode == 0 && fx.rgDb > 0.05) 1 else fx.outMode // a boost always gets the limiter
        var bad = false
        val gain = gainLin
        for (f in 0 until frames) {
            var peak = 0.0
            for (c in 0 until ch) {
                var x = if (pcm16) inputBuffer.getShort() / 32768.0 else inputBuffer.getFloat().toDouble()
                x *= gain
                if (eq) {
                    for (i in 0 until 5) if (useBand[i]) x = bands[i].process(c, x)
                    if (useShelf) x = shelf.process(c, x)
                }
                if (reverb != null && c < reverb.size) {
                    x = x * dry + reverb[c].process(x.toFloat(), feedback, damp) * wet
                }
                frame[c] = x
                val a = kotlin.math.abs(x)
                if (a > peak) peak = a
            }
            if (mode == 1) {
                // Look-ahead limiter: the gain is computed now but applied to the signal a couple of ms later.
                val target = if (peak > ceilLin) ceilLin / peak else 1.0
                limGain = if (target < limGain) limGain + (target - limGain) * atkCoef else target + (limGain - target) * relCoef
                val base = ringPos * ch
                for (c in 0 until ch) {
                    val delayed = ring[base + c]
                    ring[base + c] = frame[c]
                    frame[c] = delayed * limGain
                }
                ringPos = if (ringPos + 1 >= look) 0 else ringPos + 1
            }
            for (c in 0 until ch) {
                var y = frame[c]
                if (!y.isFinite()) { y = 0.0; bad = true }
                if (mode != 0) y = y.coerceIn(-ceilLin, ceilLin) // hard clip, or the limiter's safety net
                val yc = y.coerceIn(-1.0, 1.0)
                if (pcm16) out.putShort((yc * 32767.0).toInt().toShort()) else out.putFloat(yc.toFloat())
            }
        }
        if (bad) {
            // A filter went out of range (NaN/infinity). Clear its memory so the sound comes back instead of staying silent.
            bands.forEach { it.reset() }
            shelf.reset()
            ring.fill(0.0)
            limGain = 1.0
            rev = null
            revSize = -1
            seen = null
        }
        // Any trailing partial frame is passed through unchanged.
        while (inputBuffer.hasRemaining()) out.put(inputBuffer.get())
        out.flip()
    }
}
