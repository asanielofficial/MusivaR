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
class LookupEntry(val url: String, val title: String, val uploader: String, val durationSec: Int)

class Lookup(val title: String, val isPlaylist: Boolean, val entries: List<LookupEntry>)

/** What gets written into the file's tags. */
class Meta(val title: String, val artist: String, val album: String, val track: Int?)

/** Everything that talks to yt-dlp. All functions block; call them off the main thread. */
object Ytdl {
    private var ready = false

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
    fun lookup(ctx: Context, input: String): Lookup {
        ensureInit(ctx)
        val text = input.trim()
        val target = if (looksLikeUrl(text)) text else "ytsearch10:$text"
        val req = YoutubeDLRequest(target)
        req.addOption("--flat-playlist")
        req.addOption("--dump-single-json")
        req.addOption("--no-warnings")
        req.addOption("--skip-download")
        val out = YoutubeDL.getInstance().execute(req, "mdl-lookup", noProgress).out
        val start = out.indexOf('{')
        val end = out.lastIndexOf('}')
        require(start >= 0 && end > start) { "No result" }
        return parseLookup(JSONObject(out.substring(start, end + 1)), text, target.startsWith("ytsearch"))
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
        durationSec = j.optDouble("duration", 0.0).toInt(),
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
    ): Pair<File, String?> {
        ensureInit(ctx)
        val work = File(ctx.cacheDir, "ytdl/$jobId")
        work.deleteRecursively()
        work.mkdirs()
        try {
            val fmt = when (settings.dlFormat) { 1 -> "mp3"; 2 -> "flac"; else -> "opus" }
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
            req.addOption("-o", work.absolutePath + "/audio.%(ext)s")
            val cb: (Float, Long, String) -> Unit = { p, eta, _ ->
                onProgress(p / 100f, if (eta > 0) "$eta s left" else "")
            }
            YoutubeDL.getInstance().execute(req, "mdl-$jobId", cb)

            val audio = work.listFiles()?.firstOrNull { it.name.startsWith("audio.") && it.extension.lowercase() == fmt }
                ?: work.listFiles()?.firstOrNull { it.name.startsWith("audio.") && it.extension.lowercase() in AUDIO_EXT }
                ?: error("yt-dlp produced no audio file")
            val info = work.listFiles()?.firstOrNull { it.name.endsWith(".info.json") }
                ?.let { runCatching { JSONObject(it.readText()) }.getOrNull() }
            val thumb = work.listFiles()?.firstOrNull { it.name.startsWith("audio.") && it.extension.lowercase() in setOf("jpg", "jpeg", "png", "webp") }

            val sep = settings.artistSeparators.firstOrNull() ?: ';'
            val meta = metaFrom(info, fallbackTitle, albumOverride, trackOverride, sep)
            var note: String? = null
            runCatching {
                val edit = TagEdit()
                edit.title = meta.title
                edit.artist = meta.artist
                edit.album = meta.album
                edit.track = meta.track?.toString()
                if (thumb != null && settings.dlCover) edit.art = squareCover(thumb, settings.dlSquare)
                AudioTags.write(audio, edit)
            }.onFailure { note = "Saved, but the tags could not be written (${it.message ?: it.javaClass.simpleName})." }

            val (dir, why) = targetDir(ctx, settings)
            if (why != null) note = listOfNotNull(note, why).joinToString(" ")
            dir.mkdirs()
            val base = clean(if (meta.artist.isNotBlank()) "${meta.artist} - ${meta.title}" else meta.title).ifBlank { "download-$jobId" }
            var dest = File(dir, "$base.${audio.extension}")
            var n = 2
            while (dest.exists()) dest = File(dir, "$base ($n).${audio.extension}").also { n++ }
            audio.copyTo(dest)
            return dest to note
        } finally {
            work.deleteRecursively()
        }
    }

    fun cancel(jobId: Long) {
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
        val channel = runCatching {
            val channelClass = Class.forName("com.yausername.youtubedl_android.YoutubeDL\$UpdateChannel")
            val name = if (nightly) "NIGHTLY" else "STABLE"
            channelClass.getField(name).get(null)
                ?: channelClass.getDeclaredField(name).also { it.isAccessible = true }.get(null)
        }.getOrNull()
        val result = runCatching {
            val m2 = methods.firstOrNull { it.parameterTypes.size == 2 }
            if (m2 != null && channel != null) m2.invoke(yt, ctx.applicationContext, channel)
            else methods.first { it.parameterTypes.size == 1 }.invoke(yt, ctx.applicationContext)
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

    private val AUDIO_EXT = setOf("opus", "mp3", "flac", "ogg", "m4a", "webm", "wav", "aac")
}
