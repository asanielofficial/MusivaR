package com.varispeed.player.ytdl

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Environment
import com.varispeed.player.data.AppSettings
import com.varispeed.player.tags.AudioTags
import com.varispeed.player.tags.TagEdit
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File

/** One result of a lookup: a video or track that can be downloaded. */
class LookupEntry(
    val url: String, val title: String, val uploader: String, val durationSec: Int,
    /** View count, or -1 when the site doesn't say. */
    val views: Long = -1L,
    /** Set for entries that came from a Spotify link; the audio is found on YouTube when downloading. */
    val sp: SpTrack? = null,
    /** Cover image address when the site gave one. */
    val thumb: String = "",
)

/** Where a plain search phrase is sent. */
enum class SearchSource(val label: String) { YouTube("YouTube"), YouTubeMusic("YT Music"), SoundCloud("SoundCloud"), Bandcamp("Bandcamp") }

class Lookup(val title: String, val isPlaylist: Boolean, val entries: List<LookupEntry>, val spotify: Boolean = false, val note: String? = null)

/** What gets written into the file's tags. */
class Meta(val title: String, val artist: String, val album: String, val track: Int?)

/** Everything that talks to yt-dlp. All functions block; call them off the main thread. */
object Ytdl {
    private var ready = false

    /** Which yt-dlp channel automatic updates use. Set from the settings before each call. */
    @Volatile var nightly = false

    @Volatile private var updatedThisRun = false
    private const val STALE_MS = 3L * 24 * 3600 * 1000

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("ytdl", Context.MODE_PRIVATE)

    /** Sites change often and an old yt-dlp is the usual cause of failures, so refresh it every few days. */
    private fun updateIfStale(ctx: Context) {
        val last = prefs(ctx).getLong("lastUpdate", 0L)
        if (System.currentTimeMillis() - last < STALE_MS) return
        runUpdate(ctx)
    }

    private fun runUpdate(ctx: Context): String {
        updatedThisRun = true
        val msg = runCatching { update(ctx, nightly) }.getOrElse { "Update failed: ${it.message}" }
        if (!msg.startsWith("Update failed") && !msg.startsWith("This library")) {
            prefs(ctx).edit().putLong("lastUpdate", System.currentTimeMillis()).apply()
        }
        return msg
    }

    /** Runs [block]; if it fails and yt-dlp has not been updated yet this run, updates it once and tries again. */
    internal fun <T> withUpdateRetry(ctx: Context, cancelled: () -> Boolean = { false }, block: () -> T): T {
        ensureInit(ctx)
        if (!updatedThisRun) updateIfStale(ctx)
        return try {
            block()
        } catch (e: Exception) {
            if (updatedThisRun || cancelled() || e is InterruptedException) throw e
            runUpdate(ctx)
            block()
        }
    }

    internal fun <T> withRetry(ctx: Context, jobId: Long, block: () -> T): T = withUpdateRetry(ctx, { jobId in cancelledJobs }, block)

    /** The most useful lines of a yt-dlp failure: its "ERROR:" lines, else the last lines. */
    fun explain(e: Throwable): String {
        val text = generateSequence(e) { it.cause }.mapNotNull { it.message }.joinToString("\n")
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val errors = lines.filter { it.startsWith("ERROR", true) }
        return (errors.ifEmpty { lines.takeLast(3) }).joinToString("\n").take(700)
    }

    @Synchronized
    fun ensureInit(ctx: Context) {
        if (ready) return
        YoutubeDL.getInstance().init(ctx.applicationContext)
        FFmpeg.getInstance().init(ctx.applicationContext)
        ready = true
    }

    private val noProgress: (Float, Long, String) -> Unit = { _, _, _ -> }

    fun looksLikeUrl(s: String) = s.contains("://") || s.startsWith("www.")

    /** Lists what a URL (video, playlist, album) or a search phrase would download, without downloading it. */
    fun lookup(ctx: Context, input: String, source: SearchSource = SearchSource.YouTube, count: Int = 10, newestFirst: Boolean = false, bandcampKind: String = "t"): Lookup {
        val text = input.trim()
        val isUrl = looksLikeUrl(text)
        if (!isUrl && source == SearchSource.Bandcamp) return Bandcamp.search(text, count, bandcampKind)
        val target = when {
            isUrl -> text
            source == SearchSource.SoundCloud -> "scsearch$count:$text"
            source == SearchSource.YouTubeMusic -> "https://music.youtube.com/search?q=" + java.net.URLEncoder.encode(text, "UTF-8")
            newestFirst -> "ytsearchdate$count:$text"
            else -> "ytsearch$count:$text"
        }
        val req = YoutubeDLRequest(target)
        if (!isUrl || text.contains("music.youtube.com/search")) req.addOption("--playlist-end", count.toString())
        req.addOption("--flat-playlist")
        req.addOption("--dump-single-json")
        req.addOption("--no-warnings")
        req.addOption("--skip-download")
        val out = withUpdateRetry(ctx) { YoutubeDL.getInstance().execute(req, "mdl-lookup", noProgress).out }
        val start = out.indexOf('{')
        val end = out.lastIndexOf('}')
        require(start >= 0 && end > start) { "No result" }
        return parseLookup(JSONObject(out.substring(start, end + 1)), text, !isUrl)
    }

    fun parseLookup(j: JSONObject, input: String, isSearch: Boolean): Lookup {
        val entries = j.optJSONArray("entries")
        if (entries == null) {
            val url = j.optString("webpage_url").ifBlank { input }
            return Lookup(j.optString("title"), false, listOf(entryOf(j, url)))
        }
        val list = ArrayList<LookupEntry>()
        for (i in 0 until entries.length()) {
            val e = entries.optJSONObject(i) ?: continue
            val url = e.optString("url").ifBlank { e.optString("webpage_url") }
                .ifBlank { if (e.optString("id").isNotBlank()) "https://www.youtube.com/watch?v=" + e.optString("id") else "" }
            if (url.isBlank()) continue
            list.add(entryOf(e, url))
        }
        return Lookup(j.optString("title"), !isSearch, list)
    }

    private fun entryOf(j: JSONObject, url: String) = LookupEntry(
        url = url,
        title = j.optString("title").ifBlank { url },
        uploader = j.optString("uploader").ifBlank { j.optString("channel") },
        durationSec = j.optDouble("duration", 0.0).let { if (it.isNaN()) 0 else it.toInt() },
        views = if (j.has("view_count") && !j.isNull("view_count")) j.optLong("view_count", -1L) else -1L,
        thumb = j.optString("thumbnail").ifBlank { j.optJSONArray("thumbnails")?.let { a -> a.optJSONObject(a.length() - 1)?.optString("url") }.orEmpty() },
    )

    fun canUseSharedStorage() = android.os.Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager()

    /** Folder finished downloads go to, or null (with a reason in [why]) if the shared Music folder can't be used. */
    fun targetDir(ctx: Context, settings: AppSettings): Pair<File, String?> {
        val custom = settings.dlDir.trim()
        val all = canUseSharedStorage()
        if (custom.isNotEmpty() && all) return File(custom) to null
        if (all) return File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "MusivaR") to null
        val own = ctx.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: ctx.filesDir
        return own to "No all-files access, so this went to the app's own Music folder. Grant it in Settings → Downloads to save in your Music folder."
    }

    private fun clean(s: String) = s.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), "_").trim().trim('.').take(120)

    /** Reads yt-dlp's info file and decides title, artist, album and track number. */
    fun metaFrom(info: JSONObject?, fallbackTitle: String, albumOverride: String?, trackOverride: Int?, separator: Char): Meta {
        val i = info ?: JSONObject()
        var title = i.optString("track").ifBlank { i.optString("title") }.ifBlank { fallbackTitle }
        var artist = ""
        val artists = i.optJSONArray("artists")
        if (artists != null && artists.length() > 0) {
            artist = List(artists.length()) { artists.optString(it) }.filter { it.isNotBlank() }.joinToString("$separator ")
        }
        if (artist.isBlank()) artist = i.optString("artist")
        if (artist.isBlank() && i.optString("track").isBlank()) {
            // A plain video title like "Artist - Song": split it.
            val idx = title.indexOf(" - ")
            if (idx > 0) {
                artist = title.substring(0, idx).trim()
                title = title.substring(idx + 3).trim()
            }
        }
        if (artist.isBlank()) artist = i.optString("uploader").ifBlank { i.optString("channel") }.removeSuffix(" - Topic").trim()
        val album = albumOverride ?: i.optString("album")
        val track = trackOverride ?: i.optInt("track_number", 0).takeIf { it > 0 }
        return Meta(title.trim(), artist.trim(), album.trim(), track)
    }

    /** Center square, at most 1000 px, as JPEG bytes. */
    private fun squareCover(file: File, crop: Boolean): ByteArray? {
        if (!crop) return runCatching { file.readBytes() }.getOrNull()
        val bmp = BitmapFactory.decodeFile(file.absolutePath) ?: return null
        val side = minOf(bmp.width, bmp.height)
        var sq = Bitmap.createBitmap(bmp, (bmp.width - side) / 2, (bmp.height - side) / 2, side, side)
        if (side > 1000) sq = Bitmap.createScaledBitmap(sq, 1000, 1000, true)
        val out = ByteArrayOutputStream()
        sq.compress(Bitmap.CompressFormat.JPEG, 90, out)
        return out.toByteArray()
    }

    /**
     * Downloads one item, tags it, moves it into the library folder and returns the final file plus a note
     * (for example when tags could not be written). Throws when yt-dlp fails.
     */
    fun download(
        ctx: Context,
        settings: AppSettings,
        url: String,
        fallbackTitle: String,
        jobId: Long,
        albumOverride: String?,
        trackOverride: Int?,
        onProgress: (Float, String) -> Unit,
        sp: SpTrack? = null,
    ): Pair<File, String?> {
        val work = File(ctx.cacheDir, "ytdl/$jobId")
        work.deleteRecursively()
        work.mkdirs()
        cancelledJobs.remove(jobId)
        try {
            val fmt = when (settings.dlFormat) { 1 -> "mp3"; 2 -> "flac"; else -> "opus" }
            fun request(clients: String?): YoutubeDLRequest {
                val req = YoutubeDLRequest(url)
                req.addOption("--no-playlist")
                req.addOption("-f", "bestaudio/best")
                req.addOption("-x")
                req.addOption("--audio-format", fmt)
                if (fmt == "mp3") req.addOption("--audio-quality", when (settings.dlMp3Quality) { 1 -> "192K"; 2 -> "128K"; else -> "0" })
                req.addOption("--write-info-json")
                if (settings.dlCover) {
                    req.addOption("--write-thumbnail")
                    req.addOption("--convert-thumbnails", "jpg")
                }
                req.addOption("--no-mtime")
                req.addOption("--no-warnings")
                req.addOption("--retries", "5")
                req.addOption("--fragment-retries", "5")
                if (clients != null) req.addOption("--extractor-args", "youtube:player_client=$clients")
                req.addOption("-o", work.absolutePath + "/audio.%(ext)s")
                return req
            }
            val cb: (Float, Long, String) -> Unit = { p, eta, _ ->
                onProgress(p / 100f, if (eta > 0) "$eta s left" else "")
            }
            fun haveAudio() = work.listFiles()?.any { it.name.startsWith("audio.") && it.extension.lowercase() in AUDIO_EXT && !it.name.endsWith(".part") } == true
            // YouTube answers "403 Forbidden" for stream URLs from clients it wants a proof-of-origin token from.
            // When that happens, try other player clients in turn.
            var failure: Exception? = null
            for ((n, clients) in listOf(null, "tv,android_vr", "ios", "mweb,web_embedded").withIndex()) {
                if (n > 0) {
                    work.listFiles()?.forEach { it.deleteRecursively() }
                    onProgress(0f, "Retrying with another method…")
                }
                try {
                    withUpdateRetry(ctx, { jobId in cancelledJobs }) { YoutubeDL.getInstance().execute(request(clients), "mdl-$jobId", cb) }
                    failure = null
                    break
                } catch (e: Exception) {
                    // A failed extra (thumbnail conversion, info file) makes yt-dlp exit with an error even though the audio
                    // arrived. Carry on when the audio file is there.
                    if (haveAudio()) { failure = null; break }
                    failure = e
                    val text = generateSequence(e as Throwable) { it.cause }.mapNotNull { it.message }.joinToString(" ")
                    val forbidden = text.contains("403") || text.contains("Forbidden", true) || text.contains("po token", true)
                    if (jobId in cancelledJobs || !forbidden) break
                }
            }
            failure?.let { throw it }

            val audio = work.listFiles()?.firstOrNull { it.name.startsWith("audio.") && it.extension.lowercase() == fmt }
                ?: work.listFiles()?.firstOrNull { it.name.startsWith("audio.") && it.extension.lowercase() in AUDIO_EXT }
                ?: error("yt-dlp produced no audio file")
            val info = work.listFiles()?.firstOrNull { it.name.endsWith(".info.json") }
                ?.let { runCatching { JSONObject(it.readText()) }.getOrNull() }
            val thumb = work.listFiles()?.firstOrNull { it.name.startsWith("audio.") && it.extension.lowercase() in setOf("jpg", "jpeg", "png", "webp") }

            val sep = settings.artistSeparators.firstOrNull() ?: ';'
            val ytMeta = metaFrom(info, fallbackTitle, albumOverride, trackOverride, sep)
            val meta = if (sp == null) ytMeta else Meta(
                sp.title.ifBlank { ytMeta.title },
                sp.artists.joinToString("$sep ").ifBlank { ytMeta.artist },
                sp.album.ifBlank { ytMeta.album },
                sp.trackNo.takeIf { it > 0 } ?: ytMeta.track,
            )
            var note: String? = null
            runCatching {
                val edit = TagEdit()
                edit.title = meta.title
                edit.artist = meta.artist
                edit.album = meta.album
                edit.track = meta.track?.toString()
                if (sp != null) {
                    if (sp.albumArtist.isNotBlank()) edit.albumArtist = sp.albumArtist
                    if (sp.year.isNotBlank()) edit.year = sp.year
                    if (sp.discNo > 0) edit.disc = sp.discNo.toString()
                }
                if (settings.dlCover) {
                    // Spotify's own cover is the album's real art; the YouTube thumbnail is the fallback.
                    val spArt = if (sp != null && sp.coverUrl.isNotBlank()) Spotify.fetchBytes(sp.coverUrl) else null
                    edit.art = spArt ?: thumb?.let { squareCover(it, settings.dlSquare) }
                }
                AudioTags.write(audio, edit)
            }.onFailure { note = "Saved, but the tags could not be written (${it.message ?: it.javaClass.simpleName})." }

            val (root, why) = targetDir(ctx, settings)
            if (why != null) note = listOfNotNull(note, why).joinToString(" ")
            var dir = root
            var organized = false
            if (settings.dlOrganize) {
                // Artist/Album/Song, Artist/Song, or (no artist) straight into the folder. The album artist keeps compilations together.
                val who = (sp?.albumArtist?.takeIf { it.isNotBlank() } ?: meta.artist).split(sep).firstOrNull().orEmpty()
                val artistDir = clean(who)
                if (artistDir.isNotBlank()) {
                    dir = File(dir, artistDir)
                    organized = true
                    val albumDir = clean(meta.album)
                    if (albumDir.isNotBlank()) dir = File(dir, albumDir)
                }
            }
            dir.mkdirs()
            val base = clean(
                when {
                    organized && meta.album.isNotBlank() && (meta.track ?: 0) > 0 -> "%02d %s".format(meta.track, meta.title)
                    organized -> meta.title
                    meta.artist.isNotBlank() -> "${meta.artist} - ${meta.title}"
                    else -> meta.title
                },
            ).ifBlank { "download-$jobId" }
            var dest = File(dir, "$base.${audio.extension}")
            var n = 2
            while (dest.exists()) dest = File(dir, "$base ($n).${audio.extension}").also { n++ }
            audio.copyTo(dest)
            return dest to note
        } finally {
            work.deleteRecursively()
        }
    }

    private val cancelledJobs = java.util.Collections.synchronizedSet(HashSet<Long>())

    fun clearCancel(jobId: Long) { cancelledJobs.remove(jobId) }

    fun cancel(jobId: Long) {
        cancelledJobs.add(jobId)
        runCatching { YoutubeDL.getInstance().destroyProcessById("mdl-$jobId") }
    }

    /**
     * Updates the bundled yt-dlp. Done by reflection so a different library version (with or without an update-channel
     * argument) still builds. Returns a message for the user.
     */
    fun update(ctx: Context, nightly: Boolean): String {
        ensureInit(ctx)
        val yt = YoutubeDL.getInstance()
        val methods = yt.javaClass.methods.filter { it.name == "updateYoutubeDL" }
        if (methods.isEmpty()) return "This library version has no update function."
        val m2 = methods.firstOrNull { it.parameterTypes.size == 2 }
        val result = runCatching {
            if (m2 != null) {
                val type = m2.parameterTypes[1]
                val channel = findChannel(type, nightly)
                    ?: error("no ${if (nightly) "nightly" else "stable"} channel in ${type.name}: " + channelNames(type))
                m2.invoke(yt, ctx.applicationContext, channel)
            } else {
                val m1 = methods.firstOrNull { it.parameterTypes.size == 1 } ?: error("unknown updateYoutubeDL signature")
                m1.invoke(yt, ctx.applicationContext)
            }
        }
        val e = result.exceptionOrNull()
        if (e != null) return "Update failed: " + (e.cause?.message ?: e.message ?: e.javaClass.simpleName)
        val r = result.getOrNull()?.toString().orEmpty()
        return when {
            r.contains("ALREADY", ignoreCase = true) -> "yt-dlp is already up to date."
            r.contains("DONE", ignoreCase = true) -> "yt-dlp updated."
            else -> "Update finished."
        }
    }

    /** Every way a Kotlin enum/sealed class/object can expose a named constant, as (name, value). */
    private fun channelValues(type: Class<*>): List<Pair<String, Any>> {
        val out = ArrayList<Pair<String, Any>>()
        type.enumConstants?.forEach { out.add((it as Enum<*>).name to it) }
        for (f in type.fields + type.declaredFields) {
            if (!java.lang.reflect.Modifier.isStatic(f.modifiers)) continue
            runCatching { f.isAccessible = true; f.get(null) }.getOrNull()?.let { if (type.isInstance(it)) out.add(f.name to it) }
        }
        for (c in type.declaredClasses + type.classes) {
            val inst = runCatching { c.getField("INSTANCE").get(null) }.getOrNull() ?: continue
            if (type.isInstance(inst)) out.add(c.simpleName to inst)
        }
        val companion = runCatching { type.getField("Companion").get(null) }.getOrNull()
        if (companion != null) {
            for (m in companion.javaClass.methods) {
                if (m.parameterTypes.isNotEmpty() || !m.name.startsWith("get") || !type.isAssignableFrom(m.returnType)) continue
                runCatching { m.invoke(companion) }.getOrNull()?.let { out.add(m.name.removePrefix("get") to it) }
            }
        }
        return out
    }

    private fun channelNames(type: Class<*>) = channelValues(type).joinToString { it.first }

    private fun findChannel(type: Class<*>, nightly: Boolean): Any? {
        val want = if (nightly) "NIGHTLY" else "STABLE"
        return channelValues(type).firstOrNull { it.first.trim('_').equals(want, ignoreCase = true) }?.second
    }

    private val AUDIO_EXT = setOf("opus", "mp3", "flac", "ogg", "m4a", "webm", "wav", "aac")
}
