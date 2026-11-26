package com.varispeed.player.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Card
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.varispeed.player.playback.PlaybackTracker
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
fun MiniPlayer(ui: PlayerUi, onClick: () -> Unit) {
    val md = ui.item?.mediaMetadata ?: return
    Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth().navigationBarsPadding().clickable(onClick = onClick)) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            ui.item?.let { mi ->
                ArtImage(mi.mediaId, mi.localConfiguration?.uri, java.io.File(mi.mediaId).parent, 44.dp)
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(md.title?.toString() ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                val speedText = if (kotlin.math.abs(ui.speed - 1f) > 0.0005f)
                    "  ·  %+.2f st".format(rateToSemitones(ui.speed.toDouble())) else ""
                Text(
                    (md.artist?.toString() ?: "") + speedText,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                )
            }
            IconButton(onClick = { ui.player.seekToPrevious() }) { Icon(Icons.Filled.SkipPrevious, "Previous") }
            IconButton(onClick = { if (ui.isPlaying) ui.player.pause() else ui.player.play() }) {
                Icon(if (ui.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (ui.isPlaying) "Pause" else "Play")
            }
            IconButton(onClick = { ui.player.seekToNext() }) { Icon(Icons.Filled.SkipNext, "Next") }
        }
    }
}

@Composable
fun NowPlaying(ui: PlayerUi, tracker: PlaybackTracker, onClose: () -> Unit) {
    var showQueue by remember { mutableStateOf(false) }
    val player = ui.player

    Surface(Modifier.fillMaxSize()) {
        if (showQueue) {
            QueueView(ui, onBack = { showQueue = false }, modifier = Modifier.systemBarsPadding())
            return@Surface
        }

        LaunchedEffect(Unit) {
            while (true) {
                ui.refreshPosition()
                delay(250)
            }
        }

        Column(
            Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Filled.KeyboardArrowDown, "Close") }
                Text("Now playing", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = { showQueue = true }) { Icon(Icons.AutoMirrored.Filled.QueueMusic, "Queue") }
            }

            val md = ui.item?.mediaMetadata
            ui.item?.let { mi ->
                ArtImage(
                    key = mi.mediaId,
                    uri = mi.localConfiguration?.uri,
                    folder = java.io.File(mi.mediaId).parent,
                    size = 280.dp,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
            }
            Text(md?.title?.toString() ?: "Nothing playing", style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("${md?.artist ?: ""}  ·  ${md?.albumTitle ?: ""}", style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)

            // Seek bar
            var drag by remember { mutableStateOf<Float?>(null) }
            val dur = ui.durationMs.coerceAtLeast(1L)
            val frac = drag ?: (ui.positionMs.toFloat() / dur).coerceIn(0f, 1f)
            Slider(
                value = frac,
                onValueChange = { drag = it },
                onValueChangeFinished = {
                    drag?.let { player.seekTo((it * dur).toLong()) }
                    drag = null
                },
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatTime((frac * dur).toLong()), style = MaterialTheme.typography.bodySmall)
                Text(formatTime(ui.durationMs), style = MaterialTheme.typography.bodySmall)
            }

            // Transport
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { player.shuffleModeEnabled = !ui.shuffle }) {
                    Icon(
                        Icons.Filled.Shuffle, "Shuffle",
                        tint = if (ui.shuffle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { player.seekToPrevious() }) { Icon(Icons.Filled.SkipPrevious, "Previous", Modifier.size(32.dp)) }
                FilledIconButton(onClick = { if (ui.isPlaying) player.pause() else player.play() }, modifier = Modifier.size(64.dp)) {
                    Icon(if (ui.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Play/pause", Modifier.size(36.dp))
                }
                IconButton(onClick = { player.seekToNext() }) { Icon(Icons.Filled.SkipNext, "Next", Modifier.size(32.dp)) }
                IconButton(onClick = {
                    player.repeatMode = when (ui.repeatMode) {
                        Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                        Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                        else -> Player.REPEAT_MODE_OFF
                    }
                }) {
                    Icon(
                        if (ui.repeatMode == Player.REPEAT_MODE_ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                        "Repeat",
                        tint = if (ui.repeatMode == Player.REPEAT_MODE_OFF) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                    )
                }
            }

            VarispeedPanel(ui, tracker)
        }
    }
}

/** Single control: speed and pitch move together, like a turntable. */
@Composable
fun VarispeedPanel(ui: PlayerUi, tracker: PlaybackTracker) {
    var snap by remember { mutableStateOf(false) }
    var drag by remember { mutableStateOf<Float?>(null) }

    val rate = ui.speed.toDouble()
    val st = rateToSemitones(rate)
    val shownSt = drag?.toDouble() ?: st
    val shownRate = semitonesToRate(shownSt)

    fun setSemitones(v: Double, commit: Boolean) {
        val x = v.coerceIn(-12.0, 12.0)
        tracker.applyRate(semitonesToRate(x))
        if (commit) tracker.persistRate()
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Varispeed", style = MaterialTheme.typography.titleMedium)
            Text("%+.2f semitones".format(shownSt), style = MaterialTheme.typography.headlineMedium)
            Text(
                "×%.4f   (%+.2f%% speed and pitch)".format(shownRate, (shownRate - 1.0) * 100.0),
                style = MaterialTheme.typography.bodyMedium,
            )
            Slider(
                value = shownSt.toFloat(),
                onValueChange = {
                    val v = if (snap) it.roundToInt().toFloat() else it
                    drag = v
                    setSemitones(v.toDouble(), commit = false)
                },
                onValueChangeFinished = {
                    drag = null
                    tracker.persistRate()
                },
                valueRange = -12f..12f,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { setSemitones(if (snap) st.roundToInt() - 1.0 else st - 1.0, true) }, Modifier.weight(1f)) { Text("−1 st") }
                OutlinedButton(onClick = { setSemitones(st - 0.1, true) }, Modifier.weight(1f)) { Text("−10 ¢") }
                // Middle button: back to the original speed and pitch.
                FilledTonalButton(onClick = { setSemitones(0.0, true) }, Modifier.weight(1f)) { Text("∓0") }
                OutlinedButton(onClick = { setSemitones(st + 0.1, true) }, Modifier.weight(1f)) { Text("+10 ¢") }
                OutlinedButton(onClick = { setSemitones(if (snap) st.roundToInt() + 1.0 else st + 1.0, true) }, Modifier.weight(1f)) { Text("+1 st") }
            }
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Snap slider to whole semitones", Modifier.weight(1f))
                Switch(checked = snap, onCheckedChange = { snap = it })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Keep this setting across songs")
                    Text(
                        if (tracker.keepRate) "Off = each song remembers its own setting" else "On = one setting for everything, nothing saved per song",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(checked = tracker.keepRate, onCheckedChange = { tracker.updateKeepRate(it) })
            }
        }
    }
}

@Composable
fun QueueView(ui: PlayerUi, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val player = ui.player
    val items = remember(ui.queueVersion) { List(player.mediaItemCount) { player.getMediaItemAt(it) } }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = ui.currentIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0)))

    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Text("Queue (${items.size})", style = MaterialTheme.typography.titleMedium)
        }
        LazyColumn(state = listState, modifier = Modifier.weight(1f)) {
            itemsIndexed(items) { i, mi ->
                ListItem(
                    headlineContent = { Text(mi.mediaMetadata.title?.toString() ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text(mi.mediaMetadata.artist?.toString() ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingContent = {
                        if (i == ui.currentIndex) Icon(Icons.Filled.PlayArrow, "Current", tint = MaterialTheme.colorScheme.primary)
                        else Text("${i + 1}", style = MaterialTheme.typography.bodySmall)
                    },
                    trailingContent = {
                        IconButton(onClick = { player.removeMediaItem(i) }) { Icon(Icons.Filled.Close, "Remove from queue") }
                    },
                    modifier = Modifier.clickable { player.seekTo(i, 0L) },
                )
            }
        }
    }
}
