package com.varispeed.player.ui

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Full-screen cover with a Save button that writes the image to Pictures/MusivaR. */
@Composable
fun CoverViewer(key: String, uri: Uri?, folder: String?, title: String, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    BackHandler(onBack = onClose)
    val bitmap by produceState<Bitmap?>(initialValue = null, key, ArtCache.version) {
        value = if (uri == null) null else ArtCache.get(ctx.applicationContext, key, uri, folder, 1600)
    }
    var message by remember { mutableStateOf<String?>(null) }

    AppBackground(Modifier.pointerInput(Unit) {}) {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().titleBar(), verticalAlignment = Alignment.CenterVertically) {
                ProvideTitleColors {
                    TitleIconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                    Text(title, Modifier.weight(1f), style = titleTextStyle(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                val b = bitmap
                if (b != null) Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                else Text("No cover art", style = MaterialTheme.typography.bodyMedium)
            }
            message?.let { Text(it, Modifier.fillMaxWidth().padding(horizontal = 12.dp), style = MaterialTheme.typography.bodySmall) }
            AppButton(
                onClick = {
                    val b = bitmap ?: return@AppButton
                    scope.launch {
                        message = withContext(Dispatchers.IO) {
                            runCatching { saveCoverToPictures(ctx.applicationContext, b, title) }
                                .fold({ "Saved to $it" }, { "Could not save: ${it.message ?: it.javaClass.simpleName}" })
                        }
                    }
                },
                enabled = bitmap != null,
                tonal = true,
                modifier = Modifier.fillMaxWidth().padding(12.dp),
            ) { Text("Save image") }
        }
    }
}

/** Writes [bitmap] as a JPEG into Pictures/MusivaR and returns where it went. */
fun saveCoverToPictures(ctx: Context, bitmap: Bitmap, name: String): String {
    val safe = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifEmpty { "cover" }.take(80)
    val file = "$safe.jpg"
    if (Build.VERSION.SDK_INT >= 29) {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, file)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/MusivaR")
        }
        val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: error("could not create the file")
        ctx.contentResolver.openOutputStream(uri)!!.use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        return "Pictures/MusivaR/$file"
    }
    val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "MusivaR").apply { mkdirs() }
    val out = File(dir, file)
    out.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
    android.media.MediaScannerConnection.scanFile(ctx, arrayOf(out.absolutePath), null, null)
    return "Pictures/MusivaR/$file"
}

/** After holding the cover: pick an image, then choose whether it goes on this song or the whole album. */
@Composable
fun ReplaceCoverFlow(onApply: (bytes: ByteArray, wholeAlbum: Boolean) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var bytes by remember { mutableStateOf<ByteArray?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) { onDismiss(); return@rememberLauncherForActivityResult }
        scope.launch {
            val b = loadCover(ctx, uri)
            if (b == null) {
                android.widget.Toast.makeText(ctx, "Couldn't read that image", android.widget.Toast.LENGTH_LONG).show()
                onDismiss()
            } else bytes = b
        }
    }
    androidx.compose.runtime.LaunchedEffect(Unit) { picker.launch("image/*") }
    val b = bytes ?: return
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Replace cover") },
        text = { Text("Put the new image on this song only, or on every song of the album?") },
        confirmButton = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                AppButton(onClick = { onApply(b, true) }, Modifier.fillMaxWidth()) { Text("Whole album") }
                AppButton(onClick = { onApply(b, false) }, Modifier.fillMaxWidth(), tonal = true) { Text("This song") }
                AppButton(onClick = onDismiss, Modifier.fillMaxWidth(), tonal = true) { Text("Cancel") }
            }
        },
    )
}
