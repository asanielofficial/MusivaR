package com.varispeed.player.ytdl

import android.content.Context
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONObject
import java.net.URLEncoder

/** Finds the YouTube (Music) upload that best matches a Spotify track, the way spotDL does: by title, artist and length. */
object SpotifyMatch {
    private val BAD = listOf("live", "remix", "cover", "karaoke", "instrumental", "sped up", "slowed", "reverb", "8d", "nightcore", "acoustic", "lyrics video")

    private fun norm(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
    private fun words(s: String) = norm(s).split(' ').filter { it.isNotEmpty() }

    /** Higher is better; below roughly 40 is unlikely to be the right song. */
    internal fun score(sp: SpTrack, e: LookupEntry): Double {
        val full = " " + norm(e.title + " " + e.uploader) + " "
        val titleWords = words(sp.title.replace(Regex("\\(.*?\\)|\\[.*?\\]"), " ")).ifEmpty { words(sp.title) }
        var s = 0.0
        if (titleWords.isNotEmpty()) s += 50.0 * titleWords.count { full.contains(" $it ") } / titleWords.size
        val artist = sp.artists.firstOrNull()?.let { words(it) }.orEmpty()
        if (artist.isNotEmpty()) s += 20.0 * artist.count { full.contains(" $it ") } / artist.size
        if (sp.durationSec > 0 && e.durationSec > 0) {
            val d = Math.abs(sp.durationSec - e.durationSec)
            s += when {
                d <= 2 -> 30.0
                d <= 5 -> 22.0
                d <= 10 -> 8.0
                else -> -minOf(d, 60) / 2.0
            }
        }
        if (e.uploader.endsWith("- Topic", true)) s += 8.0
        val eNorm = " " + norm(e.title) + " "
        val sNorm = " " + norm(sp.title) + " "
        for (b in BAD) if (eNorm.contains(" $b ") && !sNorm.contains(" $b ")) s -= 25.0
        return s
    }

    private fun search(ctx: Context, target: String, jobId: Long): List<LookupEntry> {
        val req = YoutubeDLRequest(target)
        req.addOption("--flat-playlist")
        req.addOption("--dump-single-json")
        req.addOption("--no-warnings")
        req.addOption("--skip-download")
        req.addOption("--playlist-end", "10")
        val out = Ytdl.withRetry(ctx, jobId) { YoutubeDL.getInstance().execute(req, "mdl-$jobId") { _, _, _ -> }.out }
        val a = out.indexOf('{')
        val b = out.lastIndexOf('}')
        if (a < 0 || b <= a) return emptyList()
        return Ytdl.parseLookup(JSONObject(out.substring(a, b + 1)), "", true).entries
    }

    /** The best few YouTube candidates for a track, best first, so the user can pick one by hand. Blocking. */
    fun candidates(ctx: Context, sp: SpTrack, jobId: Long): List<LookupEntry> {
        val q = (sp.artists.firstOrNull().orEmpty() + " " + sp.title).trim()
        val targets = listOf(
            "https://music.youtube.com/search?q=" + URLEncoder.encode(q, "UTF-8"),
            "ytsearch10:$q",
        )
        val all = LinkedHashMap<String, LookupEntry>()
        var failure: Throwable? = null
        for (t in targets) {
            runCatching { search(ctx, t, jobId) }.onSuccess { l -> l.forEach { all.putIfAbsent(it.url, it) } }.onFailure { failure = it }
        }
        if (all.isEmpty()) throw failure ?: IllegalStateException("No results")
        return all.values.sortedByDescending { score(sp, it) }.take(10)
    }

    /** Returns the YouTube URL and, when the match is doubtful, a note for the user. Blocking. */
    fun find(ctx: Context, sp: SpTrack, jobId: Long): Pair<String, String?> {
        val q = (sp.artists.firstOrNull().orEmpty() + " " + sp.title).trim()
        val targets = listOf(
            "https://music.youtube.com/search?q=" + URLEncoder.encode(q, "UTF-8"),
            "ytsearch8:$q",
        )
        var best: Pair<LookupEntry, Double>? = null
        for (t in targets) {
            val list = runCatching { search(ctx, t, jobId) }.getOrElse { if (best == null && t == targets.last()) throw it else emptyList() }
            for (e in list) {
                val s = score(sp, e)
                if (best == null || s > best!!.second) best = e to s
            }
            val b = best
            if (b != null && b.second >= 70) break // clearly right; skip the second search
        }
        val (entry, s) = best ?: error("No match found on YouTube for \"${sp.title}\".")
        if (s < 30) error("No convincing match on YouTube for \"${sp.artists.firstOrNull().orEmpty()} - ${sp.title}\" (best guess: ${entry.title}).")
        val note = if (s < 55) "Closest match was \"${entry.title}\" (${entry.uploader}); check that it is the right version." else null
        return entry.url to note
    }
}
