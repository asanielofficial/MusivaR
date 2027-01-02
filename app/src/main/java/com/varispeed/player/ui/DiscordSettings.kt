package com.varispeed.player.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.varispeed.player.app

@Composable
fun DiscordSettings() {
    val app = LocalContext.current.app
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
    }
}
