package com.varispeed.player.ytdl

import android.text.Html
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Bandcamp has no search for yt-dlp to use, so its public search page is read directly. The results are plain links:
 * playing and downloading them goes through yt-dlp like any other Bandcamp link.
 */
object Bandcamp {
    private fun page(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000; c.readTimeout = 20_000
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/124 Mobile Safari/537.36")
        c.setRequestProperty("Accept-Language", "en")
        return c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
    }

    private fun text(html: String): String = Html.fromHtml(html.replace(Regex("<[^>]+>"), " "), Html.FROM_HTML_MODE_LEGACY).toString().replace(Regex("\\s+"), " ").trim()

    /** [kind] is "t" for tracks or "a" for albums. */
    fun search(query: String, count: Int, kind: String): Lookup {
        val out = ArrayList<LookupEntry>()
        val seen = HashSet<String>()
        var pageNo = 1
        while (out.size < count && pageNo <= 6) {
            val html = page("https://bandcamp.com/search?q=" + URLEncoder.encode(query, "UTF-8") + "&item_type=$kind&page=$pageNo")
            val blocks = html.split("<li class=\"searchresult").drop(1)
            if (blocks.isEmpty()) break
            var added = 0
            for (b in blocks) {
                val href = Regex("class=\"heading\">\\s*<a href=\"([^\"]+)\"").find(b)?.groupValues?.get(1) ?: continue
                val url = Html.fromHtml(href, Html.FROM_HTML_MODE_LEGACY).toString().substringBefore('?')
                if (!seen.add(url)) continue
                val title = Regex("class=\"heading\">\\s*<a [^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL).find(b)?.groupValues?.get(1)?.let { text(it) }.orEmpty()
                val sub = Regex("class=\"subhead\">(.*?)</div>", RegexOption.DOT_MATCHES_ALL).find(b)?.groupValues?.get(1)?.let { text(it) }.orEmpty()
                val artist = Regex("(?:^|\\s)by (.+)$").find(sub)?.groupValues?.get(1)?.trim().orEmpty()
                val thumb = Regex("<img[^>]+src=\"([^\"]+)\"").find(b)?.groupValues?.get(1).orEmpty()
                out.add(LookupEntry(url = url, title = title.ifBlank { url }, uploader = artist, durationSec = 0, thumb = thumb))
                added++
                if (out.size >= count) break
            }
            if (added == 0) break
            pageNo++
        }
        return Lookup("Bandcamp", false, out)
    }
}
