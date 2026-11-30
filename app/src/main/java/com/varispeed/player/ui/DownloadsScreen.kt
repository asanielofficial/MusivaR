package com.varispeed.player.ui

import androidx.activity.compose.BackHandler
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
    var chosen by remember { mutableStateOf(setOf<Int>()) }
    var asAlbum by remember { mutableStateOf(false) }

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
        chosen = lookup?.entries?.indices?.toSet() ?: emptySet()
        asAlbum = false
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
                        AppTextField(input, { input = it }, "Link, playlist link or search words")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AppButton(onClick = { clipboard.getText()?.text?.let { input = it } }) { Text("Paste") }
                            AppButton(onClick = { mgr.lookUp(input) }, tonal = true, enabled = input.isNotBlank() && !mgr.lookingUp) { Text("Look up") }
                        }
                        Text(
                            "Works with YouTube, SoundCloud, Bandcamp and the other sites yt-dlp supports. Only download what you have the right to. " +
                                "You can also share a link from another app to MusivaR.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                if (mgr.lookingUp) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            CircularProgressIndicator(Modifier.height(24.dp))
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
                        if (lookup.isPlaylist) {
                            ToggleRow(
                                "Use the playlist title as album", asAlbum, { asAlbum = it },
                                "Also numbers the tracks in playlist order. Leave off for mixed playlists.",
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                            AppButton(onClick = { chosen = lookup.entries.indices.toSet() }) { Text("All") }
                            AppButton(onClick = { chosen = emptySet() }) { Text("None") }
                            AppButton(onClick = { mgr.clearLookup() }, tonal = true) { Text("Close") }
                        }
                    }
                    items(lookup.entries.size) { i ->
                        val e: LookupEntry = lookup.entries[i]
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AppToggle(i in chosen, { chosen = if (it) chosen + i else chosen - i })
                            Column(Modifier.weight(1f).padding(start = 6.dp)) {
                                Text(e.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                val sub = listOf(e.uploader, durationText(e.durationSec)).filter { it.isNotBlank() }.joinToString(" · ")
                                if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                            }
                        }
                    }
                    item {
                        AppButton(
                            onClick = {
                                val picked = chosen.sorted().map { lookup.entries[it] }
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
                    }
                    items(mgr.jobs.toList().asReversed(), key = { it.id }) { job -> JobRow(job, onCancel = { mgr.cancel(job) }, onRetry = { mgr.retry(job) }) }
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
private fun JobRow(job: DlJob, onCancel: () -> Unit, onRetry: () -> Unit) {
    val luna = LocalLuna.current
    Column(Modifier.fillMaxWidth().raisedPanel().padding(10.dp)) {
        Text(job.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
        val state = when (job.status) {
            DlStatus.Queued -> "Waiting"
            DlStatus.Running -> "Downloading ${(job.progress * 100).toInt()}%" + if (job.detail.isNotEmpty()) " · ${job.detail}" else ""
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
            if (job.status == DlStatus.Queued || job.status == DlStatus.Running) AppButton(onClick = onCancel) { Text("Cancel") }
            if (job.status == DlStatus.Failed || job.status == DlStatus.Cancelled) AppButton(onClick = onRetry) { Text("Retry") }
        }
    }
}
