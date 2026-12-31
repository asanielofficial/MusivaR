package com.varispeed.player.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.automirrored.filled.Notes
import com.varispeed.player.data.splitArtists
import com.varispeed.player.data.EXTRA_ALBUM_ID
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import com.varispeed.player.data.EXTRA_STATS_KEY
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.ui.platform.LocalContext
import com.varispeed.player.app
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
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.media3.common.MediaItem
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

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
/** Compact, non-scrolling player: the cover takes whatever space is left; varispeed lives in a dropdown at the bottom. */
@Composable
fun NowPlaying(
    ui: PlayerUi,
    tracker: PlaybackTracker,
    onSaveQueue: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenAlbum: (Long, String) -> Unit,
    onAddToPlaylist: (String) -> Unit,
    onEditTags: (String) -> Unit,
    onMoreLikeThis: (String) -> Unit,
    onReplaceCover: (path: String, bytes: ByteArray, wholeAlbum: Boolean) -> Unit,
    onClose: () -> Unit,
) {
    val exoPlayer = LocalContext.current.app.player
    var showCover by remember { mutableStateOf(false) }
    var replacingCover by remember { mutableStateOf(false) }
    var loopA by remember { mutableStateOf<Long?>(null) }
    var loopB by remember { mutableStateOf<Long?>(null) }
    var menu by remember { mutableStateOf(false) }
    var pickArtist by remember { mutableStateOf<List<String>?>(null) }
    var showQueue by remember { mutableStateOf(false) }
    var showSleep by remember { mutableStateOf(false) }
    var showLyrics by rememberSaveable { mutableStateOf(false) }
    var showWhy by remember { mutableStateOf(false) }
    val app = LocalContext.current.app
    val timer = app.sleepTimer
    androidx.activity.compose.BackHandler(enabled = showQueue && !showCover) { showQueue = false }
    val player = ui.player
    val luna = LocalLuna.current

    if (replacingCover) {
        ReplaceCoverFlow(
            onApply = { bytes, whole -> replacingCover = false; ui.item?.mediaId?.let { onReplaceCover(it, bytes, whole) } },
            onDismiss = { replacingCover = false },
        )
    }

    AppBackground(Modifier.pointerInput(Unit) {}) {
        if (showCover) {
            val mi = ui.item
            CoverViewer(
                key = mi?.mediaId ?: "", uri = mi?.localConfiguration?.uri, folder = mi?.mediaId?.let { File(it).parent },
                title = mi?.mediaMetadata?.albumTitle?.toString()?.ifBlank { null } ?: mi?.mediaMetadata?.title?.toString() ?: "Cover",
                onClose = { showCover = false },
            )
            return@AppBackground
        }
        if (showQueue) {
            QueueView(ui, onSaveQueue, onBack = { showQueue = false }, modifier = Modifier.systemBarsPadding())
            return@AppBackground
        }

        // A-B loop: jump back to A when playback reaches B. A new song clears it.
        val loopId = ui.item?.mediaId
        LaunchedEffect(loopId) { loopA = null; loopB = null }
        LaunchedEffect(loopA, loopB) {
            val a = loopA; val b = loopB
            if (a != null && b != null) while (true) {
                if (player.currentPosition >= b) player.seekTo(a)
                delay(80)
            }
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
                    TitleIconButton(onClick = onClose) { Icon(Icons.Filled.KeyboardArrowDown, "Close") }
                    Text("Now playing", Modifier.weight(1f), style = titleTextStyle().copy(fontSize = 18.sp))
                    val favKey = remember(ui.currentIndex, ui.queueVersion) {
                        player.currentMediaItem?.mediaMetadata?.extras?.getString(EXTRA_STATS_KEY)
                    }
                    if (favKey != null) {
                        val fav = favKey in app.favorites.keys
                        TitleIconButton(onClick = { app.favorites.toggle(favKey) }) {
                            Icon(
                                Icons.Filled.Favorite, if (fav) "Remove from favorites" else "Add to favorites",
                                tint = if (fav) MaterialTheme.colorScheme.error else LocalContentColor.current.copy(alpha = 0.45f),
                            )
                        }
                    }
                    if (app.settings.npShowLyricsButton) TitleIconButton(onClick = { showLyrics = !showLyrics }) {
                        Icon(
                            Icons.AutoMirrored.Filled.Notes, "Lyrics",
                            tint = if (showLyrics) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                        )
                    }
                    if (app.together.active) TitleIconButton(onClick = { app.together.showDialog = true }) {
                        Icon(Icons.Filled.Group, "Listen together")
                    }
                    if (app.settings.npShowSleepButton) TitleIconButton(onClick = { showSleep = true }) { Icon(Icons.Filled.Bedtime, "Sleep timer") }
                    TitleIconButton(onClick = { showQueue = true }) { Icon(Icons.AutoMirrored.Filled.QueueMusic, "Queue") }
                    Box {
                        TitleIconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Listen together…") }, onClick = { menu = false; app.together.showDialog = true })
                            DropdownMenuItem(
                                text = { Text("Add to playlist…") },
                                enabled = loopId != null,
                                onClick = { menu = false; loopId?.let(onAddToPlaylist) },
                            )
                            DropdownMenuItem(
                                text = { Text("Edit tags…") },
                                enabled = loopId != null,
                                onClick = { menu = false; loopId?.let(onEditTags) },
                            )
                            DropdownMenuItem(
                                text = { Text("Add similar songs to queue") },
                                enabled = loopId != null,
                                onClick = { menu = false; loopId?.let(onMoreLikeThis) },
                            )
                            DropdownMenuItem(
                                text = { Text("Info") },
                                enabled = ui.item != null,
                                onClick = { menu = false; showWhy = true },
                            )
                            DropdownMenuItem(
                                text = { Text("Loop: set start (A) here") },
                                onClick = { menu = false; loopA = player.currentPosition; if ((loopB ?: 0L) <= player.currentPosition) loopB = null },
                            )
                            DropdownMenuItem(
                                text = { Text("Loop: set end (B) here") },
                                enabled = loopA != null && player.currentPosition > (loopA ?: 0L),
                                onClick = { menu = false; loopB = player.currentPosition },
                            )
                            if (loopA != null) DropdownMenuItem(text = { Text("Loop: clear") }, onClick = { menu = false; loopA = null; loopB = null })
                        }
                    }
                }
            }

            BoxWithConstraints(
                Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.dp).pointerInput(Unit) {
                    var total = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { total = 0f },
                        onDragEnd = {
                            if (app.settings.swipeSkip) {
                                if (total < -120f) exoPlayer.seekToNextMediaItem()
                                else if (total > 120f) exoPlayer.seekToPreviousMediaItem()
                            }
                            total = 0f
                        },
                        onDragCancel = { total = 0f },
                        onHorizontalDrag = { change, dx -> change.consume(); total += dx },
                    )
                },
                contentAlignment = Alignment.Center,
            ) {
                val side = minOf(maxWidth, maxHeight) * (app.settings.npCoverPercent.coerceIn(40, 100) / 100f)
                if (showLyrics) LyricsView(ui)
                else ui.item?.let { mi ->
                    ArtImage(
                        key = mi.mediaId,
                        uri = mi.localConfiguration?.uri,
                        folder = File(mi.mediaId).parent,
                        size = side,
                        loadSize = 320.dp,
                        modifier = Modifier.combinedClickable(
                            onClick = { showCover = true },
                            onLongClick = { replacingCover = true },
                        ),
                    )
                }
            }

            val md = ui.item?.mediaMetadata
            Text(
                md?.title?.toString() ?: "Nothing playing",
                style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            // Artist and album are links: tap to open that artist / album (a picker when the tag lists several artists).
            val artistName = md?.artist?.toString().orEmpty()
            val albumName = md?.albumTitle?.toString().orEmpty()
            val albumId = md?.extras?.getLong(EXTRA_ALBUM_ID, -1L) ?: -1L
            val linkStyle = MaterialTheme.typography.bodyMedium.copy(textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    artistName, Modifier.weight(1f, fill = false).clickable(enabled = artistName.isNotEmpty()) {
                        val list = splitArtists(artistName, app.settings.artistSeparators)
                        if (list.size > 1) pickArtist = list else onOpenArtist(list.firstOrNull() ?: artistName)
                    },
                    style = linkStyle, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text("  ·  ", style = MaterialTheme.typography.bodyMedium)
                Text(
                    albumName, Modifier.weight(1f, fill = false).clickable(enabled = albumId >= 0 && albumName.isNotEmpty()) {
                        onOpenAlbum(albumId, albumName)
                    },
                    style = linkStyle, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }

            if (timer.active) {
                Text(
                    if (timer.endMode != null) "Sleep timer: end of ${timer.endMode?.label}" else "Sleep timer: ${formatTime(timer.remainingMs)} left",
                    style = MaterialTheme.typography.labelMedium,
                )
            }

            // Seek bar: time, slider, time on one row.
            var drag by remember { mutableStateOf<Float?>(null) }
            val dur = ui.durationMs.coerceAtLeast(1L)
            val frac = drag ?: (ui.positionMs.toFloat() / dur).coerceIn(0f, 1f)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (app.settings.npShowSeekTimes) Text(formatTime((frac * dur).toLong()), Modifier.width(46.dp).clickable { app.settings.timeRemaining = !app.settings.timeRemaining }, style = MaterialTheme.typography.labelMedium)
                AppSeekBar(
                    fraction = frac,
                    onChange = { drag = it },
                    onFinish = {
                        drag?.let { player.seekTo((it * dur).toLong()) }
                        drag = null
                    },
                    modifier = Modifier.weight(1f),
                    markA = loopA?.let { it.toFloat() / dur },
                    markB = loopB?.let { it.toFloat() / dur },
                )
                if (app.settings.npShowSeekTimes) Text(
                    if (app.settings.timeRemaining) "-" + formatTime((ui.durationMs - (frac * dur).toLong()).coerceAtLeast(0L)) else formatTime(ui.durationMs),
                    Modifier.width(46.dp).clickable { app.settings.timeRemaining = !app.settings.timeRemaining },
                    style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.End,
                )
            }
            if (loopA != null) {
                Text(
                    "Loop ${formatTime(loopA ?: 0L)} – " + (loopB?.let { formatTime(it) } ?: "set end (B) in the menu"),
                    Modifier.fillMaxWidth(), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center,
                )
            }

            // Transport
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                if (app.settings.npShowShuffleRepeat) AppIconButton(onClick = { com.varispeed.player.playback.QueueOps.toggleShuffle(exoPlayer) }, selected = ui.shuffle) {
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
                if (app.settings.npShowShuffleRepeat) AppIconButton(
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

            if (app.settings.npShowEffects) EffectsDropdown(ui, tracker)
        }
    }
    if (showSleep) SleepTimerDialog(timer, app.settings) { showSleep = false }
    if (showWhy && ui.currentIndex in 0 until exoPlayer.mediaItemCount) SongInfoDialog(exoPlayer, ui.currentIndex, onLocate = { app.pendingLocate = it; showWhy = false }) { showWhy = false }
    pickArtist?.let { list ->
        AlertDialog(
            onDismissRequest = { pickArtist = null },
            title = { Text("Open artist") },
            text = {
                Column {
                    list.forEach { a ->
                        Text(
                            a,
                            Modifier.fillMaxWidth().clickable { pickArtist = null; onOpenArtist(a) }.padding(vertical = 12.dp),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            },
            confirmButton = { AppButton(onClick = { pickArtist = null }, tonal = true) { Text("Cancel") } },
        )
    }
}

/**
 * Varispeed: one control, speed and pitch together. Collapsed it shows the current setting;
 * tap to open the slider and nudge buttons.
 */
@Composable
fun EffectsDropdown(ui: PlayerUi, tracker: PlaybackTracker) {
    var open by rememberSaveable { mutableStateOf(false) }
    var fxTab by rememberSaveable { mutableStateOf(0) }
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
            Text("Effects", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text("%+.2f st   ×%.4f".format(shownSt, shownRate), style = MaterialTheme.typography.bodyMedium)
            Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, if (open) "Collapse" else "Expand")
        }
        AnimatedVisibility(open) {
            Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp)) {
                AppTabs(listOf("Varispeed", "EQ", "Reverb", "Output"), fxTab, { fxTab = it }, Modifier.padding(bottom = 6.dp))
                if (fxTab != 0) {
                    Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                        when (fxTab) {
                            1 -> EqControls()
                            2 -> ReverbControls()
                            else -> OutputControls()
                        }
                    }
                    return@Column
                }
                // Tuning reference, A4 = 440 Hz: what a 440 Hz tone becomes at the current setting.
                Text(
                    "%+.0f ¢  ·  A4 = %.1f Hz".format(shownSt * 100.0, 440.0 * shownRate),
                    Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                )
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
                // Input gain lives here too (it is the same setting as in the EQ tab), so it is one tap away while listening.
                val fxApp = LocalContext.current.app
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        FxSlider("Input gain (boost)", fxApp.settings.inGainDb, -12..24, " dB") {
                            fxApp.settings.inGainDb = it
                            fxApp.effects.load(fxApp.settings)
                        }
                    }
                    if (fxApp.settings.inGainDb != 0) NudgeButton("0", Modifier.width(44.dp), tonal = true) {
                        fxApp.settings.inGainDb = 0
                        fxApp.effects.load(fxApp.settings)
                    }
                }
                ToggleRow("Snap slider to whole semitones", snap, { snap = it })
                ToggleRow(
                    "Each song remembers its own speed",
                    !tracker.keepRate, { tracker.updateKeepRate(!it) },
                    "Off: one varispeed setting for every song.",
                )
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

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun QueueView(ui: PlayerUi, onSaveQueue: (String) -> Unit, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val player = ui.player
    val luna = LocalLuna.current
    val queueApp = LocalContext.current.app
    val exo = queueApp.player
    val items = remember(ui.queueVersion) { List(player.mediaItemCount) { player.getMediaItemAt(it) } }
    // With shuffle on the list is in play order, so you see what comes next; otherwise it is the queue order.
    val order: List<Int> = remember(ui.queueVersion, ui.shuffle) {
        if (!ui.shuffle || items.isEmpty()) items.indices.toList()
        else {
            val tl = player.currentTimeline
            val out = ArrayList<Int>()
            var i = tl.getFirstWindowIndex(true)
            while (i != androidx.media3.common.C.INDEX_UNSET && out.size < items.size) {
                out.add(i); i = tl.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, true)
            }
            if (out.size == items.size) out else items.indices.toList()
        }
    }
    /** Moves the song at list position [from] to position [to]; in shuffle order this edits the shuffle order. */
    fun moveRow(from: Int, to: Int) {
        if (from == to || from !in order.indices || to !in order.indices) return
        if (ui.shuffle) {
            val m = order.toMutableList()
            m.add(to, m.removeAt(from))
            exo.setShuffleOrder(androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder(m.toIntArray(), System.nanoTime()))
        } else player.moveMediaItem(from, to)
    }
    val curPos = order.indexOf(ui.currentIndex).coerceAtLeast(0)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = curPos.coerceIn(0, (items.size - 1).coerceAtLeast(0)))
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    var dragFrom by remember { mutableStateOf(-1) }   // list position being dragged, -1 when idle
    var dragDy by remember { mutableStateOf(0f) }
    var rowH by remember { mutableStateOf(1f) }
    val dragTo = if (dragFrom < 0) -1 else (dragFrom + Math.round(dragDy / rowH)).coerceIn(0, (items.size - 1).coerceAtLeast(0))
    // While a row is held near the top or bottom edge, scroll the list; dragDy grows by what was scrolled so the row stays under the finger.
    LaunchedEffect(dragFrom >= 0) {
        while (dragFrom >= 0) {
            androidx.compose.runtime.withFrameNanos { }
            val info = listState.layoutInfo
            val row = info.visibleItemsInfo.firstOrNull { it.index == dragFrom } ?: continue
            val centre = row.offset + row.size / 2f + dragDy
            val edge = row.size * 1.3f
            val top = info.viewportStartOffset + edge
            val bottom = info.viewportEndOffset - edge
            val speed = when {
                centre < top -> -((top - centre) / edge).coerceIn(0f, 1f) * 28f
                centre > bottom -> ((centre - bottom) / edge).coerceIn(0f, 1f) * 28f
                else -> 0f
            }
            if (speed != 0f) dragDy += listState.scrollBy(speed)
        }
    }
    // Searching the queue: rows keep their real position numbers; reordering is switched off while a search is active.
    var filter by remember { mutableStateOf("") }
    val visible: List<Pair<Int, Int>> = remember(order, items, filter) {
        val tokens = com.varispeed.player.data.normalizeForSearch(filter).split(' ').filter { it.isNotEmpty() }
        order.mapIndexed { pos, idx -> pos to idx }.filter { (_, idx) ->
            tokens.isEmpty() || com.varispeed.player.data.matchesAll(
                com.varispeed.player.data.normalizeForSearch(
                    items[idx].mediaMetadata.let { "${it.title} ${it.artist} ${it.albumTitle}" },
                ),
                tokens,
            )
        }
    }
    var jumpTo by remember { mutableStateOf(-1) }
    LaunchedEffect(jumpTo, filter) {
        if (jumpTo >= 0 && filter.isBlank()) {
            listState.scrollToItem(jumpTo.coerceIn(0, (items.size - 1).coerceAtLeast(0)))
            jumpTo = -1
        }
    }
    // Removed songs can be brought back for a few seconds; rows can also be ticked to remove several at once.
    var undo by remember { mutableStateOf<List<Pair<Int, MediaItem>>?>(null) }
    var sel by remember { mutableStateOf<Set<Int>>(emptySet()) }
    val blockList = LocalContext.current.app.blockList
    fun removeIdx(list: List<Int>) {
        val idxs = list.distinct().filter { it in 0 until player.mediaItemCount }.sorted()
        if (idxs.isEmpty()) return
        undo = idxs.map { it to player.getMediaItemAt(it) }
        idxs.reversed().forEach { player.removeMediaItem(it) }
        sel = emptySet()
    }
    LaunchedEffect(undo) { if (undo != null) { kotlinx.coroutines.delay(8000); undo = null } }
    var whyIdx by remember { mutableStateOf(-1) }
    var headerMenu by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    var showQueues by remember { mutableStateOf(false) }
    val queues = LocalContext.current.app.queues
    if (showQueues) QueuesDialog { showQueues = false }

    Column(modifier.fillMaxSize().padding(if (luna.enabled) 6.dp else 0.dp).raisedPanel()) {
        Row(Modifier.fillMaxWidth().titleBar(), verticalAlignment = Alignment.CenterVertically) {
            ProvideTitleColors {
                TitleIconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                Row(Modifier.weight(1f).clickable { showQueues = true }, verticalAlignment = Alignment.CenterVertically) {
                    val lengthOf = { idxs: Iterable<Int> -> idxs.sumOf { i -> items.getOrNull(i)?.mediaMetadata?.durationMs ?: 0L } }
                    Text(
                        if (sel.isNotEmpty()) "${sel.size} selected · ${formatTime(lengthOf(sel))}"
                        else "${queues.activeName} (${items.size} · ${formatTime(lengthOf(items.indices))})",
                        Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = titleTextStyle().copy(fontSize = 18.sp),
                    )
                    Icon(Icons.Filled.ExpandMore, "Switch queue")
                }
                Box {
                    TitleIconButton(onClick = { headerMenu = true }) { Icon(Icons.Filled.MoreVert, "Queue options") }
                    DropdownMenu(expanded = headerMenu, onDismissRequest = { headerMenu = false }) {
                        DropdownMenuItem(text = { Text("Queues…") }, onClick = { headerMenu = false; showQueues = true })
                        DropdownMenuItem(text = { Text("Save as playlist…") }, onClick = { headerMenu = false; naming = true })
                        DropdownMenuItem(
                            text = { Text("Clear upcoming songs") },
                            onClick = {
                                headerMenu = false
                                // Upcoming = everything after the current song in the order shown; remove from the end so indices stay valid.
                                removeIdx(order.drop(curPos + 1))
                            },
                        )
                    }
                }
            }
        }
        SearchField(
            filter, { filter = it }, "Search this queue",
            Modifier.fillMaxWidth().padding(horizontal = if (luna.enabled) 6.dp else 8.dp, vertical = 4.dp),
        )
        val filtering = filter.isNotBlank()
        if (filtering && visible.isEmpty()) NoMatches()
        LazyColumn(state = listState, modifier = Modifier.weight(1f).padding(if (luna.enabled) 6.dp else 0.dp).sunkenPanel()) {
            itemsIndexed(visible, key = { _, v -> items[v.second].mediaId + "#" + v.second }) { _, v ->
                val pos = v.first
                val idx = v.second
                val mi = items[idx]
                var menu by remember { mutableStateOf(false) }
                // Other rows slide aside while one is dragged: those between the old and new place shift by one row.
                val shift = when {
                    dragFrom < 0 || pos == dragFrom -> 0f
                    dragFrom < pos && pos <= dragTo -> -rowH
                    dragTo <= pos && pos < dragFrom -> rowH
                    else -> 0f
                }
                val animShift by androidx.compose.animation.core.animateFloatAsState(shift, label = "rowShift")
                val dragging = pos == dragFrom
                var swipeX by remember(items[idx].mediaId, idx) { mutableStateOf(0f) }
                val swipeAnim by androidx.compose.animation.core.animateFloatAsState(swipeX, label = "swipe")
                ListItem(
                    headlineContent = { Text(mi.mediaMetadata.title?.toString() ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = {
                        val len = mi.mediaMetadata.durationMs?.takeIf { it > 0 }?.let { " · " + formatTime(it) }.orEmpty()
                        Text((mi.mediaMetadata.artist?.toString() ?: "") + len, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    leadingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // Long-press the handle and drag to reorder.
                            Icon(
                                Icons.Filled.DragHandle, "Drag to reorder",
                                Modifier.size(28.dp).pointerInput(order, pos) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = {
                                            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                            if (filter.isBlank()) { dragFrom = pos; dragDy = 0f }
                                        },
                                        onDrag = { change, amount -> change.consume(); dragDy += amount.y },
                                        onDragEnd = {
                                            val wasDragging = dragFrom >= 0
                                            // Read the drag state now: the pointer-input block outlives recompositions, so a value computed
                                            // during composition would be the one from before the drag started (-1) and nothing would move.
                                            val to = (dragFrom + Math.round(dragDy / rowH)).coerceIn(0, (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0))
                                            dragFrom = -1; dragDy = 0f
                                            if (wasDragging) moveRow(pos, to)
                                        },
                                        onDragCancel = { dragFrom = -1; dragDy = 0f },
                                    )
                                },
                            )
                            Box(Modifier.width(28.dp), contentAlignment = Alignment.Center) {
                                if (idx == ui.currentIndex) Icon(Icons.Filled.PlayArrow, "Current", tint = MaterialTheme.colorScheme.primary)
                                else Text("${pos + 1}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    },
                    trailingContent = {
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(
                                    text = { Text("Play next") },
                                    onClick = {
                                        menu = false
                                        if (pos != curPos) moveRow(pos, if (pos > curPos) curPos + 1 else curPos)
                                    },
                                )
                                DropdownMenuItem(text = { Text("Move up") }, onClick = { menu = false; moveRow(pos, pos - 1) })
                                DropdownMenuItem(text = { Text("Move down") }, onClick = { menu = false; moveRow(pos, pos + 1) })
                                DropdownMenuItem(text = { Text("Remove") }, onClick = { menu = false; removeIdx(listOf(idx)) })
                                DropdownMenuItem(text = { Text("Select") }, onClick = { menu = false; sel = sel + idx })
                                DropdownMenuItem(text = { Text("Info") }, onClick = { menu = false; whyIdx = idx })
                                DropdownMenuItem(
                                    text = { Text("Never play this song") },
                                    onClick = { menu = false; blockList.block(mi); removeIdx(listOf(idx)) },
                                )
                            }
                        }
                    },
                    colors = rowColors(idx in sel),
                    modifier = Modifier
                        .onSizeChanged { rowH = it.height.coerceAtLeast(1).toFloat() }
                        .pointerInput(idx, sel.isEmpty()) {
                            if (sel.isEmpty()) detectHorizontalDragGestures(
                                onDragEnd = {
                                    if (kotlin.math.abs(swipeX) > size.width * 0.35f) { removeIdx(listOf(idx)) } else swipeX = 0f
                                },
                                onDragCancel = { swipeX = 0f },
                                onHorizontalDrag = { change, dx -> if (dragFrom < 0) { change.consume(); swipeX += dx } },
                            )
                        }
                        .graphicsLayer {
                            translationY = if (dragging) dragDy else animShift
                            translationX = swipeAnim
                            alpha = (if (dragging) 0.8f else 1f) * (1f - (kotlin.math.abs(swipeAnim) / (size.width.coerceAtLeast(1f))).coerceIn(0f, 0.8f))
                        }
                        .zIndex(if (dragging) 1f else 0f)
                        // While searching, a tap shows the song in the full queue (without playing it); otherwise it plays.
                        .pickedLook(idx in sel)
                        .combinedClickable(
                            onClick = {
                                if (sel.isNotEmpty()) sel = if (idx in sel) sel - idx else sel + idx
                                else if (filter.isNotBlank()) { jumpTo = pos; filter = "" } else player.seekTo(idx, 0L)
                            },
                            onLongClick = { sel = if (idx in sel) sel - idx else sel + idx },
                        ),
                )
            }
        }
        if (sel.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().raisedPanel().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${sel.size} selected", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                AppButton(onClick = { removeIdx(sel.toList()) }) { Text("Remove") }
                AppButton(onClick = { sel.forEach { blockList.block(player.getMediaItemAt(it)) }; removeIdx(sel.toList()) }, tonal = true) { Text("Never play") }
                AppButton(onClick = { sel = items.indices.toSet() }, tonal = true) { Text("All") }
                AppButton(onClick = { sel = emptySet() }, tonal = true) { Text("✕") }
            }
        }
        undo?.let { u ->
            Row(Modifier.fillMaxWidth().raisedPanel().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (u.size == 1) "Removed ${u[0].second.mediaMetadata.title ?: "song"}" else "Removed ${u.size} songs", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                AppButton(onClick = {
                    u.forEach { (i, item) -> player.addMediaItem(i.coerceAtMost(player.mediaItemCount), item) }
                    undo = null
                }) { Text("Undo") }
            }
        }
    }
    if (whyIdx in 0 until player.mediaItemCount) SongInfoDialog(player, whyIdx, onLocate = { queueApp.pendingLocate = it; whyIdx = -1 }) { whyIdx = -1 }
    if (naming) NameDialog("Save queue as playlist", onConfirm = { onSaveQueue(it); naming = false }, onDismiss = { naming = false })
}
