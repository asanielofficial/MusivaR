package com.varispeed.player.scrobble

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.varispeed.player.data.AppSettings
import com.varispeed.player.data.splitArtists
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Watches playback and hands each song that was really listened to over to the [Scrobbler]. */
class ScrobbleListener(
    private val player: Player,
    private val scrobbler: Scrobbler,
    private val settings: AppSettings,
    scope: CoroutineScope,
) : Player.Listener {
    private var heardMs = 0L
    private var startedAt = 0L
    private var announced = false
    private var sent = false

    init {
        player.addListener(this)
        scope.launch {
            while (true) {
                delay(1000)
                tick()
            }
        }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        heardMs = 0
        startedAt = 0
        announced = false
        sent = false
    }

    private fun tick() {
        if (!player.isPlaying) return
        if (startedAt == 0L) startedAt = System.currentTimeMillis() / 1000
        heardMs += (1000 * player.playbackParameters.speed).toLong()
        if (sent && announced) return
        val track = current() ?: return
        if (!announced && heardMs >= 5000) {
            announced = true
            scrobbler.nowPlaying(track)
        }
        if (!sent && ScrobbleRules.counts(heardMs, player.duration.coerceAtLeast(0))) {
            sent = true
            scrobbler.add(track, startedAt)
        }
    }

    private fun current(): Track? {
        val m = player.currentMediaItem?.mediaMetadata ?: return null
        val title = m.title?.toString().orEmpty()
        val artist = m.artist?.toString().orEmpty()
        // Both services need a real artist and title.
        if (title.isBlank() || artist.isBlank() || artist == "Unknown artist") return null
        val album = m.albumTitle?.toString().orEmpty().takeIf { it != "Unknown album" }.orEmpty()
        val names = splitArtists(artist, settings.artistSeparators).joinToString(", ")
        return Track(names, title, album, (player.duration.coerceAtLeast(0) / 1000).toInt())
    }
}
