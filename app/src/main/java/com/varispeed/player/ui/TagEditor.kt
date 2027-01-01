package com.varispeed.player.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.varispeed.player.data.Song
import com.varispeed.player.tags.AudioTags
import com.varispeed.player.tags.TagEdit
import com.varispeed.player.tags.TagInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max

internal fun canWriteFiles(): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()

/** Embedded art is capped at 1200 px and re-encoded as JPEG so files don't balloon. */
suspend fun loadCover(ctx: android.content.Context, uri: Uri): ByteArray? = withContext(Dispatchers.IO) {
    runCatching {
        val bytes = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 1200 && bounds.outHeight / (sample * 2) >= 1200) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })!!
        val big = max(bmp.width, bmp.height)
        val out = if (big > 1200) {
            val f = 1200f / big
            Bitmap.createScaledBitmap(bmp, (bmp.width * f).toInt().coerceAtLeast(1), (bmp.height * f).toInt().coerceAtLeast(1), true)
        } else bmp
        ByteArrayOutputStream().also { out.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
    }.getOrNull()
}

@Composable
fun TagEditorScreen(
    song: Song,
    albumSongs: List<Song>,
    onSave: (edit: TagEdit, coverTargets: List<Song>, done: (String) -> Unit) -> Unit,
    onBack: () -> Unit,
    onMatch: ((List<Song>) -> Unit)? = null,
) {
    val ctx = LocalContext.current
    var allowed by remember { mutableStateOf(canWriteFiles()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { allowed = canWriteFiles() }

    AppBackground(Modifier.pointerInput(Unit) {}) {
        Column(Modifier.systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().titleBar(), verticalAlignment = Alignment.CenterVertically) {
                ProvideTitleColors {
                    TitleIconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                    Text("Edit tags", style = titleTextStyle())
                }
            }
            if (!allowed) {
                Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("To change tags, MusivaR needs permission to modify your audio files. Android asks for this once, under \"All files access\".")
                    AppButton(
                        onClick = {
                            val i = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                            runCatching { ctx.startActivity(i) }.onFailure {
                                ctx.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                            }
                        },
                        Modifier.padding(top = 16.dp), tonal = true,
                    ) { Text("Open settings") }
                }
            } else {
                val info by produceState<TagInfo?>(null, song.path) {
                    value = withContext(Dispatchers.IO) {
                        runCatching { AudioTags.read(File(song.path)) }.getOrNull() ?: TagInfo().also {
                            it.title = song.title; it.artist = song.artist; it.album = song.album
                            if (song.trackNo > 0) it.track = (song.trackNo % 1000).toString()
                        }
                    }
                }
                val loaded = info
                if (loaded == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { AppSpinner() }
                } else {
                    EditorBody(song, loaded, albumSongs, onSave, onBack, onMatch)
                }
            }
        }
    }
}

@Composable
private fun EditorBody(
    song: Song,
    info: TagInfo,
    albumSongs: List<Song>,
    onSave: (TagEdit, List<Song>, (String) -> Unit) -> Unit,
    onBack: () -> Unit,
    onMatch: ((List<Song>) -> Unit)? = null,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf(info.title) }
    var artist by remember { mutableStateOf(info.artist) }
    var album by remember { mutableStateOf(info.album) }
    var albumArtist by remember { mutableStateOf(info.albumArtist) }
    var genre by remember { mutableStateOf(info.genre) }
    var year by remember { mutableStateOf(info.year) }
    var disc by remember { mutableStateOf(info.disc) }
    var track by remember { mutableStateOf(info.track) }
    var newArt by remember { mutableStateOf<ByteArray?>(null) }
    var removeArt by remember { mutableStateOf(false) }
    var wholeAlbum by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            val bytes = loadCover(ctx, uri)
            if (bytes == null) android.widget.Toast.makeText(ctx, "Couldn't read that image", android.widget.Toast.LENGTH_LONG).show()
            else { newArt = bytes; removeArt = false }
        }
    }
    var findingCover by remember { mutableStateOf(false) }
    val preview = remember(newArt) { newArt?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } }

    val edit = TagEdit().apply {
        if (title.trim() != info.title) this.title = title.trim()
        if (artist.trim() != info.artist) this.artist = artist.trim()
        if (album.trim() != info.album) this.album = album.trim()
        if (albumArtist.trim() != info.albumArtist) this.albumArtist = albumArtist.trim()
        if (genre.trim() != info.genre) this.genre = genre.trim()
        if (year.trim() != info.year) this.year = year.trim()
        if (disc.trim() != info.disc) this.disc = disc.trim()
        if (track.trim() != info.track) this.track = track.trim()
        art = newArt
        this.removeArt = removeArt && newArt == null
    }
    val others = albumSongs.filter { it.path != song.path }
    val artChanged = newArt != null || (removeArt && newArt == null)

    if (findingCover) {
        CoverPickerContent(
            initialQuery = "${artist.trim()} ${title.trim()}".trim(),
            confirmLabel = "Use this cover",
            onPick = { newArt = it; removeArt = false; findingCover = false },
            onClose = { findingCover = false },
        )
        return
    }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(song.path.substringAfterLast('/'), style = MaterialTheme.typography.bodySmall)
            if (onMatch != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppButton(onClick = { onMatch(listOf(song)) }, tonal = true) { Text("Match this song online…") }
                    if (albumSongs.size > 1) AppButton(onClick = { onMatch(albumSongs) }, tonal = true) { Text("Match album…") }
                }
                Text("Online matching can fill every tag or just the cover.", style = MaterialTheme.typography.bodySmall)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(96.dp).clip(RoundedCornerShape(6.dp))) {
                    when {
                        preview != null -> Image(preview.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        removeArt -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("No art", style = MaterialTheme.typography.bodySmall) }
                        else -> ArtImage("tag${song.id}", song.uri, song.folder, 96.dp)
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    AppButton(onClick = { picker.launch("image/*") }) { Text("Choose image…") }
                    AppButton(onClick = { findingCover = true }) { Text("Find online…") }
                    AppButton(onClick = { newArt = null; removeArt = true }, enabled = info.hasArt || newArt != null) { Text("Remove art") }
                    if (artChanged) AppButton(onClick = { newArt = null; removeArt = false }) { Text("Undo art change") }
                }
            }
            if (artChanged && others.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppToggle(wholeAlbum, { wholeAlbum = it })
                    Text("Also apply to the other ${others.size} song${if (others.size == 1) "" else "s"} in this album")
                }
            }
            Field("Title", title) { title = it }
            Field("Artist", artist) { artist = it }
            Field("Album", album) { album = it }
            Field("Album artist", albumArtist) { albumArtist = it }
            Field("Genre", genre) { genre = it }
            Field("Year", year) { year = it }
            Field("Disc number", disc) { disc = it }
            Field("Track number", track) { track = it }
        }
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            AppButton(onClick = onBack, enabled = !saving) { Text("Cancel") }
            AppButton(
                onClick = {
                    saving = true
                    onSave(edit, if (wholeAlbum && artChanged) others else emptyList()) { msg ->
                        android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_LONG).show()
                        saving = false
                        if (msg.startsWith("Saved")) onBack()
                    }
                },
                enabled = !edit.isEmpty && !saving && title.isNotBlank(),
                tonal = true,
            ) { Text(if (saving) "Saving…" else "Save") }
        }
    }
}

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit) {
    AppTextField(value, onChange, label)
}

/** Sets the same artist, album, album artist and/or genre on many files at once. A blank field leaves that tag alone. */
@Composable
fun BatchTagDialog(
    count: Int,
    onApply: (artist: String?, album: String?, albumArtist: String?, genre: String?, year: String?, done: (String) -> Unit) -> Unit,
    onDismiss: () -> Unit,
    toast: (String) -> Unit,
) {
    var artist by remember { mutableStateOf("") }
    var album by remember { mutableStateOf("") }
    var albumArtist by remember { mutableStateOf("") }
    var genre by remember { mutableStateOf("") }
    var year by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val allowed = remember { canWriteFiles() }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Edit $count songs") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!allowed) {
                    Text("Tag writing needs \"All files access\". Open Edit tags on a single song once to grant it.")
                } else {
                    Text("Leave a field blank to keep each song's own value.")
                    AppTextField(artist, { artist = it }, "Artist")
                    AppTextField(album, { album = it }, "Album")
                    AppTextField(albumArtist, { albumArtist = it }, "Album artist")
                    AppTextField(genre, { genre = it }, "Genre")
                    AppTextField(year, { year = it }, "Year")
                    Text("Play history follows a song's title and artist, so changing the artist moves its history with it.", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            AppButton(
                onClick = {
                    busy = true
                    onApply(artist.trim().ifEmpty { null }, album.trim().ifEmpty { null }, albumArtist.trim().ifEmpty { null }, genre.trim().ifEmpty { null }, year.trim().ifEmpty { null }) { msg -> toast(msg); onDismiss() }
                },
                enabled = allowed && !busy && (artist.isNotBlank() || album.isNotBlank() || albumArtist.isNotBlank() || genre.isNotBlank() || year.isNotBlank()),
            ) { Text(if (busy) "Saving…" else "Apply") }
        },
        dismissButton = { AppButton(onClick = { if (!busy) onDismiss() }, tonal = true) { Text("Cancel") } },
    )
}
