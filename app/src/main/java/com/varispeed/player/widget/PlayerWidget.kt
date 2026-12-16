package com.varispeed.player.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import com.varispeed.player.R
import com.varispeed.player.app
import com.varispeed.player.ui.ArtCache
import com.varispeed.player.ui.formatTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/** Shared by every widget: updates are drawn by [WidgetUpdater]; button presses arrive as broadcasts. */
@UnstableApi
abstract class BaseWidget : AppWidgetProvider() {
    override fun onEnabled(context: Context) {
        context.app.widgetUpdater.start()
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        context.app.widgetUpdater.start()
        context.app.widgetUpdater.refresh()
    }

    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: android.os.Bundle) {
        context.app.widgetUpdater.refresh()
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action?.startsWith(W_PKG) == true) WidgetActions.handle(context, intent) else super.onReceive(context, intent)
    }
}

/** Compact bar (4x1). Its class name is kept so widgets already placed keep working. */
@UnstableApi
class PlayerWidget : BaseWidget()

@UnstableApi
class PlayerBigWidget : BaseWidget()

@UnstableApi
class ArtWidget : BaseWidget()

@UnstableApi
class QueueWidget : BaseWidget()

@UnstableApi
class SpeedWidget : BaseWidget()

@UnstableApi
class QuickWidget : BaseWidget()

@UnstableApi
class MiniWidget : BaseWidget()

@UnstableApi
class StatsWidget : BaseWidget()

/** Keeps every placed widget in step with the player. */
@UnstableApi
class WidgetUpdater(private val context: Context, private val player: Player) : Player.Listener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private val mgr: AppWidgetManager get() = AppWidgetManager.getInstance(context)
    private var started = false
    val hasPlayer: Boolean get() = started

    private var artKey: String? = null
    private var artBmp: Bitmap? = null
    private var artJob: Job? = null
    private var artVersion = ArtCache.version
    private var look: Look? = null
    private var pending = false

    private val kinds = listOf(
        PlayerWidget::class.java to WidgetKind.Bar,
        PlayerBigWidget::class.java to WidgetKind.Big,
        ArtWidget::class.java to WidgetKind.Art,
        QueueWidget::class.java to WidgetKind.Queue,
        SpeedWidget::class.java to WidgetKind.Speed,
        QuickWidget::class.java to WidgetKind.Quick,
        MiniWidget::class.java to WidgetKind.Mini,
        StatsWidget::class.java to WidgetKind.Stats,
    )

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == Intent.ACTION_SCREEN_ON) refresh() else handler.removeCallbacks(tick)
        }
    }

    fun start() {
        if (started) return
        started = true
        player.addListener(this)
        try {
            ContextCompat.registerReceiver(
                context, screenReceiver,
                IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) },
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        } catch (_: Exception) {
        }
        refresh()
    }

    /** Redraws all widgets soon; a burst of player events becomes one redraw. */
    fun refresh() {
        if (pending) return
        pending = true
        handler.post {
            pending = false
            try {
                redraw()
            } catch (_: Exception) {
            }
        }
    }

    private fun ids(cls: Class<*>): IntArray = mgr.getAppWidgetIds(ComponentName(context, cls))

    private fun redraw() {
        if (kinds.all { ids(it.first).isEmpty() }) return
        val item = player.currentMediaItem
        val key = item?.mediaId
        if (artVersion != ArtCache.version) { artVersion = ArtCache.version; artKey = null } // art was changed in a file
        if (key == artKey) {
            pushAll(artBmp)
        } else {
            artJob?.cancel()
            artJob = scope.launch {
                val b = if (item == null) null else loadArt(item)
                // A song whose art couldn't be loaded is tried again on the next redraw instead of being remembered as artless.
                artKey = if (b != null || item == null) key else null
                artBmp = b
                try {
                    pushAll(b)
                } catch (_: Exception) {
                }
            }
        }
    }

    private suspend fun loadArt(item: MediaItem): Bitmap? {
        val uri = item.localConfiguration?.uri ?: return null
        return try {
            ArtCache.get(context, item.mediaId, uri, File(item.mediaId).parent, 400)?.let { fit(it) }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Widget images travel to the launcher in a size-limited package. A cover decoded at up to twice the requested size
     * (a 1000 px embedded picture is 4 MB) made the whole update fail, so no art showed. Keep it small.
     */
    private fun fit(b: Bitmap, max: Int = 360): Bitmap {
        val m = maxOf(b.width, b.height)
        if (m <= max) return b
        val s = max.toFloat() / m
        return Bitmap.createScaledBitmap(b, (b.width * s).toInt().coerceAtLeast(1), (b.height * s).toInt().coerceAtLeast(1), true)
    }

    private fun buildQueue() {
        val out = ArrayList<QueueEntry>()
        val tl: Timeline = player.currentTimeline
        if (!tl.isEmpty) {
            var i = player.currentMediaItemIndex
            val cur = i
            var n = 0
            while (i != C.INDEX_UNSET && i in 0 until player.mediaItemCount && n < 40) {
                val mi = player.getMediaItemAt(i)
                val md = mi.mediaMetadata
                out.add(
                    QueueEntry(
                        index = i, id = mi.mediaId, title = md.title?.toString() ?: "", artist = md.artist?.toString().orEmpty(),
                        durationMs = md.durationMs ?: 0L,
                        uri = mi.localConfiguration?.uri, folder = File(mi.mediaId).parent, current = i == cur,
                    )
                )
                i = tl.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, player.shuffleModeEnabled)
                n++
            }
        }
        QueueSnapshot.items = out
        var total = 0L
        var left = 0L
        val curIdx = player.currentMediaItemIndex
        for (i in 0 until player.mediaItemCount) {
            val dm = player.getMediaItemAt(i).mediaMetadata.durationMs ?: 0L
            total += dm
            if (i >= curIdx) left += dm
        }
        QueueSnapshot.totalMs = total
        QueueSnapshot.leftMs = left
    }

    private fun pushAll(art: Bitmap?) {
        val l = lookOf(context)
        look = l
        val s = snapOf(context, player)
        buildQueue()
        for ((cls, kind) in kinds) {
            val ids = ids(cls)
            if (ids.isEmpty()) continue
            for (id in ids) {
                val o = mgr.getAppWidgetOptions(id)
                val w = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250)
                val h = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 60)
                try {
                    mgr.updateAppWidget(id, WidgetViews.build(kind, context, l, s, art, w, h, id))
                } catch (e: Exception) {
                    // Most likely the image was too big for the launcher; draw without art rather than not at all.
                    com.varispeed.player.playback.Diag.log("widget update failed with art: ${e.javaClass.simpleName} ${e.message?.take(80)}")
                    runCatching { mgr.updateAppWidget(id, WidgetViews.build(kind, context, l, s, null, w, h, id)) }
                }
            }
            if (kind == WidgetKind.Queue) mgr.notifyAppWidgetViewDataChanged(ids, R.id.w_list)
        }
        ensureTick()
    }

    // ---- live progress: once a second, only while playing, the screen is on, and a bar/player widget exists

    private val tick = object : Runnable {
        override fun run() {
            if (tickable() && tickProgress()) handler.postDelayed(this, 1000)
        }
    }

    private fun tickable(): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return started && player.isPlaying && pm.isInteractive
    }

    private fun ensureTick() {
        handler.removeCallbacks(tick)
        if (tickable()) handler.postDelayed(tick, 1000)
    }

    private fun tickProgress(): Boolean {
        val l = look ?: return false
        val bar = ids(PlayerWidget::class.java)
        val big = ids(PlayerBigWidget::class.java)
        if (bar.isEmpty() && big.isEmpty()) return false
        val s = snapOf(context, player)
        val bmp = WidgetViews.progress(l, WidgetViews.frac(s))
        try {
            if (bar.isNotEmpty()) {
                val rv = RemoteViews(context.packageName, R.layout.widget_player)
                rv.setImageViewBitmap(R.id.w_progress, bmp)
                mgr.partiallyUpdateAppWidget(bar, rv)
            }
            if (big.isNotEmpty()) {
                val rv = RemoteViews(context.packageName, R.layout.widget_big)
                rv.setImageViewBitmap(R.id.w_progress, bmp)
                rv.setTextViewText(R.id.w_elapsed, formatTime(s.posMs))
                rv.setTextViewText(R.id.w_remaining, WidgetViews.rightTime(context, s))
                mgr.partiallyUpdateAppWidget(big, rv)
            }
        } catch (_: Exception) {
            return false
        }
        return true
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = refresh()
    override fun onMediaMetadataChanged(mediaMetadata: androidx.media3.common.MediaMetadata) = refresh()
    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = refresh()
    override fun onPlaybackStateChanged(playbackState: Int) = refresh()
    override fun onIsPlayingChanged(isPlaying: Boolean) = refresh()
    override fun onTimelineChanged(timeline: Timeline, reason: Int) = refresh()
    override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = refresh()
    override fun onRepeatModeChanged(repeatMode: Int) = refresh()
    override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) = refresh()
    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) = refresh()
}
