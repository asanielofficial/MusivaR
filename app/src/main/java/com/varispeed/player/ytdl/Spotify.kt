package com.varispeed.player.ytdl

import android.util.Base64
import com.varispeed.player.data.AppSettings
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** One Spotify track: the data used to find it on YouTube and to tag the downloaded file. */
class SpTrack(
    val id: String,
    val title: String,
    val artists: List<String>,
    val album: String,
    val albumArtist: String,
    val trackNo: Int,
    val discNo: Int,
    val year: String,
    val durationSec: Int,
    val coverUrl: String,
)

fun SpTrack.toJson(): JSONObject = JSONObject()
    .put("id", id).put("title", title).put("artists", JSONArray(artists)).put("album", album).put("albumArtist", albumArtist)
    .put("trackNo", trackNo).put("discNo", discNo).put("year", year).put("durationSec", durationSec).put("coverUrl", coverUrl)

fun spTrackFromJson(j: JSONObject): SpTrack = SpTrack(
    j.optString("id"), j.optString("title"),
    j.optJSONArray("artists")?.let { a -> List(a.length()) { a.optString(it) } } ?: emptyList(),
    j.optString("album"), j.optString("albumArtist"), j.optInt("trackNo"), j.optInt("discNo"),
    j.optString("year"), j.optInt("durationSec"), j.optString("coverUrl"),
)

/**
 * Reads Spotify links (track, album, playlist). With the user's own Client ID and Secret it uses the Spotify Web API;
 * otherwise (or when the API refuses) it reads the public embed page. Audio is never taken from Spotify: each track is
 * matched on YouTube Music and downloaded with yt-dlp, see [SpotifyMatch].
 */
object Spotify {
    private const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"
    private val LINK = Regex("""(?:open\.spotify\.com/(?:intl-[a-zA-Z-]+/)?|spotify:)(track|album|playlist)[/:]([A-Za-z0-9]{22})""")

    fun isSpotify(s: String): Boolean {
        val t = s.trim().lowercase()
        return t.startsWith("spotify:") || t.contains("spotify.com/") || t.contains("spotify.link/") || t.contains("spotify.app.link/")
    }

    private fun parse(s: String): Pair<String, String>? = LINK.find(s)?.let { it.groupValues[1] to it.groupValues[2] }

    private fun http(url: String, headers: Map<String, String> = emptyMap(), post: String? = null): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15000
            c.readTimeout = 25000
            c.setRequestProperty("User-Agent", UA)
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (post != null) {
                c.requestMethod = "POST"
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                c.outputStream.use { it.write(post.toByteArray()) }
            }
            val code = c.responseCode
            val body = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IOException("HTTP $code ${body.take(160)}")
            return body
        } finally {
            c.disconnect()
        }
    }

    fun fetchBytes(url: String): ByteArray? = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15000
            c.readTimeout = 25000
            c.setRequestProperty("User-Agent", UA)
            if (c.responseCode in 200..299) c.inputStream.use { it.readBytes() } else null
        } finally {
            c.disconnect()
        }
    }.getOrNull()

    /** Follows spotify.link style short links to the real address. */
    private fun resolveShort(url: String): String = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15000
            c.readTimeout = 15000
            c.setRequestProperty("User-Agent", UA)
            c.responseCode
            c.url.toString()
        } finally {
            c.disconnect()
        }
    }.getOrDefault(url)

    // ---- API ----

    @Volatile private var token: String? = null
    @Volatile private var tokenExpires = 0L
    @Volatile private var tokenFor = ""

    private fun apiToken(id: String, secret: String): String {
        val key = "$id:$secret"
        val t = token
        if (t != null && tokenFor == key && System.currentTimeMillis() < tokenExpires) return t
        val auth = Base64.encodeToString(key.toByteArray(), Base64.NO_WRAP)
        val j = JSONObject(http("https://accounts.spotify.com/api/token", mapOf("Authorization" to "Basic $auth"), "grant_type=client_credentials"))
        val nt = j.getString("access_token")
        token = nt
        tokenFor = key
        tokenExpires = System.currentTimeMillis() + (j.optLong("expires_in", 3600) - 60) * 1000
        return nt
    }

    private fun api(path: String, tok: String): JSONObject {
        val url = if (path.startsWith("http")) path else "https://api.spotify.com/v1/$path"
        return JSONObject(http(url, mapOf("Authorization" to "Bearer $tok")))
    }

    private fun bestImage(arr: JSONArray?): String {
        if (arr == null) return ""
        var best = ""
        var w = -1
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val ow = o.optInt("width", o.optInt("maxWidth", 0))
            val u = o.optString("url")
            if (u.isNotBlank() && ow > w) { best = u; w = ow }
        }
        return best
    }

    private fun names(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return List(arr.length()) { arr.optJSONObject(it)?.optString("name").orEmpty() }.filter { it.isNotBlank() }
    }

    private fun apiTrack(t: JSONObject, fallbackAlbum: JSONObject?, index: Int, sep: String): SpTrack? {
        val id = t.optString("id")
        if (id.isBlank() || t.optString("type", "track") != "track") return null
        val album = t.optJSONObject("album") ?: fallbackAlbum
        return SpTrack(
            id = id,
            title = t.optString("name"),
            artists = names(t.optJSONArray("artists")),
            album = album?.optString("name").orEmpty(),
            albumArtist = names(album?.optJSONArray("artists")).joinToString("$sep "),
            trackNo = t.optInt("track_number", index),
            discNo = t.optInt("disc_number", 1),
            year = album?.optString("release_date").orEmpty().take(4),
            durationSec = t.optInt("duration_ms", 0) / 1000,
            coverUrl = bestImage(album?.optJSONArray("images")),
        )
    }

    private fun lookupApi(kind: String, id: String, tok: String, sep: String): Pair<String, List<SpTrack>> {
        when (kind) {
            "track" -> {
                val t = api("tracks/$id", tok)
                val sp = apiTrack(t, null, 1, sep) ?: error("Not a track")
                return sp.title to listOf(sp)
            }
            "album" -> {
                val a = api("albums/$id", tok)
                val out = ArrayList<SpTrack>()
                var page: JSONObject? = a.optJSONObject("tracks")
                var n = 0
                while (page != null && n < 100) {
                    val items = page.optJSONArray("items")
                    for (i in 0 until (items?.length() ?: 0)) apiTrack(items!!.getJSONObject(i), a, out.size + 1, sep)?.let { out.add(it) }
                    val next = page.optString("next")
                    page = if (next.isNotBlank() && next != "null") api(next, tok) else null
                    n++
                }
                return a.optString("name") to out
            }
            else -> {
                val p = api("playlists/$id", tok)
                val out = ArrayList<SpTrack>()
                var page: JSONObject? = p.optJSONObject("tracks")
                var n = 0
                while (page != null && n < 100) {
                    val items = page.optJSONArray("items")
                    for (i in 0 until (items?.length() ?: 0)) {
                        val t = items!!.optJSONObject(i)?.optJSONObject("track") ?: continue
                        apiTrack(t, null, 0, sep)?.let { out.add(it) }
                    }
                    val next = page.optString("next")
                    page = if (next.isNotBlank() && next != "null") api(next, tok) else null
                    n++
                }
                return p.optString("name") to out
            }
        }
    }

    // ---- Public page ----

    private fun findKey(j: Any?, key: String): JSONObject? {
        when (j) {
            is JSONObject -> {
                j.optJSONObject(key)?.let { return it }
                val it = j.keys()
                while (it.hasNext()) findKey(j.opt(it.next()), key)?.let { return it }
            }
            is JSONArray -> for (i in 0 until j.length()) findKey(j.opt(i), key)?.let { return it }
        }
        return null
    }

    private fun meta(html: String, prop: String): String {
        val re = Regex("""<meta[^>]+(?:property|name)="$prop"[^>]+content="([^"]*)"""")
        val v = re.find(html)?.groupValues?.get(1).orEmpty()
        return android.text.Html.fromHtml(v, android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim()
    }

    private fun lookupScrape(kind: String, id: String, sep: String): Pair<String, List<SpTrack>> {
        var embedFailure: Throwable? = null
        try {
            val html = http("https://open.spotify.com/embed/$kind/$id")
            val m = Regex("""<script id="__NEXT_DATA__"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL).find(html)
                ?: error("no data in the embed page")
            val entity = findKey(JSONObject(m.groupValues[1]), "entity") ?: error("no entity in the embed page")
            val name = entity.optString("name").ifBlank { entity.optString("title") }
            val cover = bestImage(entity.optJSONObject("coverArt")?.optJSONArray("sources") ?: entity.optJSONArray("images"))
            val year = (entity.optJSONObject("releaseDate")?.optString("isoString") ?: "").take(4)
            val list = entity.optJSONArray("trackList")
            val out = ArrayList<SpTrack>()
            if (list == null || list.length() == 0) {
                if (kind != "track") error("no track list in the embed page")
                out.add(SpTrack(id, name, names(entity.optJSONArray("artists")), "", "", 1, 1, year, entity.optInt("duration", 0) / 1000, cover))
            } else {
                for (i in 0 until list.length()) {
                    val t = list.optJSONObject(i) ?: continue
                    val tid = Regex("[A-Za-z0-9]{22}$").find(t.optString("uri"))?.value ?: continue
                    val artists = t.optString("subtitle").split(",", " ").map { it.trim() }.filter { it.isNotEmpty() }
                    val isAlbum = kind == "album"
                    out.add(
                        SpTrack(
                            id = tid, title = t.optString("title"), artists = artists,
                            album = if (isAlbum) name else "",
                            albumArtist = if (isAlbum) artists.firstOrNull().orEmpty() else "",
                            trackNo = if (isAlbum) out.size + 1 else 0, discNo = if (isAlbum) 1 else 0,
                            year = if (isAlbum) year else "", durationSec = t.optInt("duration", 0) / 1000,
                            coverUrl = if (isAlbum) cover else "",
                        ),
                    )
                }
            }
            if (out.isEmpty()) error("empty track list")
            return name to out
        } catch (e: Exception) {
            embedFailure = e
        }
        if (kind == "track") {
            // Last resort for one track: the page's own meta tags.
            val html = http("https://open.spotify.com/track/$id")
            val title = meta(html, "og:title")
            if (title.isNotBlank()) {
                val parts = meta(html, "og:description").split("·").map { it.trim() }.filter { it.isNotEmpty() }
                val year = parts.lastOrNull()?.takeIf { Regex("\\d{4}").matches(it) }.orEmpty()
                val artist = parts.firstOrNull().orEmpty()
                val dur = meta(html, "music:duration").toIntOrNull() ?: 0
                return title to listOf(SpTrack(id, title, if (artist.isBlank()) emptyList() else listOf(artist), "", "", 1, 1, year, dur, meta(html, "og:image")))
            }
        }
        throw IOException("Could not read this ${kind} from Spotify's public page (${embedFailure?.message}). Entering your own Spotify API keys in Settings → Downloads is more reliable.")
    }

    // ---- Entry point ----

    /** Blocking. Builds a [Lookup] whose entries carry their [SpTrack]. */
    fun lookup(settings: AppSettings, input: String): Lookup {
        var text = input.trim()
        if (text.contains("spotify.link/") || text.contains("spotify.app.link/")) text = resolveShort(text)
        val (kind, id) = parse(text)
            ?: throw IOException("This Spotify link isn't supported. Track, album and playlist links work.")
        val sep = (settings.artistSeparators.firstOrNull() ?: ';').toString()
        val cid = settings.spotifyClientId.trim()
        val secret = settings.spotifyClientSecret.trim()
        var note: String? = null
        var result: Pair<String, List<SpTrack>>? = null
        if (cid.isNotEmpty() && secret.isNotEmpty()) {
            try {
                result = lookupApi(kind, id, apiToken(cid, secret), sep)
            } catch (e: Exception) {
                note = "Spotify's API refused this (${e.message?.take(120)}); read the public page instead."
            }
        }
        if (result == null) {
            result = lookupScrape(kind, id, sep)
            if (kind == "playlist" && note == null) note = "Read from the public page, which may list only the first part of a long playlist. Spotify API keys in Settings → Downloads avoid that."
        }
        val (title, tracks) = result!!
        val entries = tracks.map {
            LookupEntry(
                url = "https://open.spotify.com/track/${it.id}",
                title = it.title,
                uploader = it.artists.joinToString(", "),
                durationSec = it.durationSec,
                sp = it,
            )
        }
        return Lookup(title, kind != "track", entries, spotify = true, note = note)
    }

    @Suppress("unused")
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
}
