package com.varispeed.player.ui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import com.varispeed.player.app
import kotlinx.coroutines.launch

@Composable
fun DiscordSettings() {
    val ctx = LocalContext.current
    val app = ctx.app
    val scope = rememberCoroutineScope()
    var details by remember { mutableStateOf<String?>(null) }
    val settings = app.settings
    val small = MaterialTheme.typography.bodySmall
    if (!app.discord.bundled) {
        Text("This build was made without Discord's SDK.", style = small)
        return
    }
    ToggleRow("Show what I'm playing", settings.discordOn, { settings.discordOn = it })
    if (settings.discordOn) {
        ToggleRow("Show album art (looked up on MusicBrainz)", settings.discordArt, { settings.discordArt = it })
        Text("Needs the Discord app on this phone, signed in. No sign-in here.", style = small)
        val line = if (settings.offlineMode) "Off while offline mode is on." else app.discord.status
        if (line.isNotEmpty()) Text(line, style = small)
        AppButton(onClick = { scope.launch { details = app.discord.report() } }, tonal = true) { Text("Show details") }
    }
    details?.let { text ->
        AlertDialog(
            onDismissRequest = { details = null },
            title = { Text("Discord details") },
            text = { Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) { Text(text, style = small) } },
            confirmButton = {
                AppButton(onClick = {
                    val clipboard = ctx.getSystemService(ClipboardManager::class.java)
                    clipboard.setPrimaryClip(ClipData.newPlainText("MusivaR Discord details", text))
                    details = null
                }) { Text("Copy") }
            },
            dismissButton = { AppButton(onClick = { details = null }, tonal = true) { Text("Close") } },
        )
    }
}
