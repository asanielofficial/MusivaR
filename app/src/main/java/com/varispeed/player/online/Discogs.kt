package com.varispeed.player.online

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Discogs database API. Needs the user's own personal access token (Discogs > Settings > Developers). */
object Discogs {
    private const val USER_AGENT = "MusivaR/0.15 +https://github.com/asanielofficial/MusivaR"
    private const val GAP_MS = 1100L
    private val gate = Mutex()
    private var lastCall = 0L

    private suspend fun fetch(url: String, token: String): ByteArray? = withContext(Dispatchers.IO) {
        var attempt = 0
        while (true) {
            gate.withLock {
                val wait = lastCall + GAP_MS - System.currentTimeMillis()
                if (wait > 0) delay(wait)
                lastCall = System.currentTimeMillis()
            }
            val conn = URL(url).openConnection() as HttpURLConnection
            try {
                conn.setRequestProperty("User-Agent", USER_AGENT)
                conn.setRequestProperty("Authorization", "Discogs token=$token")
                conn.connectTimeout = 15_000
                conn.readTimeout = 30_000
                conn.instanceFollowRedirects = true
                val code = conn.responseCode
                when {
                    code == 404 -> return@withContext null
                    code == 401 -> throw MusicBrainz.NetworkException("Discogs rejected the token. Check it in Settings > Library.")
                    code == 429 -> {
                        if (++attempt > 3) throw MusicBrainz.NetworkException("Discogs rate limit reached, try again in a minute")
                        delay(8000L)
                    }
                    code !in 200..299 -> throw MusicBrainz.NetworkException("HTTP $code from Discogs")
                    else -> return@withContext conn.inputStream.use { it.readBytes() }
                }
            } catch (e: MusicBrainz.NetworkException) {
                throw e
            } catch (e: java.io.IOException) {
                throw MusicBrainz.NetworkException(e.message ?: "Network error")
            } finally {
                conn.disconnect()
            }
        }
        @Suppress("UNREACHABLE_CODE") null
    }

    private val SUFFIX = Regex("\\s*\\(\\d+\\)$")

    private fun artists(arr: JSONArray?): String {
        if (arr == null) return ""
        val sb = StringBuilder()
        for (i in 0 until arr.length()) {
            val a = arr.getJSONObject(i)
            val name = a.optString("anv").ifBlank { a.optString("name") }.replace(SUFFIX, "")
            sb.append(name)
            val join = a.optString("join").trim()
            if (i < arr.length() - 1) sb.append(if (join.isEmpty() || join == ",") ", " else " $join ")
        }
        return sb.toString()
    }

    private fun parseDuration(d: String): Long {
        val p = d.trim().split(':')
        if (p.size !in 2..3 || p.any { it.toIntOrNull() == null }) return 0L
        return p.fold(0L) { acc, x -> acc * 60 + x.toLong() } * 1000
    }

    suspend fun search(album: String, artist: String?, token: String, bySong: Boolean = false): List<ReleaseHit> {
        var url = "https://api.discogs.com/database/search?type=release&per_page=10&" + (if (bySong) "track=" else "release_title=") + URLEncoder.encode(album.trim(), "UTF-8")
        if (!artist.isNullOrBlank()) url += "&artist=" + URLEncoder.encode(artist.trim(), "UTF-8")
        val body = fetch(url, token) ?: return emptyList()
        val arr = JSONObject(body.toString(Charsets.UTF_8)).optJSONArray("results") ?: return emptyList()
        return List(arr.length()) { i ->
            val r = arr.getJSONObject(i)
            // "Artist - Title"
            val full = r.optString("title")
            val split = full.indexOf(" - ")
            val fmt = r.optJSONArray("format")?.let { f -> List(f.length()) { f.optString(it) }.firstOrNull() }.orEmpty()
            ReleaseHit(
                id = r.get("id").toString(),
                title = if (split >= 0) full.substring(split + 3) else full,
                artist = (if (split >= 0) full.substring(0, split) else "").replace(SUFFIX, ""),
                date = r.optString("year"),
                trackCount = 0,
                score = 0,
                country = r.optString("country"),
                note = fmt,
            )
        }
    }

    suspend fun release(id: String, token: String): ReleaseInfo {
        val body = fetch("https://api.discogs.com/releases/$id", token) ?: throw MusicBrainz.NetworkException("Release not found")
        val r = JSONObject(body.toString(Charsets.UTF_8))
        val tracks = ArrayList<RTrack>()
        val list = r.optJSONArray("tracklist") ?: JSONArray()
        var seq = 0
        val albumArtist = artists(r.optJSONArray("artists"))
        for (i in 0 until list.length()) {
            val t = list.getJSONObject(i)
            val type = t.optString("type_", "track")
            if (type != "track") continue
            seq++
            val pos = t.optString("position").trim()
            var disc = 1
            var number = seq
            Regex("^(\\d+)[-.](\\d+)$").matchEntire(pos)?.let { m ->
                disc = m.groupValues[1].toInt(); number = m.groupValues[2].toInt()
            } ?: pos.toIntOrNull()?.let { number = it }
            val own = artists(t.optJSONArray("artists"))
            tracks.add(RTrack(disc, number, t.optString("title"), own.ifEmpty { albumArtist }, parseDuration(t.optString("duration"))))
        }
        // Vinyl-style positions (A1, B2) restart per side; fall back to playing order when numbers repeat.
        if (tracks.map { it.disc to it.number }.toSet().size != tracks.size) {
            val fixed = tracks.mapIndexed { i, t -> RTrack(1, i + 1, t.title, t.artist, t.lengthMs) }
            tracks.clear(); tracks.addAll(fixed)
        }
        fun names(a: JSONArray?) = if (a == null) emptyList() else List(a.length()) { a.optString(it) }.filter { it.isNotBlank() }
        val genres = (names(r.optJSONArray("styles")) + names(r.optJSONArray("genres"))).distinct()
        val images = r.optJSONArray("images")
        var cover = ""
        if (images != null) {
            for (i in 0 until images.length()) {
                val im = images.getJSONObject(i)
                if (im.optString("type") == "primary") { cover = im.optString("uri"); break }
            }
            if (cover.isEmpty() && images.length() > 0) cover = images.getJSONObject(0).optString("uri")
        }
        val year = r.optInt("year", 0).takeIf { it in 1000..3000 }?.toString() ?: ""
        return ReleaseInfo(id, r.optString("title"), albumArtist, year, genres, tracks, cover)
    }

    suspend fun cover(url: String, token: String): ByteArray? =
        if (url.isBlank()) null else runCatching { fetch(url, token) }.getOrNull()?.takeIf { it.size > 1000 }
}
