package com.varispeed.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.varispeed.player.app
import com.varispeed.player.data.ListeningStats
import com.varispeed.player.data.PlayEntry
import com.varispeed.player.data.Ranked
import com.varispeed.player.data.Song
import com.varispeed.player.data.StatsEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

private class Period(val label: String, val days: Int?)

private val PERIODS = listOf(Period("All time", null), Period("Past year", 365), Period("Past 30 days", 30), Period("Past 7 days", 7))

private fun percent(share: Double): String {
    val t = String.format(Locale.US, "%.1f", share * 100)
    return (if (t.endsWith(".0")) t.dropLast(2) else t) + "%"
}

/** Scrollable "Most played · Artists" list: rank, name, a bar and each artist's share of all plays. */
@Composable
fun MostPlayedArtistsDialog(
    songs: List<Song>,
    stats: Map<String, StatsEntity>,
    onDismiss: () -> Unit,
    onOpenArtist: ((String) -> Unit)? = null,
) {
    val ctx = LocalContext.current
    var period by remember { mutableStateOf(0) }
    val luna = LocalLuna.current
    val log by produceState<List<PlayEntry>>(emptyList()) {
        value = withContext(Dispatchers.IO) { runCatching { ctx.app.playLog.readAll() }.getOrDefault(emptyList()) }
    }
    val rows: List<Ranked> = remember(songs, stats, log, period) {
        val since = PERIODS[period].days?.let { System.currentTimeMillis() - it * 86_400_000L }
        ListeningStats.artistRanking(songs, stats, log, since)
    }
    val total = rows.sumOf { it.plays }.coerceAtLeast(1)
    val bar = MaterialTheme.colorScheme.primary

    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().fillMaxHeight(0.86f)
                .then(if (luna.enabled) Modifier.raisedPanel() else Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh, androidx.compose.foundation.shape.RoundedCornerShape(24.dp)))
                .padding(16.dp),
        ) {
            Text("Most played · Artists · ${PERIODS[period].label}", style = MaterialTheme.typography.titleMedium)
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PERIODS.forEachIndexed { i, p -> AppChoice(p.label, i == period, { period = i }) }
            }
            if (rows.isEmpty()) {
                Text(
                    if (period == 0) "No plays counted yet." else "No plays logged in this period.",
                    Modifier.padding(vertical = 24.dp),
                )
            }
            LazyColumn(Modifier.weight(1f)) {
                itemsIndexed(rows, key = { _, r -> r.title }) { i, r ->
                    Row(
                        Modifier.fillMaxWidth()
                            .then(if (onOpenArtist != null) Modifier.clickable { onOpenArtist(r.title) } else Modifier)
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("${i + 1}", Modifier.width(32.dp), style = MaterialTheme.typography.bodySmall)
                        Column(Modifier.weight(1f)) {
                            Text(r.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                            Box(Modifier.fillMaxWidth().padding(top = 4.dp).height(4.dp).background(bar.copy(alpha = 0.2f))) {
                                Box(Modifier.fillMaxWidth((r.plays.toFloat() / total).coerceIn(0.01f, 1f)).height(4.dp).background(bar))
                            }
                        }
                        Text(
                            "${percent(r.plays.toDouble() / total)}\n${r.plays}×", Modifier.width(60.dp).padding(start = 8.dp),
                            style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End,
                        )
                    }
                }
            }
            AppButton(onClick = onDismiss, Modifier.align(Alignment.End).padding(top = 8.dp)) { Text("Close") }
        }
    }
}
