package com.varispeed.player.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Embedded cover art, falling back to cover.jpg / folder.jpg etc. in the song's folder. */
object ArtCache {
    private val cache = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 16).toInt().coerceAtMost(48 * 1024 * 1024)
    ) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val missing = ConcurrentHashMap.newKeySet<String>()

    /** Bumped by [invalidate] so images on screen reload after the art in a file changed. */
    var version by mutableIntStateOf(0)
        private set

    fun invalidate() {
        cache.evictAll()
        missing.clear()
        version++
    }
    private val gate = Semaphore(3)

    private val coverNames = listOf(
        "cover.jpg", "folder.jpg", "front.jpg", "albumart.jpg", "album.jpg",
        "cover.png", "folder.png", "front.png", "cover.jpeg", "folder.jpeg",
    )

    suspend fun get(context: Context, key: String, uri: Uri, folder: String?, px: Int): Bitmap? {
        val k = "$key@$px"
        cache.get(k)?.let { return it }
        if (k in missing) return null
        return gate.withPermit {
            withContext(Dispatchers.IO) {
                cache.get(k) ?: load(context, uri, folder, px)?.also { cache.put(k, it) } ?: run {
                    missing.add(k)
                    null
                }
            }
        }
    }

    private fun load(context: Context, uri: Uri, folder: String?, px: Int): Bitmap? {
        if (uri.scheme == "ytm") {
            // A streamed song: its cover is fetched from the web and cropped to a square.
            val bytes = com.varispeed.player.ytdl.Spotify.fetchBytes(com.varispeed.player.ytdl.Stream.thumbFor(uri.schemeSpecificPart)) ?: return null
            val bmp = decode(bytes, px) ?: return null
            val side = minOf(bmp.width, bmp.height)
            return if (bmp.width == bmp.height) bmp else Bitmap.createBitmap(bmp, (bmp.width - side) / 2, (bmp.height - side) / 2, side, side)
        }
        var data: ByteArray? = null
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(context, uri)
            data = r.embeddedPicture
        } catch (_: Exception) {
        } finally {
            runCatching { r.release() }
        }
        if (data != null) decode(data, px)?.let { return it }
        if (folder != null) {
            for (name in coverNames) {
                val f = File(folder, name)
                if (f.isFile) runCatching { decode(f.readBytes(), px) }.getOrNull()?.let { return it }
            }
        }
        return null
    }

    private fun decode(data: ByteArray, px: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= px && bounds.outHeight / (sample * 2) >= px) sample *= 2
        return BitmapFactory.decodeByteArray(data, 0, data.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}

@Composable
fun ArtImage(key: String, uri: Uri?, folder: String?, size: Dp, modifier: Modifier = Modifier, loadSize: Dp = size) {
    val ctx = LocalContext.current.applicationContext
    val px = with(LocalDensity.current) { loadSize.roundToPx() }
    val bitmap by produceState<Bitmap?>(initialValue = null, key, px, ArtCache.version) {
        value = if (uri == null) null else ArtCache.get(ctx, key, uri, folder, px)
    }
    Box(
        modifier.size(size).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        val b = bitmap
        if (b != null) {
            Image(b.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Icon(Icons.Filled.MusicNote, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
