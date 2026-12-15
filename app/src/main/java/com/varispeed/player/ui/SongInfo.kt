package com.varispeed.player.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player

/** File details for a queue item. Tapping the path opens its folder in the Files tab. */
@Composable
fun SongInfoDialog(player: Player, index: Int, onLocate: (folder: String) -> Unit, onDismiss: () -> Unit) {
    val item = player.getMediaItemAt(index)
    val md = item.mediaMetadata
    val id = item.mediaId
    val online = id.startsWith("ytm:") || id.startsWith("http")
    val folder = id.substringBeforeLast('/', "")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Info") },
        text = {
            Column {
                Text(md.title?.toString().orEmpty(), style = MaterialTheme.typography.titleSmall)
                listOfNotNull(md.artist?.toString(), md.albumTitle?.toString()).filter { it.isNotBlank() }.forEach { Text(it) }
                if (online) {
                    Text("Online track", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.labelMedium)
                    Text(id)
                } else {
                    Text("File name", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.labelMedium)
                    Text(id.substringAfterLast('/'))
                    Text("Path (tap to show in Files)", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.labelMedium)
                    Text(
                        id, color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline,
                        modifier = Modifier.clickable(enabled = folder.isNotEmpty()) { onLocate(folder) },
                    )
                }
            }
        },
        confirmButton = { AppButton(onClick = onDismiss) { Text("Close") } },
    )
}
