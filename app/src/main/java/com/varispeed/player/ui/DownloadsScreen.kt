package com.varispeed.player.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import com.varispeed.player.data.normalizeForSearch
import com.varispeed.player.data.matchesAll
import com.varispeed.player.data.queryTokens
import com.varispeed.player.ytdl.SearchSource
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import com.varispeed.player.app
import com.varispeed.player.ytdl.DlJob
import com.varispeed.player.ytdl.DlStatus
import com.varispeed.player.ytdl.LookupEntry
import com.varispeed.player.ytdl.Ytdl

private fun compactCount(n: Long): String = when {
    n >= 1_000_000_000 -> "%.1fB".format(n / 1e9)
    n >= 1_000_000 -> "%.1fM".format(n / 1e6)
    n >= 1_000 -> "%.1fK".format(n / 1e3)
    else -> n.toString()
}

private fun durationText(sec: Int): String = if (sec <= 0) "" else "%d:%02d".format(sec / 60, sec % 60)

/** Paste a link (video, playlist, album) or type a search; pick what to keep; watch the queue. */
@Composable
fun DownloadsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val mgr = ctx.app.downloads
    val settings = ctx.app.settings
    val clipboard = LocalClipboardManager.current
    BackHandler(onBack = onBack)

    var input by remember { mutableStateOf("") }
    var chosen by remember { mutableStateOf(setOf<String>()) } // entry urls
    var narrow by remember { mutableStateOf("") }
    var durFilter by remember { mutableStateOf(0) } // 0 any, 1 up to 10 min, 2 over 10 min
    var asAlbum by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf<DlJob?>(null) }
    picking?.let { job -> MatchPicker(job, onPick = { url -> mgr.chooseMatch(job, url); picking = null }, onDismiss = { picking = null }) }

    // A link shared in from another app arrives here and is looked up right away.
    LaunchedEffect(mgr.pendingUrl) {
        mgr.pendingUrl?.let { url ->
            input = url
            mgr.pendingUrl = null
            mgr.lookUp(url)
        }
    }
    val lookup = mgr.lookup
    LaunchedEffect(lookup) {
        chosen = lookup?.entries?.map { it.url }?.toSet() ?: emptySet()
        asAlbum = false
        narrow = ""
        durFilter = 0
    }
    val source = SearchSource.entries.getOrElse(settings.dlSource) { SearchSource.YouTube }
    // What is shown: the results narrowed by the text and length filters, then sorted.
    val shownEntries = remember(lookup, narrow, durFilter, settings.dlSort) {
        val tokens = queryTokens(narrow)
        var l = lookup?.entries.orEmpty().filter { e ->
            (tokens.isEmpty() || matchesAll(normalizeForSearch(e.title + " " + e.uploader), tokens)) &&
                when (durFilter) { 1 -> e.durationSec in 1..600; 2 -> e.durationSec > 600; else -> true }
        }
        l = when (settings.dlSort) {
            1 -> l.sortedBy { it.title.lowercase() }
            2 -> l.sortedBy { it.uploader.lowercase() }
            3 -> l.sortedBy { if (it.durationSec <= 0) Int.MAX_VALUE else it.durationSec }
            4 -> l.sortedByDescending { it.durationSec }
            5 -> l.sortedByDescending { it.views }
            else -> l
        }
        l
    }

    AppBackground(Modifier.pointerInput(Unit) {}) {
        Column(Modifier.systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().titleBar(), verticalAlignment = Alignment.CenterVertically) {
                ProvideTitleColors {
                    TitleIconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                    Text("Download music", style = titleTextStyle())
                }
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 10.dp)) {
                        AppTextField(input, { input = it }, "Link (YouTube, Spotify, …) or search words")
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Search on", style = MaterialTheme.typography.bodySmall)
                            SiteDropdown(source, { settings.dlSource = it.ordinal })
                        }
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(10, 25, 50, 100, 250, 500, 1000).forEach { n -> AppChoice("$n results", settings.dlCount == n, { settings.dlCount = n }) }
                        }
                        if (source == SearchSource.YouTube) {
                            ToggleRow("Newest uploads first", settings.dlNewest, { settings.dlNewest = it }, "YouTube search only; pasted links ignore this.")
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AppButton(onClick = { clipboard.getText()?.text?.let { input = it } }) { Text("Paste") }
                            AppButton(onClick = { mgr.lookUp(input, source, settings.dlCount, settings.dlNewest) }, tonal = true, enabled = input.isNotBlank() && !mgr.lookingUp) { Text("Look up") }
                        }
                        Text(
                            "Paste a link from any site yt-dlp supports (YouTube, SoundCloud, Bandcamp and many more) or a Spotify track, album or playlist link; search words use the source above. " +
                                "Only download what you have the right to. You can also share a link from another app to MusivaR.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                if (mgr.lookingUp) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            AppSpinner(Modifier.height(24.dp))
                            Text("Looking up… the first time this unpacks yt-dlp and can take a little while.", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                mgr.lookupError?.let { err -> item { Text(err, color = MaterialTheme.colorScheme.error) } }
                if (lookup != null) {
                    item {
                        Text(
                            if (lookup.title.isNotBlank()) lookup.title else "Results",
                            style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                        if (lookup.isPlaylist && !lookup.spotify) {
                            ToggleRow(
                                "Use the playlist title as album", asAlbum, { asAlbum = it },
                                "Also numbers the tracks in playlist order. Leave off for mixed playlists.",
                            )
                        }
                        lookup.note?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        if (lookup.spotify) Text("Spotify tags and cover are used; each song is matched on YouTube Music when its turn comes.", style = MaterialTheme.typography.bodySmall)
                        AppTextField(narrow, { narrow = it }, "Filter these results")
                        Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("Any length", "Up to 10 min", "Over 10 min").forEachIndexed { i, t -> AppChoice(t, durFilter == i, { durFilter = i }) }
                        }
                        Text("Sort by", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("Relevance", "Title", "Uploader", "Shortest", "Longest", "Most viewed").forEachIndexed { i, t ->
                                AppChoice(t, settings.dlSort == i, { settings.dlSort = i })
                            }
                        }
                        Text("Showing ${shownEntries.size} of ${lookup.entries.size}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                            AppButton(onClick = { chosen = chosen + shownEntries.map { it.url } }) { Text("All shown") }
                            AppButton(onClick = { chosen = emptySet() }) { Text("None") }
                            AppButton(onClick = { mgr.clearLookup() }, tonal = true) { Text("Close") }
                        }
                    }
                    items(shownEntries.size) { i ->
                        val e: LookupEntry = shownEntries[i]
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AppToggle(e.url in chosen, { chosen = if (it) chosen + e.url else chosen - e.url })
                            Column(Modifier.weight(1f).padding(start = 6.dp)) {
                                Text(e.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                val sub = listOf(e.uploader, durationText(e.durationSec), if (e.views >= 0) "${compactCount(e.views)} views" else "").filter { it.isNotBlank() }.joinToString(" · ")
                                if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                            }
                        }
                    }
                    if (!lookup.isPlaylist && !lookup.spotify && lookup.entries.size >= settings.dlCount && settings.dlCount < 1000) {
                        item {
                            AppButton(
                                onClick = {
                                    val bigger = listOf(25, 50, 100, 250, 500, 1000).firstOrNull { it > settings.dlCount } ?: 1000
                                    settings.dlCount = bigger
                                    mgr.lookUp(input, source, bigger, settings.dlNewest)
                                },
                                enabled = input.isNotBlank() && !mgr.lookingUp,
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("Search deeper (more results)") }
                        }
                    }
                    item {
                        AppButton(
                            onClick = {
                                val picked = lookup.entries.filter { it.url in chosen } // original (playlist) order
                                mgr.enqueue(picked, if (asAlbum && lookup.isPlaylist) lookup.title.ifBlank { null } else null)
                                input = ""
                            },
                            tonal = true,
                            enabled = chosen.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Download ${chosen.size}") }
                    }
                }
                if (mgr.jobs.isNotEmpty()) {
                    item {
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Downloads", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                            AppButton(onClick = { mgr.clearFinished() }) { Text("Clear finished") }
                        }
                        val anyActive = mgr.jobs.any { it.status == DlStatus.Queued || it.status == DlStatus.Running }
                        val anyPaused = mgr.jobs.any { it.status == DlStatus.Paused }
                        if (anyActive || anyPaused) {
                            Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (anyActive) AppButton(onClick = { mgr.pauseAll() }) { Text("Pause all") }
                                if (anyPaused) AppButton(onClick = { mgr.resumeAll() }, tonal = true) { Text("Resume all") }
                                AppButton(onClick = { mgr.cancelWaiting() }) { Text("Cancel waiting") }
                            }
                        }
                    }
                    items(mgr.jobs.toList().asReversed(), key = { it.id }) { job -> JobRow(job, onCancel = { mgr.cancel(job) }, onRetry = { mgr.retry(job) }, onPause = { mgr.pause(job) }, onResume = { mgr.resume(job) }, onOtherMatch = { picking = job }) }
                }
                item {
                    val (dir, why) = remember(settings.dlDir) { Ytdl.targetDir(ctx, settings) }
                    Text(
                        "Saved to ${dir.absolutePath}" + (if (why != null) "\n$why" else ""),
                        Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

@Composable
private fun JobRow(job: DlJob, onCancel: () -> Unit, onRetry: () -> Unit, onPause: () -> Unit, onResume: () -> Unit, onOtherMatch: () -> Unit) {
    val luna = LocalLuna.current
    Column(Modifier.fillMaxWidth().raisedPanel().padding(10.dp)) {
        Text(job.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
        val state = when (job.status) {
            DlStatus.Queued -> if (job.detail == "Waiting for Wi-Fi") job.detail else "Waiting"
            DlStatus.Running -> "Downloading ${(job.progress * 100).toInt()}%" + if (job.detail.isNotEmpty()) " · ${job.detail}" else ""
            DlStatus.Paused -> "Paused" + if (job.detail.isNotEmpty() && job.detail != "Paused") " · ${job.detail}" else ""
            DlStatus.Done -> "Done"
            DlStatus.Failed -> "Failed"
            DlStatus.Cancelled -> "Cancelled"
        }
        Text(state, style = MaterialTheme.typography.bodySmall)
        if (job.status == DlStatus.Running) {
            Box(Modifier.fillMaxWidth().padding(vertical = 6.dp).height(8.dp).background(luna.p.window)) {
                Box(Modifier.fillMaxWidth(job.progress.coerceIn(0.02f, 1f)).height(8.dp).background(luna.p.selection))
                Box(Modifier.fillMaxSize().bevelBorder(raised = false))
            }
        }
        if ((job.status == DlStatus.Done || job.status == DlStatus.Failed) && job.detail.isNotEmpty()) {
            Text(job.detail, style = MaterialTheme.typography.bodySmall, maxLines = 10, overflow = TextOverflow.Ellipsis)
        }
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (job.status == DlStatus.Queued || job.status == DlStatus.Running) AppButton(onClick = onPause) { Text("Pause") }
            if (job.status == DlStatus.Paused) AppButton(onClick = onResume, tonal = true) { Text("Resume") }
            if (job.status == DlStatus.Queued || job.status == DlStatus.Running || job.status == DlStatus.Paused) AppButton(onClick = onCancel) { Text("Cancel") }
            if (job.status == DlStatus.Failed || job.status == DlStatus.Cancelled) AppButton(onClick = onRetry) { Text("Retry") }
            // Spotify tracks are matched to a YouTube upload automatically; this lets you choose a different one.
            if (job.sp?.id?.length == 22 && job.status != DlStatus.Running && job.status != DlStatus.Done) AppButton(onClick = onOtherMatch) { Text("Other match") }
        }
    }
}

@Composable
private fun MatchPicker(job: DlJob, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val sp = job.sp ?: return
    var list by remember { mutableStateOf<List<com.varispeed.player.ytdl.LookupEntry>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(job.id) {
        val r = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { com.varispeed.player.ytdl.SpotifyMatch.candidates(ctx, sp, job.id) }
        }
        r.onSuccess { list = it }.onFailure { error = it.message ?: "Search failed" }
    }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pick the right upload", maxLines = 2) },
        text = {
            Column {
                Text("${sp.artists.firstOrNull().orEmpty()} - ${sp.title}" + if (sp.durationSec > 0) "  (${sp.durationSec / 60}:%02d)".format(sp.durationSec % 60) else "", style = MaterialTheme.typography.bodySmall)
                val l = list
                when {
                    error != null -> Text(error ?: "", color = MaterialTheme.colorScheme.error)
                    l == null -> AppSpinner()
                    else -> androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(l.size) { i ->
                            val e = l[i]
                            Column(Modifier.fillMaxWidth().clickable { onPick(e.url) }.padding(vertical = 8.dp)) {
                                Text(e.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    listOf(e.uploader, if (e.durationSec > 0) "%d:%02d".format(e.durationSec / 60, e.durationSec % 60) else "").filter { it.isNotBlank() }.joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { AppButton(onClick = onDismiss, tonal = true) { Text("Cancel") } },
    )
}
