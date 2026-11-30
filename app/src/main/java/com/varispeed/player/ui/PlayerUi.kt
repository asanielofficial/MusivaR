package com.varispeed.player.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import kotlin.math.ln
import kotlin.math.pow

/** Compose-observable mirror of the player's state. */
class PlayerUi(val player: Player) : Player.Listener {
    var item by mutableStateOf<MediaItem?>(null)
    var isPlaying by mutableStateOf(false)
    var shuffle by mutableStateOf(false)
    var repeatMode by mutableIntStateOf(Player.REPEAT_MODE_OFF)
    var speed by mutableFloatStateOf(1f)
    var durationMs by mutableLongStateOf(0L)
    var positionMs by mutableLongStateOf(0L)
    var currentIndex by mutableIntStateOf(0)

    /** Bumped when the queue changes. */
    var queueVersion by mutableIntStateOf(0)

    init {
        player.addListener(this)
        sync()
    }

    private fun sync() {
        item = player.currentMediaItem
        isPlaying = player.isPlaying
        shuffle = player.shuffleModeEnabled
        repeatMode = player.repeatMode
        speed = player.playbackParameters.speed
        durationMs = player.duration.coerceAtLeast(0L)
        currentIndex = player.currentMediaItemIndex
    }

    override fun onEvents(player: Player, events: Player.Events) {
        sync()
        if (events.contains(Player.EVENT_TIMELINE_CHANGED) || events.contains(Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED)) queueVersion++
    }

    fun refreshPosition() {
        positionMs = player.currentPosition.coerceAtLeast(0L)
    }

    fun release() = player.removeListener(this)
}

fun rateToSemitones(rate: Double): Double = 12.0 * ln(rate) / ln(2.0)

fun semitonesToRate(semitones: Double): Double = 2.0.pow(semitones / 12.0)

fun formatTime(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
