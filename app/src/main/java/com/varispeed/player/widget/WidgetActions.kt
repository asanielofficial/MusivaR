package com.varispeed.player.widget

import android.content.Context
import android.content.Intent
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.varispeed.player.app
import com.varispeed.player.data.EXTRA_STATS_KEY
import com.varispeed.player.playback.PlaybackService
import com.varispeed.player.ui.MainActivity
import com.varispeed.player.ui.rateToSemitones
import com.varispeed.player.ui.semitonesToRate

/** What the widget buttons do. Runs on the main thread, where the player lives. */
@UnstableApi
internal object WidgetActions {
    fun handle(ctx: Context, intent: Intent) {
        val app = ctx.app
        val player = app.player
        val action = intent.action ?: return
        val needsQueue = action in setOf(ACT_PLAY, ACT_PREV, ACT_NEXT, ACT_RESUME, ACT_JUMP, ACT_SEEK)
        if (needsQueue && player.mediaItemCount == 0) {
            ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        when (action) {
            ACT_PREV -> player.seekToPrevious()
            ACT_NEXT -> player.seekToNext()
            ACT_PLAY, ACT_RESUME -> if (player.isPlaying || player.playWhenReady) player.pause() else {
                if (player.playbackState == Player.STATE_IDLE) player.prepare()
                player.play()
                // Keep the media session / notification alive so playback survives in the background.
                try {
                    ctx.startService(Intent(ctx, PlaybackService::class.java))
                } catch (_: Exception) {
                }
            }
            ACT_SHUFFLE -> com.varispeed.player.playback.QueueOps.toggleShuffle(player)
            ACT_REPEAT -> player.repeatMode = when (player.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
            ACT_FAV -> player.currentMediaItem?.mediaMetadata?.extras?.getString(EXTRA_STATS_KEY)?.let { app.favorites.toggle(it) }
            ACT_JUMP -> {
                val idx = intent.getIntExtra("index", -1)
                val id = intent.getStringExtra("id")
                if (idx in 0 until player.mediaItemCount && player.getMediaItemAt(idx).mediaId == id) {
                    if (intent.getBooleanExtra("remove", false)) player.removeMediaItem(idx)
                    else {
                        player.seekToDefaultPosition(idx)
                        player.play()
                    }
                }
            }
            ACT_SEEK -> {
                val dur = player.duration
                if (dur != androidx.media3.common.C.TIME_UNSET && dur > 0) player.seekTo((dur * intent.getFloatExtra("frac", 0f)).toLong())
            }
            ACT_SLEEP -> {
                val t = app.sleepTimer
                if (t.active) t.cancel() else t.startMinutes(app.settings.sleepMinutes)
            }
            ACT_TIMEMODE -> app.settings.timeRemaining = !app.settings.timeRemaining
            ACT_SPEED -> {
                val cur = rateToSemitones(player.playbackParameters.speed.toDouble())
                val target = if (intent.getBooleanExtra("reset", false)) 0.0
                else if (intent.getBooleanExtra("snap", false)) Math.round(cur).toDouble().coerceIn(-12.0, 12.0)
                else (Math.round((cur + intent.getDoubleExtra("delta", 0.0)) * 100.0) / 100.0).coerceIn(-12.0, 12.0)
                app.tracker.applyRate(semitonesToRate(target))
                app.tracker.persistRate()
            }
        }
        app.widgetUpdater.refresh()
    }
}
