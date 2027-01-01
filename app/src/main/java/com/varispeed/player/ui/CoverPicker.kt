package com.varispeed.player.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Image as ImageIcon
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.varispeed.player.data.Song
import com.varispeed.player.online.CoverHit
import com.varispeed.player.online.CoverImage
import com.varispeed.player.online.CoverSearch
import com.varispeed.player.tags.TagEdit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

private val thumbCache = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
}
private val thumbGate = Semaphore(4)

@Composable
private fun WebThumb(url: String, modifier: Modifier) {
    val bitmap by produceState(thumbCache.get(url), url) {
        if (value == null) value = thumbGate.withPermit {
            val data = CoverSearch.bytes(url) ?: return@withPermit null
            withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(data, 0, data.size) }?.also { thumbCache.put(url, it) }
        }
    }
    Box(modifier.clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        val b = bitmap
        if (b != null) Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(Icons.Filled.ImageIcon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The search itself, without a title bar, so other screens can show it in place of their own content. */
@Composable
fun CoverPickerContent(initialQuery: String, confirmLabel: String, onPick: (ByteArray) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var source by remember { mutableIntStateOf(0) } // 0 SoundCloud, 1 Bandcamp
    var query by remember { mutableStateOf(initialQuery) }
    var tick by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var hits by remember { mutableStateOf<List<CoverHit>>(emptyList()) }
    var loading by remember { mutableStateOf<CoverHit?>(null) }
    var chosen by remember { mutableStateOf<Pair<CoverHit, CoverImage>?>(null) }
    BackHandler(onBack = onClose)

    LaunchedEffect(source, tick) {
        val q = query.trim()
        if (q.isEmpty()) return@LaunchedEffect
        busy = true; error = null; hits = emptyList()
        try {
            hits = when {
                q.startsWith("http://") || q.startsWith("https://") -> CoverSearch.fromLink(q)
                source == 1 -> CoverSearch.bandcamp(q)
                else -> CoverSearch.soundCloud(ctx, q)
            }
            if (hits.isEmpty()) error = "No pictures found. Try fewer words or the other source."
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message?.lineSequence()?.lastOrNull { it.isNotBlank() } ?: "Search failed"
        }
        busy = false
    }

    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            AppChoice("SoundCloud", source == 0, { if (!busy) source = 0 })
            AppChoice("Bandcamp", source == 1, { if (!busy) source = 1 })
        }
        AppTextField(query, { query = it }, "Search, or paste a link")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            AppButton(onClick = { tick++ }, enabled = query.isNotBlank() && !busy) { Text("Search") }
            AppButton(onClick = onClose, tonal = true) { Text("Back") }
            if (busy || loading != null) AppSpinner()
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        LazyVerticalGrid(
            GridCells.Fixed(3), Modifier.weight(1f).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(hits, key = { it.full.first() }) { h ->
                Column(
                    Modifier.clickable(enabled = loading == null) {
                        loading = h
                        scope.launch {
                            val image = CoverSearch.fetch(h)
                            loading = null
                            if (image == null) Toast.makeText(ctx, "Couldn't download that picture", Toast.LENGTH_LONG).show()
                            else chosen = h to image
                        }
                    },
                ) {
                    WebThumb(h.thumb, Modifier.fillMaxWidth().aspectRatio(1f))
                    Text(h.title, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOf(h.kind, h.artist).filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }

    chosen?.let { (h, image) ->
        val preview = remember(image) { BitmapFactory.decodeByteArray(image.bytes, 0, image.bytes.size) }
        AlertDialog(
            onDismissRequest = { chosen = null },
            title = { Text(h.title, maxLines = 2) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (preview != null) Image(preview.asImageBitmap(), null, Modifier.fillMaxWidth().aspectRatio(1f), contentScale = ContentScale.Fit)
                    Text(
                        "${image.sourceSide} px" + if (image.sourceSide < 500) " · small, may look blurry" else "",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = { AppButton(onClick = { chosen = null; onPick(image.bytes) }) { Text(confirmLabel) } },
            dismissButton = { AppButton(onClick = { chosen = null }, tonal = true) { Text("Cancel") } },
        )
    }
}

/** Full screen: find a cover and write it straight into [songs]. */
@Composable
fun CoverForSongsScreen(songs: List<Song>, onApply: (List<Pair<Song, TagEdit>>, (String) -> Unit) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var saving by remember { mutableStateOf(false) }
    val first = songs.first()
    val query = remember(songs) {
        val artist = first.albumArtist.ifBlank { first.artist }.takeIf { it != "Unknown artist" }.orEmpty()
        val name = if (songs.size == 1 || first.album.isBlank() || first.album == "Unknown album") first.title else first.album
        "$artist $name".trim()
    }
    AppBackground(Modifier.pointerInput(Unit) {}) {
        Column(Modifier.systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().titleBar(), verticalAlignment = Alignment.CenterVertically) {
                ProvideTitleColors {
                    TitleIconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                    Text("Find cover art", style = titleTextStyle())
                }
            }
            if (saving) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { AppSpinner() }
            else CoverPickerContent(
                initialQuery = query,
                confirmLabel = if (songs.size == 1) "Use this cover" else "Write to ${songs.size} songs",
                onPick = { bytes ->
                    if (!canWriteFiles()) {
                        Toast.makeText(ctx, "Writing covers needs \"All files access\". Open Edit tags on a song once to grant it.", Toast.LENGTH_LONG).show()
                    } else {
                        saving = true
                        onApply(songs.map { it to TagEdit().apply { art = bytes } }) { msg ->
                            Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
                            onClose()
                        }
                    }
                },
                onClose = onClose,
            )
        }
    }
}
