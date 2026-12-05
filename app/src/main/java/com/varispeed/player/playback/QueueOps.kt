package com.varispeed.player.playback

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder

/** Queue edits that stay correct while shuffle is on (ExoPlayer would otherwise scatter new songs at random places). */
object QueueOps {
    /** Window indices in the order they play when shuffle is on. */
    fun shuffleOrder(p: Player): List<Int> {
        val tl = p.currentTimeline
        val out = ArrayList<Int>()
        var i = tl.getFirstWindowIndex(true)
        while (i != C.INDEX_UNSET && out.size < tl.windowCount) {
            out.add(i)
            i = tl.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, true)
        }
        return out
    }

    /** Adds [items] right after the playing song ([next]) or at the end of what plays, in shuffle or normal order. */
    fun insert(exo: ExoPlayer, items: List<MediaItem>, next: Boolean) {
        if (items.isEmpty()) return
        val count = exo.mediaItemCount
        if (count == 0) {
            exo.setMediaItems(items)
            exo.prepare()
            exo.play()
            return
        }
        val shuffle = exo.shuffleModeEnabled
        val cur = exo.currentMediaItemIndex
        val before = if (shuffle) shuffleOrder(exo) else emptyList()
        val at = if (next) (cur + 1).coerceAtMost(count) else count
        exo.addMediaItems(at, items)
        if (!shuffle || before.size != count) return
        val n = items.size
        val shifted = before.map { if (it >= at) it + n else it }
        val pos = if (next) shifted.indexOf(cur) + 1 else shifted.size
        val order = shifted.toMutableList().apply { addAll(pos, (at until at + n).toList()) }
        exo.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(order.toIntArray(), System.nanoTime()))
    }

    /** A fresh random order with the playing song first, so turning shuffle back on really reshuffles. */
    fun reshuffle(exo: ExoPlayer) {
        val n = exo.mediaItemCount
        if (n < 2) return
        val cur = exo.currentMediaItemIndex.coerceIn(0, n - 1)
        val order = (listOf(cur) + (0 until n).filter { it != cur }.shuffled()).toIntArray()
        exo.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(order, System.nanoTime()))
    }

    fun toggleShuffle(exo: ExoPlayer) {
        val enabling = !exo.shuffleModeEnabled
        if (enabling) reshuffle(exo)
        exo.shuffleModeEnabled = enabling
    }
}
