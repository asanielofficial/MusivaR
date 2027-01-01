package com.varispeed.player.online

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.text.Html
import com.varispeed.player.ytdl.Bandcamp
import com.varispeed.player.ytdl.SearchSource
import com.varispeed.player.ytdl.Ytdl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/** One picture found online: a small one for the list, and addresses to try for the full one, best first. */
class CoverHit(val title: String, val artist: String, val thumb: String, val full: List<String>, val kind: String = "")

/** A downloaded cover, ready to be written into files. [sourceSide] is the short side of the picture as it was online. */
class CoverImage(val bytes: ByteArray, val sourceSide: Int)

/** Cover art from SoundCloud, Bandcamp or a pasted link. */
object CoverSearch {
    private val SOUNDCLOUD = Regex("(sndcdn\\.com/.+)-(mini|tiny|small|badge|large|crop|original|t\\d+x\\d+)\\.(jpg|jpeg|png)")
    private val BANDCAMP = Regex("(bcbits\\.com/img/[a-z]?\\d+)_\\d+(\\.\\w+)?")

    private fun https(url: String) = if (url.startsWith("http://")) "https://" + url.removePrefix("http://") else url

    /** The small version of a picture address, for the result grid. */
    fun thumbUrl(url: String): String {
        val u = https(url)
        SOUNDCLOUD.find(u)?.let { return u.replaceRange(it.range, "${it.groupValues[1]}-t300x300.${it.groupValues[3]}") }
        BANDCAMP.find(u)?.let { return u.replaceRange(it.range, "${it.groupValues[1]}_2.jpg") }
        return u
    }

    /** Addresses of the full-size picture, best first, ending with the one that was given. */
    fun fullUrls(url: String): List<String> {
        val u = https(url)
        SOUNDCLOUD.find(u)?.let { m ->
            val base = m.groupValues[1]
            val ext = m.groupValues[3]
            val other = if (ext == "png") "jpg" else "png"
            return listOf("$base-original.$ext", "$base-original.$other", "$base-t500x500.$ext")
                .map { u.replaceRange(m.range, it) }.plus(u).distinct()
        }
        BANDCAMP.find(u)?.let { m ->
            return listOf("_10.jpg", "_16.jpg").map { u.replaceRange(m.range, m.groupValues[1] + it) }.plus(u).distinct()
        }
        return listOf(u)
    }

    private fun hit(title: String, artist: String, image: String, kind: String = "") =
        CoverHit(title, artist, thumbUrl(image), fullUrls(image), kind)

    suspend fun soundCloud(ctx: Context, query: String): List<CoverHit> = withContext(Dispatchers.IO) {
        Ytdl.lookup(ctx, query, SearchSource.SoundCloud, 18).entries
            .filter { it.thumb.isNotBlank() }
            .map { hit(it.title, it.uploader, it.thumb) }
            .distinctBy { it.full.first() }
    }

    suspend fun bandcamp(query: String): List<CoverHit> = withContext(Dispatchers.IO) {
        val albums = Bandcamp.search(query, 12, "a").entries.map { it to "Album" }
        // Tracks are a bonus: if only that request fails, the albums are still shown.
        val tracks = runCatching { Bandcamp.search(query, 12, "t").entries.map { it to "Track" } }.getOrDefault(emptyList())
        (albums + tracks).filter { it.first.thumb.isNotBlank() }
            .map { (e, kind) -> hit(e.title, e.uploader, e.thumb, kind) }
            .distinctBy { it.full.first() }
    }

    private fun open(url: String): HttpURLConnection {
        val c = URL(https(url)).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000; c.readTimeout = 25_000
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/124 Mobile Safari/537.36")
        c.setRequestProperty("Accept-Language", "en")
        if (c.responseCode !in 200..299) {
            val code = c.responseCode
            c.disconnect()
            throw java.io.IOException("HTTP $code from ${URL(url).host}")
        }
        return c
    }

    private fun read(c: HttpURLConnection, limit: Int): ByteArray {
        try {
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16_384)
            c.inputStream.use { input ->
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    if (out.size() + n > limit) throw java.io.IOException("That file is too large")
                    out.write(buf, 0, n)
                }
            }
            return out.toByteArray()
        } finally {
            c.disconnect()
        }
    }

    suspend fun bytes(url: String): ByteArray? = withContext(Dispatchers.IO) {
        runCatching { read(open(url), 20_000_000) }.getOrNull()
    }

    /** The content of a page's `og:` meta tag, or empty. */
    fun metaTag(html: String, name: String): String {
        val tag = Regex("<meta[^>]*(property|name)=\"og:$name\"[^>]*>").find(html)?.value ?: return ""
        return Regex("content=\"([^\"]*)\"").find(tag)?.groupValues?.get(1).orEmpty()
    }

    /** A pasted link: either a picture itself, or a SoundCloud, Bandcamp or other page that names its cover. */
    suspend fun fromLink(link: String): List<CoverHit> = withContext(Dispatchers.IO) {
        val c = open(link.trim())
        if (c.contentType.orEmpty().startsWith("image/")) {
            c.disconnect()
            return@withContext listOf(hit("Linked picture", "", link.trim()))
        }
        val html = read(c, 6_000_000).toString(Charsets.UTF_8)
        fun plain(s: String) = Html.fromHtml(s, Html.FROM_HTML_MODE_LEGACY).toString()
        val image = plain(metaTag(html, "image"))
        if (image.isBlank()) emptyList() else listOf(hit(plain(metaTag(html, "title")).ifBlank { "Linked page" }, "", image))
    }

    /** Downloads the best version there is and turns it into a square JPEG of at most 1200 px. */
    suspend fun fetch(hit: CoverHit): CoverImage? = withContext(Dispatchers.IO) {
        for (url in hit.full) {
            val data = bytes(url) ?: continue
            square(data)?.let { return@withContext it }
        }
        null
    }

    private fun square(data: ByteArray): CoverImage? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        val short = minOf(bounds.outWidth, bounds.outHeight)
        if (short <= 0) return null
        var sample = 1
        while (short / (sample * 2) >= 1200) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(data, 0, data.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val side = minOf(bmp.width, bmp.height)
        var sq = Bitmap.createBitmap(bmp, (bmp.width - side) / 2, (bmp.height - side) / 2, side, side)
        if (side > 1200) sq = Bitmap.createScaledBitmap(sq, 1200, 1200, true)
        val out = ByteArrayOutputStream()
        sq.compress(Bitmap.CompressFormat.JPEG, 90, out)
        CoverImage(out.toByteArray(), short)
    }.getOrNull()
}
