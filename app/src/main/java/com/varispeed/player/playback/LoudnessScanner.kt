package com.varispeed.player.playback

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.varispeed.player.data.LibraryCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.tan

/** A measured ReplayGain result: gain to reach -18 LUFS, and the sample peak (1.0 = full scale). */
class ScanResult(val gainDb: Double, val peak: Double)

/**
 * Measures the loudness of files that have no ReplayGain tags (ITU-R BS.1770 / EBU R128 integrated loudness, K-weighted and
 * gated) by decoding them in the background, and remembers the results. Gain is relative to the ReplayGain 2.0 reference of -18 LUFS.
 */
class LoudnessScanner(private val ctx: Context, private val scope: CoroutineScope) {
    private val results = ConcurrentHashMap<String, ScanResult>()
    private val file = File(ctx.filesDir, "rg_scan.json")
    private var job: Job? = null

    var running by mutableStateOf(false); private set
    var done by mutableIntStateOf(0); private set
    var total by mutableIntStateOf(0); private set
    var failed by mutableIntStateOf(0); private set
    var scannedCount by mutableIntStateOf(0); private set

    init {
        runCatching {
            val o = JSONObject(file.readText())
            o.keys().forEach { k -> o.getJSONArray(k).let { a -> results[k] = ScanResult(a.getDouble(0), a.getDouble(1)) } }
        }
        scannedCount = results.size
    }

    fun get(path: String): ScanResult? = results[path]

    /** Called when a result becomes available for the song that is playing (so its gain updates at once). */
    var onResult: ((String) -> Unit)? = null

    fun clear() {
        cancel()
        results.clear(); scannedCount = 0
        runCatching { file.delete() }
    }

    fun cancel() { job?.cancel() }

    fun start() {
        if (running) return
        running = true; done = 0; failed = 0; total = 0
        job = scope.launch(Dispatchers.Default) {
            try {
                val songs = LibraryCache.read(ctx).orEmpty().filter { !it.isOnline && !results.containsKey(it.path) }.distinctBy { it.path }
                withContext(Dispatchers.Main) { total = songs.size }
                for (s in songs) {
                    if (!isActive) break
                    val r = runCatching { analyze(s.path) { !isActive } }.getOrNull()
                    if (r != null) { results[s.path] = r; withContext(Dispatchers.Main) { onResult?.invoke(s.path) } } else if (isActive) failed++
                    withContext(Dispatchers.Main) { done++; scannedCount = results.size }
                    if (done % 25 == 0) save()
                }
            } finally {
                save()
                withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Main) { running = false }
            }
        }
    }

    private fun save() {
        runCatching {
            val o = JSONObject()
            results.forEach { (k, v) -> o.put(k, JSONArray().put(v.gainDb).put(v.peak)) }
            file.writeText(o.toString())
        }
    }

    // ---- measurement ----

    private class Meter {
        var ch = 2; var sr = 44100
        var peak = 0.0
        val subEnergy = ArrayList<Double>()
        private var s1 = DoubleArray(0); private var s2 = DoubleArray(0) // [ch*2] DF2T state per stage
        private var b = DoubleArray(6) // shelf b0 b1 b2, hp (b fixed) unused
        private var sa1 = 0.0; private var sa2 = 0.0; private var sb0 = 1.0; private var sb1 = 0.0; private var sb2 = 0.0
        private var ha1 = 0.0; private var ha2 = 0.0
        private var acc = DoubleArray(0)
        private var w = DoubleArray(0)
        private var subLen = 4410
        private var n = 0

        fun configure(channels: Int, rate: Int) {
            ch = channels.coerceIn(1, 8); sr = rate.coerceAtLeast(8000)
            s1 = DoubleArray(ch * 2); s2 = DoubleArray(ch * 2); acc = DoubleArray(ch); n = 0
            w = DoubleArray(ch) { 1.0 }
            if (ch == 6) { w[3] = 0.0; w[4] = 1.41; w[5] = 1.41 } else if (ch > 3) for (i in 3 until ch) w[i] = 1.41
            subLen = sr / 10
            // Stage 1: high shelf (+4 dB), stage 2: high-pass at 38 Hz, as in BS.1770.
            val f0 = 1681.974450955533; val g = 3.999843853973347; val q = 0.7071752369554196
            val k = tan(PI * f0 / sr); val vh = 10.0.pow(g / 20.0); val vb = vh.pow(0.4996667741545416)
            val a0 = 1.0 + k / q + k * k
            sb0 = (vh + vb * k / q + k * k) / a0; sb1 = 2.0 * (k * k - vh) / a0; sb2 = (vh - vb * k / q + k * k) / a0
            sa1 = 2.0 * (k * k - 1.0) / a0; sa2 = (1.0 - k / q + k * k) / a0
            val f1 = 38.13547087602444; val q1 = 0.5003270373238773
            val k1 = tan(PI * f1 / sr); val c0 = 1.0 + k1 / q1 + k1 * k1
            ha1 = 2.0 * (k1 * k1 - 1.0) / c0; ha2 = (1.0 - k1 / q1 + k1 * k1) / c0
        }

        private fun sample(c: Int, x: Double) {
            val ax = abs(x); if (ax > peak) peak = ax
            var y = sb0 * x + s1[c * 2]
            s1[c * 2] = sb1 * x - sa1 * y + s1[c * 2 + 1]
            s1[c * 2 + 1] = sb2 * x - sa2 * y
            val x2 = y
            y = x2 + s2[c * 2]
            s2[c * 2] = -2.0 * x2 - ha1 * y + s2[c * 2 + 1]
            s2[c * 2 + 1] = x2 - ha2 * y
            acc[c] += y * y
        }

        private fun endFrame() {
            if (++n >= subLen) {
                var e = 0.0
                for (c in 0 until ch) { e += w[c] * acc[c] / n; acc[c] = 0.0 }
                subEnergy.add(e); n = 0
            }
        }

        fun feed16(buf: java.nio.ShortBuffer) {
            while (buf.remaining() >= ch) { for (c in 0 until ch) sample(c, buf.get() / 32768.0); endFrame() }
        }

        fun feedFloat(buf: java.nio.FloatBuffer) {
            while (buf.remaining() >= ch) { for (c in 0 until ch) sample(c, buf.get().toDouble()); endFrame() }
        }

        /** Integrated loudness in LUFS, or null for silence. */
        fun loudness(): Double? {
            val subs = subEnergy
            if (subs.isEmpty()) return null
            val blocks = if (subs.size < 4) listOf(subs.average()) else (0..subs.size - 4).map { (subs[it] + subs[it + 1] + subs[it + 2] + subs[it + 3]) / 4.0 }
            fun lu(e: Double) = -0.691 + 10.0 * log10(e)
            val abs = blocks.filter { it > 0 && lu(it) > -70.0 }
            if (abs.isEmpty()) return null
            val thr = lu(abs.average()) - 10.0
            val gated = abs.filter { lu(it) > thr }.ifEmpty { abs }
            return lu(gated.average())
        }
    }

    private fun analyze(path: String, cancelled: () -> Boolean): ScanResult? {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(path)
            var idx = -1; var fmt: MediaFormat? = null
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { idx = i; fmt = f; break }
            }
            if (idx < 0 || fmt == null) return null
            ex.selectTrack(idx)
            val meter = Meter()
            meter.configure(fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT), fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE))
            val c = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
            codec = c
            c.configure(fmt, null, null, 0); c.start()
            val info = MediaCodec.BufferInfo()
            var inDone = false; var outDone = false; var float = false
            var idle = 0
            while (!outDone) {
                if (cancelled()) return null
                if (!inDone) {
                    val ib = c.dequeueInputBuffer(10_000)
                    if (ib >= 0) {
                        val buf = c.getInputBuffer(ib)!!
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) { c.queueInputBuffer(ib, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true }
                        else { c.queueInputBuffer(ib, 0, n, ex.sampleTime, 0); ex.advance() }
                    }
                }
                val ob = c.dequeueOutputBuffer(info, 10_000)
                when {
                    ob >= 0 -> {
                        idle = 0
                        val buf = c.getOutputBuffer(ob)
                        if (buf != null && info.size > 0) {
                            buf.position(info.offset); buf.limit(info.offset + info.size); buf.order(ByteOrder.LITTLE_ENDIAN)
                            if (float) meter.feedFloat(buf.asFloatBuffer()) else meter.feed16(buf.asShortBuffer())
                        }
                        c.releaseOutputBuffer(ob, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
                    }
                    ob == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val nf = c.outputFormat
                        float = nf.containsKey("pcm-encoding") && nf.getInteger("pcm-encoding") == AudioFormat.ENCODING_PCM_FLOAT
                        meter.configure(nf.getInteger(MediaFormat.KEY_CHANNEL_COUNT), nf.getInteger(MediaFormat.KEY_SAMPLE_RATE))
                    }
                    else -> if (inDone && ++idle > 500) return null // decoder stopped producing output
                }
            }
            val l = meter.loudness() ?: return null
            return ScanResult((-18.0 - l).coerceIn(-30.0, 30.0), meter.peak)
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { ex.release() }
        }
    }
}
