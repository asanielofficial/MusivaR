package com.varispeed.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.varispeed.player.app
import com.varispeed.player.data.ListeningStats
import com.varispeed.player.data.Ranked
import com.varispeed.player.data.Song
import com.varispeed.player.data.StatsEntity
import com.varispeed.player.data.StatsSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

private fun duration(ms: Long): String {
    val hours = ms / 3_600_000.0
    return if (hours >= 48) String.format(Locale.US, "%.1f days", hours / 24) else String.format(Locale.US, "%.1f hours", hours)
}

@Composable
fun StatsScreen(
    songs: List<Song>,
    stats: Map<String, StatsEntity>,
    onPlay: (List<Song>, Int) -> Unit,
    onBack: () -> Unit,
    onOpenArtist: ((String) -> Unit)? = null,
) {
    val ctx = LocalContext.current
    var showArtists by remember { mutableStateOf(false) }
    val summary by produceState<StatsSummary?>(null, songs, stats) {
        value = withContext(Dispatchers.Default) { ListeningStats.compute(songs, stats, ctx.app.playLog.readAll()) }
    }

    val skips by produceState<List<com.varispeed.player.data.Ranked>>(emptyList(), songs) {
        value = withContext(Dispatchers.Default) { ListeningStats.mostSkipped(songs, ctx.app.skipLog.readAll()) }
    }
    val logYears by produceState<List<Int>>(emptyList()) {
        value = withContext(Dispatchers.Default) { ListeningStats.years(ctx.app.playLog.readAll()) }
    }
    var year by remember { mutableStateOf<Int?>(null) }
    val recap by produceState<com.varispeed.player.data.YearRecap?>(null, songs, year, logYears) {
        val y = year ?: logYears.firstOrNull()
        value = if (y == null) null else withContext(Dispatchers.Default) { ListeningStats.yearRecap(songs, ctx.app.playLog.readAll(), y) }
    }

    AppBackground(Modifier.pointerInput(Unit) {}) {
        Column(Modifier.systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().titleBar(), verticalAlignment = Alignment.CenterVertically) {
                ProvideTitleColors {
                    TitleIconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                    Text("Listening stats", style = titleTextStyle())
                }
            }
            if (showArtists) MostPlayedArtistsDialog(songs, stats, onDismiss = { showArtists = false }, onOpenArtist = onOpenArtist?.let { f -> { a: String -> showArtists = false; f(a) } })
            val s = summary
            if (s == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { AppSpinner() }
            } else {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
                    Overview(s)
                    recap?.let { r ->
                        Section("Your ${r.year}") {
                            if (logYears.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                logYears.take(4).forEach { y -> AppChoice("$y", y == r.year, { year = y }) }
                            }
                            Text("${r.plays} plays · ${r.songsPlayed} different songs · ${r.newSongs} new to you", style = MaterialTheme.typography.titleSmall)
                            Text("About ${duration(r.listenedMs)} of listening", style = MaterialTheme.typography.bodyMedium)
                            r.topSongs.firstOrNull()?.let { Text("Song of the year: ${it.title} (${it.subtitle}), ${it.plays}×", style = MaterialTheme.typography.bodyMedium) }
                            r.topArtists.firstOrNull()?.let { Text("Artist of the year: ${it.title}, ${it.plays} plays", style = MaterialTheme.typography.bodyMedium) }
                            r.topAlbum?.let { Text("Album of the year: ${it.title}, ${it.plays} plays", style = MaterialTheme.typography.bodyMedium) }
                            r.topMonth?.let { Text("Busiest month: ${it.first} (${it.second} plays)", style = MaterialTheme.typography.bodyMedium) }
                            r.busiestDay?.let { Text("Busiest day: ${it.date} (${it.plays} plays)", style = MaterialTheme.typography.bodyMedium) }
                            if (r.longestStreak > 1) Text("Longest streak: ${r.longestStreak} days in a row", style = MaterialTheme.typography.bodyMedium)
                            Text("Built from the play history logged since this feature was added.", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Days(s)
                    Rankings("Top songs", s.topSongs) { i -> onPlay(s.topSongs.mapNotNull { it.song }, i) }
                    Rankings("Top artists", s.topArtists, null)
                    if (s.topArtists.isNotEmpty()) {
                        AppButton(onClick = { showArtists = true }, Modifier.fillMaxWidth().padding(bottom = 8.dp)) { Text("Most played artists…") }
                    }
                    Rankings("Top albums", s.topAlbums, null)
                    Rankings("Most skipped", skips) { i -> onPlay(skips.mapNotNull { it.song }, i) }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

@Composable
private fun Overview(s: StatsSummary) {
    Section("Overview") {
        if (s.totalPlays == 0) {
            Text("No plays counted yet. A play counts after you listen for a while (see Settings → Playback).", style = MaterialTheme.typography.bodyMedium)
        } else {
            Text("${s.totalPlays} plays across ${s.songsPlayed} of ${s.songsTotal} songs", style = MaterialTheme.typography.titleSmall)
            Text("About ${duration(s.listenedMs)} of listening", style = MaterialTheme.typography.bodyMedium)
            Text(
                "Estimated as plays × song length. Your library is ${duration(s.libraryMs)} long.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun Days(s: StatsSummary) {
    val primary = LocalLuna.current.p.wave
    Section("Last ${s.days.size} days") {
        val max = s.days.maxOf { it.plays }.coerceAtLeast(1)
        Row(Modifier.fillMaxWidth().height(110.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
            s.days.forEach { d ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                    if (d.plays > 0) Text("${d.plays}", fontSize = 9.sp, maxLines = 1)
                    Box(
                        Modifier.fillMaxWidth().height((70.dp * (d.plays.toFloat() / max)).coerceAtLeast(2.dp))
                            .background(primary).bevelBorder(raised = true, rings = 1),
                    )
                    Text("${d.date.dayOfMonth}", fontSize = 9.sp, maxLines = 1)
                }
            }
        }
        Text("Past 7 days: ${s.last7} plays   ·   past 30 days: ${s.last30}", style = MaterialTheme.typography.bodyMedium)
        Text(
            "Day-by-day history starts when this version was installed (${s.loggedPlays} plays logged so far). " +
                "Totals above include everything.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun Rankings(title: String, rows: List<Ranked>, onTap: ((Int) -> Unit)?) {
    if (rows.isEmpty()) return
    Section(title) {
        rows.forEachIndexed { i, r ->
            Row(
                Modifier.fillMaxWidth().then(if (onTap != null) Modifier.clickable { onTap(i) } else Modifier).padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${i + 1}", Modifier.width(26.dp), style = MaterialTheme.typography.bodySmall)
                Column(Modifier.weight(1f)) {
                    Text(r.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                    Text(r.subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                }
                Text("${r.plays}×", style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}
