package com.varispeed.player.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.varispeed.player.app
import kotlinx.coroutines.launch

/** Sign-in for ListenBrainz and Last.fm. */
@Composable
fun ScrobbleSettings() {
    val ctx = LocalContext.current
    val settings = ctx.app.settings
    val scrobbler = ctx.app.scrobbler
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var lbToken by remember { mutableStateOf("") }
    val small = MaterialTheme.typography.bodySmall
    val error = MaterialTheme.colorScheme.error
    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_LONG).show()
    fun open(url: String) {
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.onFailure { toast("No browser found") }
    }

    Text("Songs are sent after half their length or 4 minutes. Listens made offline are sent later.", style = small)

    Text("ListenBrainz", style = MaterialTheme.typography.titleSmall)
    if (scrobbler.lbOn) {
        Text("Connected as ${settings.lbUser}", style = small)
        AppButton(onClick = { scrobbler.disconnectListenBrainz() }) { Text("Disconnect") }
    } else {
        Text("Copy your user token from listenbrainz.org/settings.", style = small)
        AppTextField(lbToken, { lbToken = it.trim() }, "User token")
        AppButton(onClick = { open("https://listenbrainz.org/settings/") }, tonal = true) { Text("Open token page") }
        AppButton(
            onClick = {
                busy = true
                scope.launch {
                    scrobbler.connectListenBrainz(lbToken)?.let { toast(it) }
                    busy = false
                }
            },
            enabled = lbToken.isNotBlank() && !busy,
        ) { Text("Connect") }
    }
    if (scrobbler.lbError.isNotEmpty()) Text(scrobbler.lbError, style = small, color = error)

    Text("Last.fm", style = MaterialTheme.typography.titleSmall)
    if (scrobbler.lfOn) {
        Text("Connected as ${settings.lfUser}", style = small)
        AppButton(onClick = { scrobbler.disconnectLastFm() }) { Text("Disconnect") }
    } else {
        Text("Last.fm needs your own free API account. Create one, then paste its key and shared secret here.", style = small)
        AppButton(onClick = { open("https://www.last.fm/api/account/create") }, tonal = true) { Text("Create API account") }
        AppTextField(settings.lfKey, { settings.lfKey = it.trim() }, "API key")
        AppTextField(settings.lfSecret, { settings.lfSecret = it.trim() }, "Shared secret")
        AppButton(
            onClick = {
                busy = true
                scope.launch {
                    scrobbler.startLastFm().fold({ open(it) }, { toast(it.message ?: "Couldn't connect") })
                    busy = false
                }
            },
            enabled = settings.lfKey.isNotBlank() && settings.lfSecret.isNotBlank() && !busy,
        ) { Text("1. Authorize in browser") }
        AppButton(
            onClick = {
                busy = true
                scope.launch {
                    scrobbler.finishLastFm()?.let { toast(it) }
                    busy = false
                }
            },
            enabled = settings.lfPending.isNotBlank() && !busy,
        ) { Text("2. Finish sign-in") }
    }
    if (scrobbler.lfError.isNotEmpty()) Text(scrobbler.lfError, style = small, color = error)

    if (scrobbler.waiting > 0) {
        Text("${scrobbler.waiting} waiting to be sent" + if (settings.offlineMode) " (offline mode is on)" else "", style = small)
        AppButton(onClick = { scrobbler.sendNow() }, tonal = true) { Text("Send now") }
    }
}
