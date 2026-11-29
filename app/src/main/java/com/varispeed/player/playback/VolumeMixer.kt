package com.varispeed.player.playback

import androidx.media3.common.Player

/** The main player's volume is the product of independent fades (sleep timer, crossfade), so they don't fight over it. */
class VolumeMixer(private val player: Player) {
    private var sleepGain = 1f
    private var fadeGain = 1f

    fun setSleep(v: Float) {
        sleepGain = v
        apply()
    }

    fun setFade(v: Float) {
        fadeGain = v
        apply()
    }

    private fun apply() {
        player.volume = (sleepGain * fadeGain).coerceIn(0f, 1f)
    }
}
