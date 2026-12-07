package com.varispeed.player.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.varispeed.player.app
import com.varispeed.player.data.EXTRA_STATS_KEY
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Works out, from your own listening history and the queue, why the song at [index] is where it is. Every line is a plain fact. */
private suspend fun explain(app: com.varispeed.player.VarispeedApp, player: Player, index: Int): List<String> = withContext(Dispatchers.Default) {
    val out = ArrayList<String>()
    val item: MediaItem = player.getMediaItemAt(index)
    val md = item.mediaMetadata
    val key = item.mediaMetadata.extras?.getString(EXTRA_STATS_KEY) ?: item.mediaId
    val now = System.currentTimeMillis()
    val zone = ZoneId.systemDefault()

    // How it got here.
    val total = player.mediaItemCount
    val cur = player.currentMediaItemIndex
    val queue = app.queues.activeName
    val shuffled = player.shuffleModeEnabled
    out += "It is song ${index + 1} of $total in the queue \"$queue\"" + if (shuffled) ", and shuffle is on, so its place in the order is random." else "."
    if (!shuffled && index > 0) {
        val prev = player.getMediaItemAt(index - 1).mediaMetadata
        val sameAlbum = !md.albumTitle.isNullOrBlank() && md.albumTitle.toString().equals(prev.albumTitle?.toString(), true)
        val sameArtist = !md.artist.isNullOrBlank() && md.artist.toString().equals(prev.artist?.toString(), true)
        if (sameAlbum && md.trackNumber != null && prev.trackNumber != null && md.trackNumber == prev.trackNumber!! + 1) {
            out += "It follows \"${prev.title}\" on the same album, in track order."
        } else if (sameAlbum) out += "It is from the same album as the song before it (\"${prev.title}\")."
        else if (sameArtist) out += "It is by the same artist as the song before it (\"${prev.title}\")."
    }
    if (index == cur) out += "It is playing now."
    else if (index == cur + 1 || (shuffled && index == player.nextMediaItemIndex)) out += "It is next up."

    // Your history with it.
    val st = app.db.statsDao().get(key)
    val plays = app.playLog.readAll().filter { it.key == key }
    val skips = app.skipLog.readAll().count { it.key == key }
    val count = st?.playCount ?: plays.size
    if (count == 0) out += "You haven't played it before, so there is no history for it yet."
    else {
        out += "You have played it $count ${if (count == 1) "time" else "times"}."
        val last = st?.lastPlayed?.takeIf { it > 0 } ?: plays.maxOfOrNull { it.at }
        if (last != null) {
            val days = ChronoUnit.DAYS.between(Instant.ofEpochMilli(last).atZone(zone).toLocalDate(), Instant.ofEpochMilli(now).atZone(zone).toLocalDate())
            out += when {
                days <= 0L -> "You played it earlier today."
                days == 1L -> "You last played it yesterday."
                days < 60 -> "You last played it $days days ago."
                else -> "You last played it ${days / 30} months ago" + if (count >= 5) " — it used to be a regular." else "."
            }
        }
        val recent = plays.count { now - it.at < 30L * 86_400_000 }
        if (recent >= 3) out += "$recent of those plays were in the last 30 days."
        val hourNow = Instant.ofEpochMilli(now).atZone(zone).hour
        val nearHour = plays.count { val h = Instant.ofEpochMilli(it.at).atZone(zone).hour; minOf(Math.floorMod(h - hourNow, 24), Math.floorMod(hourNow - h, 24)) <= 1 }
        if (plays.size >= 4 && nearHour * 3 >= plays.size) out += "You often play it around this time of day."
    }
    if (skips > 0) out += "You have skipped it $skips ${if (skips == 1) "time" else "times"}." else if (count >= 5) out += "You have never skipped it."
    if (app.favorites.isFav(key)) out += "It is one of your favourites."
    if (app.blockList.isBlocked(item)) out += "It is on your blocked list, so it will be skipped."
    out
}

@Composable
fun WhySongDialog(player: Player, index: Int, title: String, onDismiss: () -> Unit) {
    val app = LocalContext.current.app
    val lines by produceState<List<String>?>(null, index) { value = runCatching { explain(app, player, index) }.getOrElse { listOf("Couldn't work that out: ${it.message}") } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Why this song?") },
        text = {
            Column {
                Text(title, style = MaterialTheme.typography.titleSmall)
                val l = lines
                if (l == null) Text("Looking…", Modifier.padding(top = 8.dp))
                else l.forEach { Text("• $it", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
