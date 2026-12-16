package com.varispeed.player.widget

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.varispeed.player.R
import com.varispeed.player.app
import com.varispeed.player.ui.MainActivity

/**
 * Quick Settings tile. Pressing it starts MusivaR (Now Playing when a song is loaded). It shows as on while music plays,
 * with the current title as its subtitle (Android 10+).
 */
class MusivarTile : TileService() {
    override fun onStartListening() = refreshTile()

    private fun refreshTile() {
        val tile = qsTile ?: return
        val p = runCatching { application.app.player }.getOrNull()
        val playing = p?.isPlaying == true
        tile.label = "MusivaR"
        tile.icon = Icon.createWithResource(this, R.drawable.ic_tile)
        tile.state = if (playing) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= 29) {
            tile.subtitle = if (p != null && p.currentMediaItem != null) p.mediaMetadata.title?.toString() ?: "Open" else "Open"
        }
        tile.updateTile()
    }

    override fun onClick() {
        val p = runCatching { application.app.player }.getOrNull()
        val i = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (p?.currentMediaItem != null) i.putExtra(EXTRA_LAUNCH, "now")
        if (Build.VERSION.SDK_INT >= 34) {
            val pi = PendingIntent.getActivity(this, 950, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(i)
        }
    }
}
