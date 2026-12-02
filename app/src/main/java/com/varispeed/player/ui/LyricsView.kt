package com.varispeed.player.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.varispeed.player.app
import com.varispeed.player.lyrics.Lyrics
import com.varispeed.player.lyrics.LyricsStore
import com.varispeed.player.lyrics.parseLyrics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Lyrics of the playing song: timed lines follow playback (tap one to jump there); plain lyrics just scroll. */
@Composable
fun LyricsView(ui: PlayerUi, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val settings = ctx.app.settings
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val item = ui.item
    val path = item?.mediaId ?: ""
    val md = item?.mediaMetadata
    var lyrics by remember(path) { mutableStateOf<Lyrics?>(null) }
    var loaded by remember(path) { mutableStateOf(false) }
    var busy by remember(path) { mutableStateOf(false) }
    var message by remember(path) { mutableStateOf<String?>(null) }
    var offsetMs by remember(path) { mutableIntStateOf(0) }

    fun fetch() {
        if (busy || md == null) return
        busy = true
        message = null
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val text = LyricsStore.download(
                        md.title?.toString().orEmpty(), md.artist?.toString().orEmpty(),
                        md.albumTitle?.toString().orEmpty(), (ui.durationMs / 1000).toInt(),
                    )
                    if (text != null) LyricsStore.save(ctx, path, text)
                    text
                }
            }
            busy = false
            r.onSuccess { t ->
                val p = t?.let { parseLyrics(it) }
                if (p != null) lyrics = p else message = "No lyrics found for this song online."
            }.onFailure { message = "Couldn't reach the lyrics service (${it.message ?: it.javaClass.simpleName})." }
        }
    }

    LaunchedEffect(path) {
        if (path.isEmpty()) return@LaunchedEffect
        lyrics = withContext(Dispatchers.IO) { LyricsStore.load(ctx, path) }
        loaded = true
        if (lyrics == null && settings.lyricsAuto) fetch()
    }

    Column(modifier.fillMaxSize()) {
        val l = lyrics
        if (l == null) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                when {
                    !loaded -> Text("Looking for lyrics…", style = MaterialTheme.typography.bodyMedium)
                    busy -> Text("Downloading lyrics…", style = MaterialTheme.typography.bodyMedium)
                    else -> {
                        Text("No lyrics for this song.", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Put a Song.lrc file next to the song, or download them from LRCLIB.",
                            style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.padding(8.dp),
                        )
                        message?.let { Text(it, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center) }
                        AppButton(onClick = { fetch() }, tonal = true, modifier = Modifier.padding(top = 8.dp)) { Text("Download lyrics") }
                    }
                }
            }
            return@Column
        }
        val state = rememberLazyListState()
        val pos = ui.positionMs + offsetMs
        val active = if (l.synced) l.lines.indexOfLast { it.timeMs <= pos } else -1
        LaunchedEffect(active, path) {
            if (active >= 0) state.animateScrollToItem((active - 2).coerceAtLeast(0))
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = state, horizontalAlignment = Alignment.CenterHorizontally) {
            items(l.lines.size) { i ->
                val line = l.lines[i]
                val isActive = i == active
                Text(
                    line.text.ifEmpty { " " },
                    Modifier.fillMaxWidth().padding(vertical = 6.dp)
                        .alpha(if (!l.synced || isActive) 1f else 0.55f)
                        .clickable(enabled = l.synced && line.timeMs >= 0) { ui.player.seekTo((line.timeMs - offsetMs).coerceAtLeast(0)) },
                    textAlign = TextAlign.Center,
                    style = if (isActive) MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold) else MaterialTheme.typography.bodyLarge,
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (l.synced) {
                AppButton(onClick = { offsetMs -= 500 }) { Text("−0.5 s") }
                Text("%+.1f s".format(offsetMs / 1000.0), style = MaterialTheme.typography.bodySmall)
                AppButton(onClick = { offsetMs += 500 }) { Text("+0.5 s") }
            } else {
                Text("Not timed", style = MaterialTheme.typography.bodySmall)
            }
            androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
            AppButton(onClick = { fetch() }, enabled = !busy) { Text("Re-download") }
            AppButton(onClick = {
                LyricsStore.delete(ctx, path)
                lyrics = null
                message = null
            }) { Text("Delete") }
        }
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}
