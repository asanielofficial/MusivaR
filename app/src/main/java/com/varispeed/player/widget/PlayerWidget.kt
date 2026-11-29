package com.varispeed.player.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.varispeed.player.R
import com.varispeed.player.app
import com.varispeed.player.playback.PlaybackService
import com.varispeed.player.ui.MainActivity
import com.varispeed.player.ui.Palettes
import com.varispeed.player.ui.ThemeMode
import androidx.compose.ui.graphics.toArgb

private const val ACTION_PREV = "com.varispeed.player.widget.PREV"
private const val ACTION_PLAY = "com.varispeed.player.widget.PLAY"
private const val ACTION_NEXT = "com.varispeed.player.widget.NEXT"

private fun action(ctx: Context, a: String, code: Int): PendingIntent =
    PendingIntent.getBroadcast(
        ctx, code, Intent(ctx, PlayerWidget::class.java).setAction(a),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

/** Builds the widget's views from the current player state. */
@UnstableApi
internal fun buildWidgetViews(ctx: Context, player: Player?): RemoteViews {
    val v = RemoteViews(ctx.packageName, R.layout.widget_player)
    // Colours come from the current theme: `face` background, `text` for the title and glyphs, `shadow`-tone artist line.
    val th = ctx.app.themeStore.theme
    val pal = Palettes.of(th.style.id, th.mode == ThemeMode.Dark)
    v.setInt(R.id.widget_root, "setBackgroundColor", pal.face.toArgb())
    v.setTextColor(R.id.widget_title, pal.text.toArgb())
    v.setTextColor(R.id.widget_artist, pal.text.copy(alpha = 0.75f).toArgb())
    for (id in intArrayOf(R.id.widget_prev, R.id.widget_play, R.id.widget_next)) v.setInt(id, "setColorFilter", pal.text.toArgb())
    val item = player?.currentMediaItem
    val md = item?.mediaMetadata
    v.setTextViewText(R.id.widget_title, md?.title?.toString() ?: "MusivaR")
    v.setTextViewText(R.id.widget_artist, if (item == null) "Tap to open" else md?.artist?.toString().orEmpty())
    val playing = player?.playWhenReady == true && player.playbackState != Player.STATE_ENDED
    v.setImageViewResource(
        R.id.widget_play,
        if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
    )
    v.setOnClickPendingIntent(R.id.widget_prev, action(ctx, ACTION_PREV, 1))
    v.setOnClickPendingIntent(R.id.widget_play, action(ctx, ACTION_PLAY, 2))
    v.setOnClickPendingIntent(R.id.widget_next, action(ctx, ACTION_NEXT, 3))
    val open = PendingIntent.getActivity(
        ctx, 4, Intent(ctx, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    v.setOnClickPendingIntent(R.id.widget_root, open)
    return v
}

/** Home-screen widget: song title, artist, previous / play-pause / next. Tapping the text opens the app. */
@UnstableApi
class PlayerWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val player = if (context.app.widgetUpdater.hasPlayer) context.app.player else null
        for (id in ids) manager.updateAppWidget(id, buildWidgetViews(context, player))
        context.app.widgetUpdater.start() // make sure it follows the player
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_PREV, ACTION_PLAY, ACTION_NEXT -> handle(context, intent.action!!)
            else -> super.onReceive(context, intent)
        }
    }

    private fun handle(context: Context, a: String) {
        val player = context.app.player
        if (player.mediaItemCount == 0) {
            context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        when (a) {
            ACTION_PREV -> player.seekToPreviousMediaItem()
            ACTION_NEXT -> player.seekToNextMediaItem()
            ACTION_PLAY -> if (player.isPlaying || player.playWhenReady) player.pause() else {
                if (player.playbackState == Player.STATE_IDLE) player.prepare()
                player.play()
                // Keep the media session / notification alive so playback survives in the background.
                try {
                    context.startService(Intent(context, PlaybackService::class.java))
                } catch (_: Exception) {
                }
            }
        }
    }
}

/** Keeps every placed widget in step with the player. */
@UnstableApi
class WidgetUpdater(private val context: Context, private val player: Player) : Player.Listener {
    private var started = false
    val hasPlayer: Boolean get() = started

    fun start() {
        if (started) return
        started = true
        player.addListener(this)
        refresh()
    }

    fun refresh() {
        try {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, PlayerWidget::class.java))
            if (ids.isEmpty()) return
            val views = buildWidgetViews(context, player)
            for (id in ids) mgr.updateAppWidget(id, views)
        } catch (_: Exception) {
        }
    }

    override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) = refresh()
    override fun onMediaMetadataChanged(mediaMetadata: androidx.media3.common.MediaMetadata) = refresh()
    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = refresh()
    override fun onPlaybackStateChanged(playbackState: Int) = refresh()
}
