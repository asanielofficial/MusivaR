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
    /** The progress dialog is hidden ("Run in background"); the conversion carries on. */
    var hidden by mutableStateOf(false)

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
        active = true; cancelled = false; total = list.size; done = 0; current = ""; failures.clear(); summary = null; hidden = false
        runCatching { androidx.core.content.ContextCompat.startForegroundService(app, android.content.Intent(app, ConvertService::class.java)) }
        job = scope.launch {
            var ok = 0
            var skipped = 0
            val scan = ArrayList<String>()
            val carry = ArrayList<Triple<Song, String, Boolean>>() // original, new file, original removed
            val bin = runCatching { Ytdl.ensureInit(app); findFfmpeg(app) }.getOrNull()
            for (s in list) {
                if (cancelled) break
                current = s.title
                try {
                    if (bin == null) throw IllegalStateException("ffmpeg isn't available on this device")
                    when (val r = convertOne(bin, s, o)) {
                        null -> skipped++
                        else -> { ok++; scan += r.scan; carry += Triple(s, r.target, r.replaced); r.repath?.let { (a, b) -> runCatching { app.db.playlistDao().repath(a, b) } } }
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
            // If the converted file reads as a different title/artist (tags can change in conversion), history follows it.
            var carried = 0
            for ((song, newPath, removed) in carry) runCatching {
                val key = keyOfFile(newPath) ?: return@runCatching
                if (key != song.statsKey) {
                    StatsKeys.carryOver(app.db, song.statsKey, key, move = removed)
                    app.playLog.rekey(song.statsKey, key, removed)
                    app.skipLog.rekey(song.statsKey, key, removed)
                    if (app.favorites.isFav(song.statsKey)) { app.favorites.set(key, true); if (removed) app.favorites.set(song.statsKey, false) }
                    carried++
                }
            }
            summary = buildString {
                append(if (cancelled) "Stopped. " else "Done. ")
                append("Converted $ok")
                if (carried > 0) append(" (stats moved to the new tags for $carried)")
                if (skipped > 0) append(", skipped $skipped already in ${o.format.ext.uppercase()}")
                if (failures.isNotEmpty()) append(", failed ${failures.size}:\n" + failures.take(6).joinToString("\n") { "• $it" })
            }
            active = false
            android.os.Handler(android.os.Looper.getMainLooper()).post { app.fileTick++; afterBatch() }
        }
    }

    private class Done(val scan: List<String>, val repath: Pair<String, String>?, val target: String, val replaced: Boolean)

    /** Returns null when the song is already in the target format. */
    private fun convertOne(bin: File, s: Song, o: ConvOptions): Done? {
        val src = File(s.path)
        if (!src.isFile) throw IllegalStateException("file not found")
        if (src.extension.equals(o.format.ext, true)) return null
        var target = File(src.parentFile, src.nameWithoutExtension + "." + o.format.ext)
        var n = 1
        while (target.exists()) target = File(src.parentFile, "${src.nameWithoutExtension} (${n++}).${o.format.ext}")
        val tmp = File(src.parentFile, ".${target.name}.part")
        val work = File(app.cacheDir, "conv-" + System.nanoTime()).also { it.mkdirs() }
        try {
            val cover = extractCover(bin, src, work)
            val meta = if (o.format == ConvFormat.Opus && cover != null) opusMeta(bin, src, cover, work) else null
            var r = run(bin, args(src, tmp, o, cover, meta))
            if (r.first != 0 && (cover != null || meta != null) && !cancelled) { tmp.delete(); r = run(bin, args(src, tmp, o, null, null)) }
            if (cancelled) throw IllegalStateException("cancelled")
            if (r.first != 0 || !tmp.isFile || tmp.length() == 0L) throw IllegalStateException(r.second.ifBlank { "ffmpeg failed (code ${r.first})" })
            if (!tmp.renameTo(target)) throw IllegalStateException("couldn't save the converted file")
        } finally {
            tmp.delete()
            work.deleteRecursively()
        }
        val scan = arrayListOf(target.path)
        var repath: Pair<String, String>? = null
        if (o.replace && src.delete()) { scan += src.path; repath = src.path to target.path }
        return Done(scan, repath, target.path, repath != null)
    }

    /** The song's cover as a JPEG no wider than 1000 px: the embedded picture, else cover/folder/front.jpg|png next to it. */
    private fun extractCover(bin: File, src: File, work: File): File? {
        val out = File(work, "cover.jpg")
        fun tryFrom(input: File): Boolean {
            out.delete()
            val r = run(bin, listOf("-nostdin", "-y", "-v", "error", "-i", input.path, "-map", "0:v:0", "-frames:v", "1",
                "-vf", "scale='min(1000,iw)':-2", "-q:v", "2", out.path))
            return r.first == 0 && out.isFile && out.length() > 0
        }
        if (tryFrom(src)) return out
        val dir = src.parentFile ?: return null
        val names = listOf("cover", "folder", "front", "album", "albumart")
        val img = dir.listFiles { f -> f.isFile && f.extension.lowercase() in setOf("jpg", "jpeg", "png") && f.nameWithoutExtension.lowercase() in names }
            ?.minByOrNull { names.indexOf(it.nameWithoutExtension.lowercase()) }
        return if (img != null && tryFrom(img)) out else null
    }

    /** The source's tags as an ffmpeg metadata file with the cover added as a Vorbis METADATA_BLOCK_PICTURE (how Opus carries covers). */
    private fun opusMeta(bin: File, src: File, cover: File, work: File): File? {
        val meta = File(work, "tags.ffmeta")
        val r = run(bin, listOf("-nostdin", "-y", "-v", "error", "-i", src.path, "-f", "ffmetadata", meta.path))
        if (r.first != 0 || !meta.isFile) return null
        val img = cover.readBytes()
        val mime = "image/jpeg".toByteArray()
        val bo = java.io.ByteArrayOutputStream()
        val d = java.io.DataOutputStream(bo)
        d.writeInt(3); d.writeInt(mime.size); d.write(mime); d.writeInt(0) // front cover, no description
        d.writeInt(0); d.writeInt(0); d.writeInt(0); d.writeInt(0) // width, height, depth, colours: readers work them out
        d.writeInt(img.size); d.write(img)
        val b64 = android.util.Base64.encodeToString(bo.toByteArray(), android.util.Base64.NO_WRAP)
        meta.appendText("\nMETADATA_BLOCK_PICTURE=" + b64.replace("=", "\\=") + "\n")
        return meta
    }

    private fun args(src: File, out: File, o: ConvOptions, cover: File?, meta: File?): List<String> {
        val a = arrayListOf("-nostdin", "-y", "-v", "error", "-i", src.path)
        var next = 1
        val coverIdx = if (cover != null && o.format == ConvFormat.Flac) { a += listOf("-i", cover.path); next++ } else -1
        val metaIdx = if (meta != null) { a += listOf("-i", meta.path); next++ } else -1
        a += listOf("-map", "0:a:0")
        if (coverIdx > 0) a += listOf("-map", "$coverIdx:v:0", "-c:v", "copy", "-disposition:v", "attached_pic")
        a += listOf("-map_metadata", if (metaIdx > 0) "$metaIdx" else "0")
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

    /** Title + artist of a file as the media library now reads them, as a stats key. */
    private fun keyOfFile(path: String): String? {
        val c = app.contentResolver.query(
            android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            arrayOf(android.provider.MediaStore.Audio.Media.TITLE, android.provider.MediaStore.Audio.Media.ARTIST),
            "${android.provider.MediaStore.Audio.Media.DATA} = ?", arrayOf(path), null,
        ) ?: return null
        c.use {
            if (!it.moveToFirst()) return null
            val title = it.getString(0) ?: return null
            val artist = it.getString(1)?.takeUnless { a -> a == "<unknown>" } ?: "Unknown artist"
            return statsKeyOf(title, artist)
        }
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
