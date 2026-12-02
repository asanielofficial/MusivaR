package com.varispeed.player.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import androidx.compose.ui.graphics.toArgb
import androidx.media3.common.util.UnstableApi
import com.varispeed.player.R
import com.varispeed.player.ui.ArtCache
import kotlinx.coroutines.runBlocking

class QueueEntry(
    val index: Int, val id: String, val title: String, val artist: String,
    val uri: Uri?, val folder: String?, val current: Boolean,
)

/** The upcoming songs in play order, copied on the main thread so the list service (a binder thread) never touches the player. */
object QueueSnapshot {
    @Volatile
    var items: List<QueueEntry> = emptyList()
}

@UnstableApi
class QueueWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory = Factory(applicationContext)

    private class Factory(private val ctx: Context) : RemoteViewsFactory {
        private var items: List<QueueEntry> = emptyList()

        override fun onCreate() {}
        override fun onDataSetChanged() {
            items = QueueSnapshot.items
        }

        override fun onDestroy() {}
        override fun getCount() = items.size
        override fun getViewAt(position: Int): RemoteViews {
            val v = RemoteViews(ctx.packageName, R.layout.widget_queue_item)
            val e = items.getOrNull(position) ?: return v
            val l = lookOf(ctx)
            v.setTextViewText(R.id.qi_title, e.title)
            v.setTextColor(R.id.qi_title, l.text)
            v.setTextViewText(R.id.qi_artist, e.artist)
            v.setTextColor(R.id.qi_artist, l.dim)
            v.setInt(R.id.qi_root, "setBackgroundColor", if (e.current) l.p.selection.copy(alpha = 0.35f).toArgb() else 0)
            val bmp = e.uri?.let { u -> runCatching { runBlocking { ArtCache.get(ctx, e.id, u, e.folder, 96) } }.getOrNull() }
            if (bmp != null) {
                v.setInt(R.id.qi_art, "setColorFilter", 0)
                v.setImageViewBitmap(R.id.qi_art, bmp)
            } else {
                v.setImageViewResource(R.id.qi_art, R.drawable.ic_w_note)
                v.setInt(R.id.qi_art, "setColorFilter", l.dim)
            }
            v.setOnClickFillInIntent(R.id.qi_root, Intent().putExtra("index", e.index).putExtra("id", e.id))
            return v
        }

        override fun getLoadingView(): RemoteViews? = null
        override fun getViewTypeCount() = 1
        override fun getItemId(position: Int) = (items.getOrNull(position)?.index ?: position).toLong()
        override fun hasStableIds() = false
    }
}
