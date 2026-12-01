package com.varispeed.player.playback

import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi

/** The main player's volume is the product of independent fades (sleep timer, crossfade), so they don't fight over it. */
@UnstableApi
class VolumeMixer(private val player: Player) {
    private var sleepGain = 1f
    private var fadeGain = 1f

    fun setSleep(v: Float) {
        if (v == sleepGain) return
        sleepGain = v
        apply()
    }

    fun setFade(v: Float) {
        if (v == fadeGain) return
        fadeGain = v
        apply()
    }

    /** Forces both fades back to full volume (used when no fade should be running). */
    fun reset() {
        sleepGain = 1f
        fadeGain = 1f
        apply()
    }

    /** True when something is holding the volume down. */
    val fading: Boolean get() = sleepGain < 1f || fadeGain < 1f

    private fun apply() {
        val v = (sleepGain * fadeGain).coerceIn(0f, 1f)
        if (player.volume != v) player.volume = v
    }
}
