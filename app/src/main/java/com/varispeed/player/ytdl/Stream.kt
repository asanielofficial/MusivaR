package com.varispeed.player.ytdl

import android.content.Context
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.ResolvingDataSource
import com.varispeed.player.app
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

class StreamInfo(val url: String, val expiresAt: Long, val headers: Map<String, String>, val track: OnlineTrack)

/** Turns a YouTube video id into a playable audio address with yt-dlp. Addresses expire after a few hours, so they are cached briefly. */
object Stream {
    private val cache = ConcurrentHashMap<String, StreamInfo>()
    val thumbs = ConcurrentHashMap<String, String>()

    /** Called (on any thread) with full details whenever a song has been looked up. */
    @Volatile var onResolved: ((OnlineTrack) -> Unit)? = null

    private val ID = Regex("""(?:[?&]v=|youtu\.be/|/shorts/)([A-Za-z0-9_-]{11})""")
    fun videoIdOf(url: String): String? = ID.find(url)?.groupValues?.get(1)

    /** The id a library entry uses: a YouTube video id, or for other sites (SoundCloud, Bandcamp...) the page address itself. */
    fun idOf(url: String): String? = videoIdOf(url)
        ?: url.takeIf { it.startsWith("http") && !it.contains("youtube.com") && !it.contains("youtu.be") }?.substringBefore('?')?.substringBefore('#')

    /** Page address yt-dlp reads for an id. */
    fun urlOf(id: String): String = if (id.startsWith("http")) id else "https://music.youtube.com/watch?v=$id"

    /** Square art when known; otherwise the video's thumbnail (the art-track videos of YouTube Music are square art on black, which crops cleanly). */
    fun thumbFor(id: String): String = thumbs[id] ?: if (id.startsWith("http")) "" else "https://i.ytimg.com/vi/$id/mqdefault.jpg"

    fun peek(id: String): StreamInfo? = cache[id]?.takeIf { it.expiresAt > System.currentTimeMillis() }

    private val noProgress: (Float, Long, String) -> Unit = { _, _, _ -> }

    /** Blocking (runs yt-dlp). Throws if the song can't be played. */
    fun resolve(ctx: Context, id: String): StreamInfo {
        peek(id)?.let { return it }
        val sep = ctx.app.settings.artistSeparators.firstOrNull() ?: ';'
        var last: Throwable? = null
        for (client in listOf(null, "tv,android_vr", "ios", "mweb,web_embedded")) {
            try {
                val req = YoutubeDLRequest(urlOf(id))
                req.addOption("--no-playlist")
                req.addOption("-f", "ba[ext=m4a]/ba/b")
                req.addOption("-j")
                req.addOption("--no-warnings")
                if (client != null) req.addOption("--extractor-args", "youtube:player_client=$client")
                val out = Ytdl.withUpdateRetry(ctx, { false }) { YoutubeDL.getInstance().execute(req, "mdl-stream-${id.hashCode()}", noProgress).out }
                val line = out.lines().lastOrNull { it.trimStart().startsWith("{") } ?: error("No result")
                val j = JSONObject(line)
                var url = j.optString("url")
                if (url.isBlank()) url = j.optJSONArray("requested_formats")?.optJSONObject(0)?.optString("url").orEmpty()
                if (url.isBlank()) error("No audio address")
                val h = HashMap<String, String>()
                j.optJSONObject("http_headers")?.let { o -> o.keys().forEach { k -> if (k.equals("User-Agent", true)) h[k] = o.optString(k) } }
                val expire = Regex("""[?&/]expire[=/](\d+)""").find(url)?.groupValues?.get(1)?.toLongOrNull()?.times(1000)
                val exp = (expire ?: (System.currentTimeMillis() + 4 * 3600_000L)) - 5 * 60_000L
                val m = Ytdl.metaFrom(j, "", null, null, sep)
                val thumb = bestThumb(j)
                if (thumb.isNotBlank()) thumbs[id] = thumb
                val track = OnlineTrack(
                    id, m.title, m.artist, m.album, j.optDouble("duration", 0.0).let { if (it.isNaN()) 0 else it.toInt() },
                    thumb, j.optInt("release_year", 0).takeIf { it > 0 }?.toString().orEmpty(), m.track ?: 0,
                )
                val info = StreamInfo(url, exp, h, track)
                cache[id] = info
                onResolved?.invoke(track)
                return info
            } catch (e: Exception) {
                last = e
            }
        }
        throw IOException("Couldn't get audio for this song (${last?.message?.lines()?.lastOrNull { it.isNotBlank() }?.take(140)})", last)
    }

    private fun bestThumb(j: JSONObject): String {
        val arr = j.optJSONArray("thumbnails")
        var best = ""
        var area = -1
        if (arr != null) for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val u = o.optString("url")
            if (!(u.contains("googleusercontent") || u.contains("ggpht"))) continue
            val a = o.optInt("width", 0) * o.optInt("height", 0)
            if (a >= area) { best = u; area = a }
        }
        return best.ifBlank { j.optString("thumbnail") }
    }
}

/** Lets the player open "ytm:VIDEOID" items: the real address is looked up just before playback starts. */
@UnstableApi
class OnlineResolver(private val ctx: Context) : ResolvingDataSource.Resolver {
    override fun resolveDataSpec(dataSpec: DataSpec): DataSpec {
        val u = dataSpec.uri
        if (u.scheme != "ytm" && u.scheme != "ltq") return dataSpec
        val id = if (u.scheme == "ytm") u.schemeSpecificPart else find(u)
        val info = try {
            Stream.resolve(ctx, id)
        } catch (e: Exception) {
            throw IOException(e.message, e)
        }
        return dataSpec.withUri(Uri.parse(info.url)).withAdditionalHeaders(info.headers)
    }

    /** "Listen together" songs this phone doesn't have: searched for by artist and title, closest length wins. */
    private fun find(u: Uri): String {
        val query = Uri.decode(u.encodedSchemeSpecificPart)
        val seconds = u.fragment?.toIntOrNull() ?: 0
        found[query]?.let { return it }
        val hits = try {
            val enc = java.net.URLEncoder.encode(query, "UTF-8")
            Ytdl.lookup(ctx, "https://music.youtube.com/search?q=$enc#songs", SearchSource.YouTube, 5).entries
        } catch (e: Exception) {
            throw IOException("Couldn't search for this song", e)
        }
        val best = hits.firstOrNull { seconds > 0 && kotlin.math.abs(it.durationSec - seconds) <= 4 } ?: hits.firstOrNull()
        val id = best?.let { Stream.idOf(it.url) } ?: throw IOException("Not found online")
        found[query] = id
        return id
    }

    private companion object {
        val found = java.util.concurrent.ConcurrentHashMap<String, String>()
    }
}
