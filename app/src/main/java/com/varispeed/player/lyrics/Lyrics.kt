package com.varispeed.player.lyrics

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

/** One line of lyrics. [timeMs] is -1 for lyrics without timing. */
class LrcLine(val timeMs: Long, val text: String)

class Lyrics(val lines: List<LrcLine>, val synced: Boolean, val raw: String)

/** Parses LRC text ("[01:23.45]line", several stamps per line allowed) or plain text. */
fun parseLyrics(raw: String): Lyrics? {
    val stamp = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    var offset = 0L
    val timed = ArrayList<LrcLine>()
    val plain = ArrayList<LrcLine>()
    for (line in raw.lines()) {
        val t = line.trim()
        if (t.isEmpty()) { plain.add(LrcLine(-1, "")); continue }
        val off = Regex("""^\[offset:\s*(-?\d+)]""", RegexOption.IGNORE_CASE).find(t)
        if (off != null) { offset = off.groupValues[1].toLong(); continue }
        if (Regex("""^\[[a-zA-Z]+:.*]$""").matches(t)) continue // [ar:], [ti:], [al:] and so on
        val stamps = stamp.findAll(t).toList()
        val text = stamp.replace(t, "").trim()
        if (stamps.isEmpty()) { plain.add(LrcLine(-1, t)); continue }
        for (m in stamps) {
            val min = m.groupValues[1].toLong()
            val sec = m.groupValues[2].toLong()
            val frac = m.groupValues[3]
            val ms = if (frac.isEmpty()) 0L else (frac.padEnd(3, '0').take(3)).toLong()
            timed.add(LrcLine(min * 60_000 + sec * 1000 + ms, text))
        }
    }
    if (timed.isNotEmpty()) {
        return Lyrics(timed.map { LrcLine((it.timeMs - offset).coerceAtLeast(0), it.text) }.sortedBy { it.timeMs }, true, raw)
    }
    val lines = plain.dropWhile { it.text.isEmpty() }.dropLastWhile { it.text.isEmpty() }
    return if (lines.isEmpty()) null else Lyrics(lines, false, raw)
}

/**
 * Lyrics live next to the song as "Song.lrc" when that folder can be written, otherwise in the app's own storage.
 * They can be downloaded from LRCLIB (lrclib.net), a free community lyrics database that needs no account.
 */
object LyricsStore {
    private fun sidecar(path: String) = File(path.substringBeforeLast('.', path) + ".lrc")

    private fun own(ctx: Context, path: String): File {
        val h = MessageDigest.getInstance("SHA-1").digest(path.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(File(ctx.filesDir, "lyrics").also { it.mkdirs() }, "$h.lrc")
    }

    /** Blocking file reads. */
    fun load(ctx: Context, path: String): Lyrics? {
        val candidates = listOf(sidecar(path), File(path.substringBeforeLast('.', path) + ".txt"), own(ctx, path))
        for (f in candidates) {
            val text = runCatching { if (f.isFile) f.readText() else null }.getOrNull() ?: continue
            parseLyrics(text)?.let { return it }
        }
        return null
    }

    fun save(ctx: Context, path: String, text: String) {
        val side = sidecar(path)
        val ok = runCatching { side.writeText(text); true }.getOrDefault(false)
        if (ok) own(ctx, path).delete() else own(ctx, path).writeText(text)
    }

    fun delete(ctx: Context, path: String) {
        runCatching { sidecar(path).delete() }
        own(ctx, path).delete()
    }

    private const val UA = "MusivaR (https://github.com/asanielofficial/MusivaR)"

    private fun get(url: String): String? {
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = 15000
            c.readTimeout = 20000
            c.setRequestProperty("User-Agent", UA)
            if (c.responseCode == 404) null
            else if (c.responseCode !in 200..299) throw java.io.IOException("HTTP ${c.responseCode}")
            else c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun pick(o: JSONObject): String? =
        o.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" } ?: o.optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" }

    /** Looks the song up on LRCLIB. Returns LRC text (timed if available, else plain), or null if not found. Blocking; may throw on network errors. */
    fun download(title: String, artist: String, album: String, durationSec: Int): String? {
        val firstArtist = artist.split(';', '/', ',').firstOrNull()?.trim().orEmpty().ifBlank { artist }
        var q = "track_name=${enc(title)}&artist_name=${enc(firstArtist)}"
        if (album.isNotBlank()) q += "&album_name=${enc(album)}"
        if (durationSec > 0) q += "&duration=$durationSec"
        get("https://lrclib.net/api/get?$q")?.let { runCatching { JSONObject(it) }.getOrNull()?.let { o -> pick(o)?.let { return it } } }
        // No exact match: search and take the closest length, preferring timed lyrics.
        val body = get("https://lrclib.net/api/search?track_name=${enc(title)}&artist_name=${enc(firstArtist)}") ?: return null
        val arr = runCatching { JSONArray(body) }.getOrNull() ?: return null
        var best: JSONObject? = null
        var bestScore = Double.MAX_VALUE
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (pick(o) == null) continue
            val d = if (durationSec > 0 && o.has("duration")) Math.abs(o.optDouble("duration") - durationSec) else 5.0
            if (d > 8.0 && durationSec > 0) continue
            val synced = o.optString("syncedLyrics").let { it.isNotBlank() && it != "null" }
            val score = d + if (synced) 0.0 else 3.0
            if (score < bestScore) { best = o; bestScore = score }
        }
        return best?.let { pick(it) }
    }

    /** One possible lyrics match from a lyrics service. [load] fetches the text (blocking). */
    class Candidate(val source: String, val title: String, val artist: String, val durationSec: Int, val synced: Boolean, val load: () -> String?)

    /** All matches from LRCLIB and KuGou for the chooser. Blocking; a source that fails is skipped. */
    fun candidates(title: String, artist: String, durationSec: Int): List<Candidate> {
        val firstArtist = artist.split(';', '/', ',').firstOrNull()?.trim().orEmpty().ifBlank { artist }
        val out = ArrayList<Candidate>()
        runCatching {
            val body = get("https://lrclib.net/api/search?track_name=${enc(title)}&artist_name=${enc(firstArtist)}")
            val arr = JSONArray(body ?: "[]")
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val text = pick(o) ?: continue
                val synced = o.optString("syncedLyrics").let { it.isNotBlank() && it != "null" }
                out.add(Candidate("LRCLIB", o.optString("trackName"), o.optString("artistName"), o.optDouble("duration", 0.0).toInt(), synced) { text })
            }
        }
        runCatching {
            val kw = enc("$firstArtist - $title".trim(' ', '-'))
            val body = get("https://lyrics.kugou.com/search?ver=1&man=yes&client=pc&keyword=$kw&duration=${durationSec * 1000}&hash=") ?: return@runCatching
            val arr = JSONObject(body).optJSONArray("candidates") ?: return@runCatching
            for (i in 0 until minOf(arr.length(), 8)) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id"); val key = o.optString("accesskey")
                if (id.isEmpty() || key.isEmpty()) continue
                out.add(Candidate("KuGou", o.optString("song"), o.optString("singer"), o.optInt("duration") / 1000, true) {
                    val r = get("https://lyrics.kugou.com/download?ver=1&client=pc&id=$id&accesskey=$key&fmt=lrc&charset=utf8")
                    val c = r?.let { JSONObject(it).optString("content") }.orEmpty()
                    if (c.isBlank()) null else String(android.util.Base64.decode(c, android.util.Base64.DEFAULT), Charsets.UTF_8).removePrefix("\uFEFF")
                })
            }
        }
        return out.sortedWith(compareByDescending<Candidate> { it.synced }.thenBy { if (durationSec > 0 && it.durationSec > 0) Math.abs(it.durationSec - durationSec) else 99 })
    }
}
