package com.varispeed.player.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.varispeed.player.playback.PlaybackTracker
import kotlinx.coroutines.delay
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun MiniPlayer(ui: PlayerUi, onClick: () -> Unit) {
    val md = ui.item?.mediaMetadata ?: return
    val luna = LocalLuna.current
    Surface(
        color = if (luna.enabled) Color.Transparent else MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth().raisedPanel().clickable(onClick = onClick),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            ui.item?.let { mi ->
                ArtImage(mi.mediaId, mi.localConfiguration?.uri, File(mi.mediaId).parent, 44.dp)
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(md.title?.toString() ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                val speedText = if (abs(ui.speed - 1f) > 0.0005f)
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

/** Compact, non-scrolling player: the cover takes whatever space is left; varispeed lives in a dropdown at the bottom. */
@Composable
fun NowPlaying(ui: PlayerUi, tracker: PlaybackTracker, onClose: () -> Unit) {
    var showQueue by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = showQueue) { showQueue = false }
    val player = ui.player
    val luna = LocalLuna.current

    AppBackground(Modifier.pointerInput(Unit) {}) {
        if (showQueue) {
            QueueView(ui, onBack = { showQueue = false }, modifier = Modifier.systemBarsPadding())
            return@AppBackground
        }

        LaunchedEffect(Unit) {
            while (true) {
                ui.refreshPosition()
                delay(250)
            }
        }

        // In Luna the whole player sits on one raised window-face panel so every bit of text has a solid backdrop.
        Column(
            Modifier.fillMaxSize().systemBarsPadding().padding(if (luna.enabled) 6.dp else 0.dp)
                .raisedPanel().padding(horizontal = if (luna.enabled) 12.dp else 20.dp).padding(bottom = 8.dp),
        ) {
            Row(Modifier.fillMaxWidth().titleBar(), verticalAlignment = Alignment.CenterVertically) {
                ProvideTitleColors {
                    IconButton(onClick = onClose) { Icon(Icons.Filled.KeyboardArrowDown, "Close") }
                    Text("Now playing", Modifier.weight(1f), style = titleTextStyle().copy(fontSize = 18.sp))
                    IconButton(onClick = { showQueue = true }) { Icon(Icons.AutoMirrored.Filled.QueueMusic, "Queue") }
                }
            }

            BoxWithConstraints(
                Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                val side = minOf(maxWidth, maxHeight)
                ui.item?.let { mi ->
                    ArtImage(
                        key = mi.mediaId,
                        uri = mi.localConfiguration?.uri,
                        folder = File(mi.mediaId).parent,
                        size = side,
                        loadSize = 320.dp,
                    )
                }
            }

            val md = ui.item?.mediaMetadata
            Text(
                md?.title?.toString() ?: "Nothing playing",
                style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${md?.artist ?: ""}  ·  ${md?.albumTitle ?: ""}",
                style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )

            // Seek bar: time, slider, time on one row.
            var drag by remember { mutableStateOf<Float?>(null) }
            val dur = ui.durationMs.coerceAtLeast(1L)
            val frac = drag ?: (ui.positionMs.toFloat() / dur).coerceIn(0f, 1f)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(formatTime((frac * dur).toLong()), Modifier.width(46.dp), style = MaterialTheme.typography.labelMedium)
                AppSlider(
                    value = frac,
                    onValueChange = { drag = it },
                    onValueChangeFinished = {
                        drag?.let { player.seekTo((it * dur).toLong()) }
                        drag = null
                    },
                    modifier = Modifier.weight(1f),
                )
                Text(
                    formatTime(ui.durationMs), Modifier.width(46.dp),
                    style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.End,
                )
            }

            // Transport
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                AppIconButton(onClick = { player.shuffleModeEnabled = !ui.shuffle }, selected = ui.shuffle) {
                    Icon(
                        Icons.Filled.Shuffle, "Shuffle",
                        tint = when {
                            luna.enabled -> LocalContentColor.current
                            ui.shuffle -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                AppIconButton(onClick = { player.seekToPrevious() }) { Icon(Icons.Filled.SkipPrevious, "Previous", Modifier.size(28.dp)) }
                PlayOrb(playing = ui.isPlaying, onClick = { if (ui.isPlaying) player.pause() else player.play() }, size = 64.dp)
                AppIconButton(onClick = { player.seekToNext() }) { Icon(Icons.Filled.SkipNext, "Next", Modifier.size(28.dp)) }
                AppIconButton(
                    onClick = {
                        player.repeatMode = when (ui.repeatMode) {
                            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                            else -> Player.REPEAT_MODE_OFF
                        }
                    },
                    selected = ui.repeatMode != Player.REPEAT_MODE_OFF,
                ) {
                    Icon(
                        if (ui.repeatMode == Player.REPEAT_MODE_ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                        "Repeat",
                        tint = when {
                            luna.enabled -> LocalContentColor.current
                            ui.repeatMode == Player.REPEAT_MODE_OFF -> MaterialTheme.colorScheme.onSurfaceVariant
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                }
            }

            VarispeedDropdown(ui, tracker)
        }
    }
}

/**
 * Varispeed: one control, speed and pitch together. Collapsed it shows the current setting;
 * tap to open the slider and nudge buttons.
 */
@Composable
fun VarispeedDropdown(ui: PlayerUi, tracker: PlaybackTracker) {
    var open by rememberSaveable { mutableStateOf(false) }
    var snap by rememberSaveable { mutableStateOf(false) }
    var drag by remember { mutableStateOf<Float?>(null) }

    val st = rateToSemitones(ui.speed.toDouble())
    val shownSt = drag?.toDouble() ?: st
    val shownRate = semitonesToRate(shownSt)

    fun setSemitones(v: Double, commit: Boolean) {
        tracker.applyRate(semitonesToRate(v.coerceIn(-12.0, 12.0)))
        if (commit) tracker.persistRate()
    }

    val luna = LocalLuna.current
    val container = if (luna.enabled) Modifier.sunkenPanel()
    else Modifier.clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)

    Column(Modifier.fillMaxWidth().padding(top = 4.dp).then(container)) {
        Row(
            Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Varispeed", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text("%+.2f st   ×%.4f".format(shownSt, shownRate), style = MaterialTheme.typography.bodyMedium)
            Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, if (open) "Collapse" else "Expand")
        }
        AnimatedVisibility(open) {
            Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp)) {
                AppSlider(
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
                    NudgeButton("−1 st", Modifier.weight(1f)) { setSemitones(if (snap) st.roundToInt() - 1.0 else st - 1.0, true) }
                    NudgeButton("−10 ¢", Modifier.weight(1f)) { setSemitones(st - 0.1, true) }
                    // Middle button: back to the original speed and pitch.
                    NudgeButton("∓0", Modifier.weight(1f), tonal = true) { setSemitones(0.0, true) }
                    NudgeButton("+10 ¢", Modifier.weight(1f)) { setSemitones(st + 0.1, true) }
                    NudgeButton("+1 st", Modifier.weight(1f)) { setSemitones(if (snap) st.roundToInt() + 1.0 else st + 1.0, true) }
                }
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Snap slider to whole semitones", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = snap, onCheckedChange = { snap = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (tracker.keepRate) "One setting for all songs (nothing saved per song)" else "Each song remembers its own setting",
                        Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                    )
                    Switch(checked = tracker.keepRate, onCheckedChange = { tracker.updateKeepRate(it) })
                }
            }
        }
    }
}

@Composable
private fun NudgeButton(label: String, modifier: Modifier, tonal: Boolean = false, onClick: () -> Unit) {
    AppButton(onClick, modifier, tonal = tonal, contentPadding = PaddingValues(horizontal = 2.dp, vertical = 8.dp)) {
        Text(label, fontSize = 12.sp, maxLines = 1, softWrap = false)
    }
}

@Composable
fun QueueView(ui: PlayerUi, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val player = ui.player
    val luna = LocalLuna.current
    val items = remember(ui.queueVersion) { List(player.mediaItemCount) { player.getMediaItemAt(it) } }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = ui.currentIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0)))

    Column(modifier.fillMaxSize().padding(if (luna.enabled) 6.dp else 0.dp).raisedPanel()) {
        Row(Modifier.fillMaxWidth().titleBar(), verticalAlignment = Alignment.CenterVertically) {
            ProvideTitleColors {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                Text("Queue (${items.size})", style = titleTextStyle().copy(fontSize = 18.sp))
            }
        }
        LazyColumn(state = listState, modifier = Modifier.weight(1f).padding(if (luna.enabled) 6.dp else 0.dp).sunkenPanel()) {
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
                    colors = rowColors(),
                    modifier = Modifier.clickable { player.seekTo(i, 0L) },
                )
            }
        }
    }
}
