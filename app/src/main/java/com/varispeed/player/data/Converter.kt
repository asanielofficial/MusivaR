package com.varispeed.player.data

import android.content.Context
import android.media.MediaScannerConnection
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateListOf
import com.varispeed.player.VarispeedApp
import com.varispeed.player.ytdl.Ytdl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

enum class ConvFormat(val label: String, val ext: String) {
    Opus("Opus (.opus)", "opus"),
    Flac("FLAC (.flac)", "flac"),
}

/**
 * [kbps] is for Opus; [flacLevel] (0 fastest .. 8 smallest) for FLAC. [sampleRate] / [channels] 0 = keep.
 * [bit16] makes FLAC 16-bit. [replace] deletes each original after its conversion worked.
 */
data class ConvOptions(
    val format: ConvFormat,
    val kbps: Int = 96,
    val flacLevel: Int = 5,
    val sampleRate: Int = 0,
    val channels: Int = 0,
    val bit16: Boolean = false,
    val replace: Boolean = false,
)

/** Converts songs with the ffmpeg that ships with the downloader. One file at a time, progress readable from Compose. */
class Converter(private val app: VarispeedApp) {
    var active by mutableStateOf(false); private set
    var total by mutableIntStateOf(0); private set
    var done by mutableIntStateOf(0); private set
    var current by mutableStateOf(""); private set
    val failures = mutableStateListOf<String>()
    /** Set when a batch ends; the UI shows it once and calls [dismissSummary]. */
    var summary by mutableStateOf<String?>(null); private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    @Volatile private var proc: Process? = null
    @Volatile private var cancelled = false

    fun dismissSummary() { summary = null }

    fun cancel() { cancelled = true; proc?.destroy() }

    fun start(songs: List<Song>, o: ConvOptions, afterBatch: () -> Unit) {
        if (active) return
        val list = songs.filter { !it.isOnline }.distinctBy { it.path }
        if (list.isEmpty()) return
        active = true; cancelled = false; total = list.size; done = 0; current = ""; failures.clear(); summary = null
        job = scope.launch {
            var ok = 0
            var skipped = 0
            val scan = ArrayList<String>()
            val bin = runCatching { Ytdl.ensureInit(app); findFfmpeg(app) }.getOrNull()
            for (s in list) {
                if (cancelled) break
                current = s.title
                try {
                    if (bin == null) throw IllegalStateException("ffmpeg isn't available on this device")
                    when (val r = convertOne(bin, s, o)) {
                        null -> skipped++
                        else -> { ok++; scan += r.scan; r.repath?.let { (a, b) -> runCatching { app.db.playlistDao().repath(a, b) } } }
                    }
                } catch (e: Exception) {
                    if (!cancelled) failures += "${s.title}: ${e.message?.lines()?.lastOrNull { it.isNotBlank() } ?: e.javaClass.simpleName}"
                }
                done++
            }
            if (scan.isNotEmpty()) {
                val paths = scan.distinct().toTypedArray()
                val latch = CountDownLatch(paths.size)
                MediaScannerConnection.scanFile(app, paths, null) { _, _ -> latch.countDown() }
                latch.await(60, TimeUnit.SECONDS)
            }
            summary = buildString {
                append(if (cancelled) "Stopped. " else "Done. ")
                append("Converted $ok")
                if (skipped > 0) append(", skipped $skipped already in ${o.format.ext.uppercase()}")
                if (failures.isNotEmpty()) append(", failed ${failures.size}:\n" + failures.take(6).joinToString("\n") { "• $it" })
            }
            active = false
            android.os.Handler(android.os.Looper.getMainLooper()).post { app.fileTick++; afterBatch() }
        }
    }

    private class Done(val scan: List<String>, val repath: Pair<String, String>?)

    /** Returns null when the song is already in the target format. */
    private fun convertOne(bin: File, s: Song, o: ConvOptions): Done? {
        val src = File(s.path)
        if (!src.isFile) throw IllegalStateException("file not found")
        if (src.extension.equals(o.format.ext, true)) return null
        var target = File(src.parentFile, src.nameWithoutExtension + "." + o.format.ext)
        var n = 1
        while (target.exists()) target = File(src.parentFile, "${src.nameWithoutExtension} (${n++}).${o.format.ext}")
        val tmp = File(src.parentFile, ".${target.name}.part")
        try {
            val withCover = o.format == ConvFormat.Flac
            var r = run(bin, args(src, tmp, o, withCover))
            if (r.first != 0 && withCover && !cancelled) { tmp.delete(); r = run(bin, args(src, tmp, o, false)) }
            if (cancelled) throw IllegalStateException("cancelled")
            if (r.first != 0 || !tmp.isFile || tmp.length() == 0L) throw IllegalStateException(r.second.ifBlank { "ffmpeg failed (code ${r.first})" })
            if (!tmp.renameTo(target)) throw IllegalStateException("couldn't save the converted file")
        } finally {
            tmp.delete()
        }
        val scan = arrayListOf(target.path)
        var repath: Pair<String, String>? = null
        if (o.replace && src.delete()) { scan += src.path; repath = src.path to target.path }
        return Done(scan, repath)
    }

    private fun args(src: File, out: File, o: ConvOptions, cover: Boolean): List<String> {
        val a = arrayListOf("-nostdin", "-y", "-v", "error", "-i", src.path, "-map", "0:a:0")
        if (cover) { a += listOf("-map", "0:v:0?", "-c:v", "copy", "-disposition:v", "attached_pic") }
        a += listOf("-map_metadata", "0")
        when (o.format) {
            ConvFormat.Opus -> {
                a += listOf("-c:a", "libopus", "-b:a", "${o.kbps.coerceIn(8, 510)}k", "-vbr", "on")
                // Opus only takes 8, 12, 16, 24 or 48 kHz; anything else is resampled to 48 kHz.
                val rate = if (o.sampleRate in setOf(8000, 12000, 16000, 24000, 48000)) o.sampleRate else 48000
                a += listOf("-ar", rate.toString())
            }
            ConvFormat.Flac -> {
                a += listOf("-c:a", "flac", "-compression_level", o.flacLevel.coerceIn(0, 8).toString())
                if (o.sampleRate > 0) a += listOf("-ar", o.sampleRate.toString())
                if (o.bit16) a += listOf("-sample_fmt", "s16")
            }
        }
        if (o.channels > 0) a += listOf("-ac", o.channels.toString())
        a += listOf("-f", o.format.ext, out.path)
        return a
    }

    private fun run(bin: File, cmd: List<String>): Pair<Int, String> {
        val full = listOf(bin.path) + cmd
        val pb = ProcessBuilder(full).redirectErrorStream(true)
        pb.environment()["LD_LIBRARY_PATH"] = libPath(app)
        val p = pb.start()
        proc = p
        val tail = ArrayDeque<String>()
        p.inputStream.bufferedReader().forEachLine { l -> if (l.isNotBlank()) { tail.addLast(l.trim()); if (tail.size > 6) tail.removeFirst() } }
        val code = p.waitFor()
        proc = null
        return code to tail.joinToString("\n")
    }

    companion object {
        private fun root(ctx: Context) = File(ctx.noBackupFilesDir, "youtubedl-android")

        /** The ffmpeg executable the downloader library installed (a native library file, so it may be executed). */
        fun findFfmpeg(ctx: Context): File? {
            val native = File(ctx.applicationInfo.nativeLibraryDir, "libffmpeg.so")
            if (native.isFile) return native
            return root(ctx).walkTopDown().firstOrNull { it.isFile && it.name == "libffmpeg.so" }
        }

        /** Every folder under the downloader's packages that holds shared libraries, so ffmpeg finds its codecs. */
        fun libPath(ctx: Context): String {
            val dirs = LinkedHashSet<String>()
            root(ctx).walkTopDown().filter { it.isFile && it.name.endsWith(".so") }.forEach { dirs += it.parent!! }
            return dirs.joinToString(":")
        }
    }
}
