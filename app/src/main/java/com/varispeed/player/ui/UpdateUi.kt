package com.varispeed.player.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.varispeed.player.app
import com.varispeed.player.data.Updater

private fun mb(bytes: Long) = if (bytes <= 0) "?" else String.format(java.util.Locale.US, "%.1f MB", bytes / 1048576.0)

/** What the updater is doing, as one line of text. */
@Composable
fun updateStatusText(u: Updater): String = when (val s = u.state) {
    Updater.State.Idle -> "Installed: ${u.currentVersion}"
    Updater.State.Checking -> "Checking…"
    Updater.State.UpToDate -> "You have the newest version (${u.currentVersion})."
    is Updater.State.Available -> "Version ${s.info.version} is available (${mb(s.info.size)})."
    is Updater.State.Downloading -> "Downloading ${s.info.version}: ${mb(s.done)} of ${mb(s.total)}"
    is Updater.State.Ready -> "Version ${s.info.version} is downloaded and ready to install."
    is Updater.State.Failed -> s.message
}

/** The update dialog, shown when a check found something new or when the person opens it from Settings. */
@Composable
fun UpdateHost() {
    val u = LocalContext.current.app.updater
    if (!u.prompt) return
    val s = u.state
    val info = when (s) {
        is Updater.State.Available -> s.info
        is Updater.State.Downloading -> s.info
        is Updater.State.Ready -> s.info
        else -> null
    }
    if (info == null) {
        // Nothing to offer (up to date, failed or still checking): a small status dialog.
        AlertDialog(
            onDismissRequest = { u.prompt = false },
            title = { Text("Updates") },
            text = { Text(updateStatusText(u)) },
            confirmButton = { AppButton(onClick = { u.prompt = false }) { Text("OK") } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = { u.prompt = false },
        title = { Text("Update available") },
        text = {
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("MusivaR ${info.version} (you have ${u.currentVersion}), ${mb(info.size)}", style = MaterialTheme.typography.titleSmall)
                if (s is Updater.State.Downloading) {
                    AppProgress(if (s.total > 0) s.done.toFloat() / s.total else 0f, Modifier.fillMaxWidth())
                    Text(updateStatusText(u), style = MaterialTheme.typography.bodySmall)
                }
                if (s is Updater.State.Ready) Text("Downloaded. Tap Install; Android may ask you to confirm.", style = MaterialTheme.typography.bodySmall)
                if (info.notes.isNotBlank()) {
                    Text("What changed", style = MaterialTheme.typography.labelLarge)
                    Text(info.notes, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            when (s) {
                is Updater.State.Available -> AppButton(onClick = { u.download() }) { Text("Download") }
                is Updater.State.Ready -> AppButton(onClick = { u.install() }) { Text("Install") }
                else -> AppButton(onClick = { u.cancelDownload() }) { Text("Cancel") }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (s !is Updater.State.Downloading) AppButton(onClick = { u.skipThisVersion() }) { Text("Skip this version") }
                AppButton(onClick = { u.prompt = false }) { Text(if (s is Updater.State.Downloading) "Hide" else "Later") }
            }
        },
    )
}

/** Settings → Updates. */
@Composable
fun UpdatesSection() {
    val ctx = LocalContext.current
    val app = ctx.app
    val st = app.settings
    val u = app.updater
    val s = u.state
    Section("Updates") {
        Text("MusivaR ${u.currentVersion}", style = MaterialTheme.typography.titleSmall)
        Text(updateStatusText(u), style = MaterialTheme.typography.bodySmall)
        if (s is Updater.State.Downloading) AppProgress(if (s.total > 0) s.done.toFloat() / s.total else 0f, Modifier.fillMaxWidth())
        if (u.lastChecked > 0) {
            Text(
                "Last checked " + android.text.format.DateUtils.getRelativeTimeSpanString(u.lastChecked, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS),
                style = MaterialTheme.typography.labelSmall,
            )
        }
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when (s) {
                is Updater.State.Available -> AppButton(onClick = { u.download(); u.prompt = true }) { Text("Download") }
                is Updater.State.Ready -> AppButton(onClick = { u.install() }) { Text("Install") }
                is Updater.State.Downloading -> AppButton(onClick = { u.cancelDownload() }) { Text("Cancel") }
                else -> AppButton(onClick = { u.check() }, enabled = s !is Updater.State.Checking) { Text("Check for updates") }
            }
            if (s is Updater.State.Available || s is Updater.State.Ready) AppButton(onClick = { u.prompt = true }, tonal = true) { Text("What changed") }
        }
        ToggleRow(
            "Check when the app opens", st.updAuto, { st.updAuto = it },
            "A quiet check at most every 6 hours; you only see something when a newer build exists. Off in offline mode.",
        )
        AppTextField(st.updToken, { st.updToken = it.trim() }, "GitHub token (read-only)")
        Text(
            "The repository is private, so the app needs a token to see its releases. On GitHub: Settings → Developer settings → Fine-grained tokens → " +
                "select only this repository, permission Contents: Read-only. Paste it here. It stays on this phone and is only sent to GitHub.",
            style = MaterialTheme.typography.bodySmall,
        )
        AppTextField(st.updRepo, { st.updRepo = it.trim() }, "Repository (owner/name)")
        Text(
            "Updates install over the current app and keep all your data. The first time, Android asks you to allow MusivaR to install apps.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
