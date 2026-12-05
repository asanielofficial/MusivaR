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

/** A release found by a search. */
class ReleaseHit(
    val id: String, val title: String, val artist: String, val date: String,
    val trackCount: Int, val score: Int, val country: String, val note: String,
)

class RTrack(val disc: Int, val number: Int, val title: String, val artist: String, val lengthMs: Long)

class ReleaseInfo(
    val id: String, val title: String, val albumArtist: String, val year: String,
    val genres: List<String>, val tracks: List<RTrack>,
    /** Direct image link when the source provides one (Discogs); MusicBrainz uses the Cover Art Archive by id. */
    val coverUrl: String = "",
)

/**
 * MusicBrainz web service (https://musicbrainz.org/doc/MusicBrainz_API) and the Cover Art Archive.
 * No account or key is needed, but MusicBrainz asks for a descriptive User-Agent and at most one request per second,
 * so every call to it waits its turn.
 */
object MusicBrainz {
    private const val USER_AGENT = "MusivaR/0.14 ( https://github.com/asanielofficial/MusivaR )"
    private const val GAP_MS = 1100L
    private val gate = Mutex()
    private var lastCall = 0L

    class NetworkException(message: String) : Exception(message)

    private suspend fun fetch(url: String, throttle: Boolean): ByteArray? = withContext(Dispatchers.IO) {
        var attempt = 0
        while (true) {
            if (throttle) {
                gate.withLock {
                    val wait = lastCall + GAP_MS - System.currentTimeMillis()
                    if (wait > 0) delay(wait)
                    lastCall = System.currentTimeMillis()
                }
            }
            val conn = URL(url).openConnection() as HttpURLConnection
            try {
                conn.setRequestProperty("User-Agent", USER_AGENT)
                conn.setRequestProperty("Accept", "application/json")
                conn.connectTimeout = 15_000
                conn.readTimeout = 30_000
                conn.instanceFollowRedirects = true
                val code = conn.responseCode
                when {
                    code == 404 -> return@withContext null
                    code == 503 || code == 429 -> {
                        if (++attempt > 3) throw NetworkException("MusicBrainz is busy (HTTP $code), try again in a moment")
                        delay(2500L * attempt)
                    }
                    code !in 200..299 -> throw NetworkException("HTTP $code from ${URL(url).host}")
                    else -> {
                        val len = conn.contentLengthLong
                        if (len > 16_000_000) throw NetworkException("Response too large")
                        return@withContext conn.inputStream.use { it.readBytes() }
                    }
                }
            } catch (e: NetworkException) {
                throw e
            } catch (e: java.io.IOException) {
                throw NetworkException(e.message ?: "Network error")
            } finally {
                conn.disconnect()
            }
        }
        @Suppress("UNREACHABLE_CODE") null
    }

    private fun credit(arr: JSONArray?): String {
        if (arr == null) return ""
        val sb = StringBuilder()
        for (i in 0 until arr.length()) {
            val c = arr.getJSONObject(i)
            sb.append(c.optString("name").ifEmpty { c.optJSONObject("artist")?.optString("name").orEmpty() })
            sb.append(c.optString("joinphrase"))
        }
        return sb.toString()
    }

    private fun quote(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    suspend fun search(album: String, artist: String?): List<ReleaseHit> {
        var q = "release:" + quote(album.trim())
        if (!artist.isNullOrBlank()) q += " AND artist:" + quote(artist.trim())
        val url = "https://musicbrainz.org/ws/2/release/?query=" + URLEncoder.encode(q, "UTF-8") + "&fmt=json&limit=8"
        val body = fetch(url, true) ?: return emptyList()
        val arr = JSONObject(String(body)).optJSONArray("releases") ?: return emptyList()
        return List(arr.length()) { i ->
            val r = arr.getJSONObject(i)
            ReleaseHit(
                id = r.getString("id"),
                title = r.optString("title"),
                artist = credit(r.optJSONArray("artist-credit")),
                date = r.optString("date"),
                trackCount = r.optInt("track-count", 0),
                score = r.optInt("score", 0),
                country = r.optString("country"),
                note = r.optString("disambiguation"),
            )
        }
    }

    /** Releases that contain a recording with this title (and artist): for matching a single song that has no usable album tag. */
    suspend fun searchSong(title: String, artist: String?): List<ReleaseHit> {
        var q = "recording:" + quote(title.trim())
        if (!artist.isNullOrBlank()) q += " AND artist:" + quote(artist.trim())
        val url = "https://musicbrainz.org/ws/2/recording/?query=" + URLEncoder.encode(q, "UTF-8") + "&fmt=json&limit=8"
        val body = fetch(url, true) ?: return emptyList()
        val recs = JSONObject(String(body)).optJSONArray("recordings") ?: return emptyList()
        val seen = HashSet<String>()
        val out = ArrayList<Pair<Boolean, ReleaseHit>>()
        for (i in 0 until recs.length()) {
            val rec = recs.getJSONObject(i)
            val who = credit(rec.optJSONArray("artist-credit"))
            val rels = rec.optJSONArray("releases") ?: continue
            for (j in 0 until rels.length()) {
                val r = rels.getJSONObject(j)
                val id = r.optString("id")
                if (id.isEmpty() || !seen.add(id)) continue
                out.add(
                    (r.optString("status") == "Official") to ReleaseHit(
                        id = id, title = r.optString("title"), artist = who, date = r.optString("date"),
                        trackCount = r.optInt("track-count", 0), score = rec.optInt("score", 0),
                        country = r.optString("country"), note = r.optString("disambiguation"),
                    ),
                )
            }
        }
        return out.sortedByDescending { it.first }.map { it.second }.take(25)
    }

    suspend fun release(id: String): ReleaseInfo {
        val url = "https://musicbrainz.org/ws/2/release/$id?inc=recordings+artist-credits+genres+release-groups&fmt=json"
        val body = fetch(url, true) ?: throw NetworkException("Release not found")
        val r = JSONObject(body.toString(Charsets.UTF_8))
        val tracks = ArrayList<RTrack>()
        val media = r.optJSONArray("media") ?: JSONArray()
        for (m in 0 until media.length()) {
            val medium = media.getJSONObject(m)
            val disc = medium.optInt("position", m + 1)
            val ts = medium.optJSONArray("tracks") ?: continue
            for (t in 0 until ts.length()) {
                val tr = ts.getJSONObject(t)
                val rec = tr.optJSONObject("recording")
                tracks.add(
                    RTrack(
                        disc = disc,
                        number = tr.optInt("position", t + 1),
                        title = tr.optString("title").ifEmpty { rec?.optString("title").orEmpty() },
                        artist = credit(tr.optJSONArray("artist-credit")).ifEmpty { credit(rec?.optJSONArray("artist-credit")) },
                        lengthMs = if (tr.has("length") && !tr.isNull("length")) tr.optLong("length") else rec?.optLong("length", 0L) ?: 0L,
                    )
                )
            }
        }
        // Genres: the release's own, else its release group's, most voted first.
        fun genreList(a: JSONArray?): List<Pair<String, Int>> =
            if (a == null) emptyList() else List(a.length()) { a.getJSONObject(it).let { g -> g.optString("name") to g.optInt("count", 0) } }
        var genres = genreList(r.optJSONArray("genres"))
        if (genres.isEmpty()) genres = genreList(r.optJSONObject("release-group")?.optJSONArray("genres"))
        val names = genres.sortedByDescending { it.second }.map { g ->
            g.first.split(' ', '-').joinToString(if (g.first.contains('-')) "-" else " ") { w -> w.replaceFirstChar { it.uppercase() } }
        }
        return ReleaseInfo(
            id = id,
            title = r.optString("title"),
            albumArtist = credit(r.optJSONArray("artist-credit")),
            year = r.optString("date").take(4).takeIf { it.length == 4 && it.all(Char::isDigit) } ?: "",
            genres = names,
            tracks = tracks,
        )
    }

    /** Front cover from the Cover Art Archive, or null when the release has none. */
    suspend fun cover(id: String): ByteArray? {
        for (size in listOf("front-1200", "front-500")) {
            val b = runCatching { fetch("https://coverartarchive.org/release/$id/$size", false) }.getOrNull()
            if (b != null && b.size > 1000) return b
        }
        return null
    }
}
