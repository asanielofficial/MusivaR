package com.varispeed.player.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import com.varispeed.player.app
import com.varispeed.player.data.StatsEntity
import com.varispeed.player.data.statsKeyOf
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
    val app = LocalContext.current.app
    val key = statsKeyOf(md.title?.toString().orEmpty(), md.artist?.toString().orEmpty())
    val stats by produceState<StatsEntity?>(null, key) { value = runCatching { app.db.statsDao().get(key) }.getOrNull() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Info") },
        text = {
            Column {
                Text(md.title?.toString().orEmpty(), style = MaterialTheme.typography.titleSmall)
                listOfNotNull(md.artist?.toString(), md.albumTitle?.toString()).filter { it.isNotBlank() }.forEach { Text(it) }
                Text("Plays", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.labelMedium)
                Text(playsText(stats))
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

/** "12 (last 3 Jan 2026, 14:05)" for the Info windows. */
fun playsText(st: StatsEntity?): String {
    val n = st?.playCount ?: 0
    val last = st?.lastPlayed ?: 0L
    if (last <= 0) return n.toString()
    val date = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(last))
    return "$n (last $date)"
}
