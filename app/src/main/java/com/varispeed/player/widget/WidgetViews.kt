package com.varispeed.player.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.varispeed.player.R
import com.varispeed.player.app
import com.varispeed.player.data.EXTRA_STATS_KEY
import com.varispeed.player.ui.MainActivity
import com.varispeed.player.ui.Palette
import com.varispeed.player.ui.ThemeStyle
import com.varispeed.player.ui.formatTime
import com.varispeed.player.ui.paletteFor
import com.varispeed.player.ui.rateToSemitones
import kotlin.math.abs

internal const val W_PKG = "com.varispeed.player.widget."
internal const val ACT_PLAY = W_PKG + "PLAY"
internal const val ACT_PREV = W_PKG + "PREV"
internal const val ACT_NEXT = W_PKG + "NEXT"
internal const val ACT_SHUFFLE = W_PKG + "SHUFFLE"
internal const val ACT_REPEAT = W_PKG + "REPEAT"
internal const val ACT_FAV = W_PKG + "FAV"
internal const val ACT_JUMP = W_PKG + "JUMP"
internal const val ACT_SPEED = W_PKG + "SPEED"
internal const val ACT_RESUME = W_PKG + "RESUME"
internal const val ACT_SEEK = W_PKG + "SEEK"
internal const val ACT_SLEEP = W_PKG + "SLEEP"
internal const val ACT_TIMEMODE = W_PKG + "TIMEMODE"

/** Read by MainActivity: "now", "shuffle", "daily" or "favorites". */
const val EXTRA_LAUNCH = "musivar.launch"

enum class WidgetKind { Bar, Big, Art, Queue, Speed, Quick, Mini, Stats }

/** The app theme turned into the colours a widget needs. */
internal class Look(
    val p: Palette, val style: ThemeStyle, val fx: com.varispeed.player.ui.Effects, val dark: Boolean,
    /** Card opacity 0-100 and corner radius in dp (-1 = the theme's own), from Settings. */
    val opacity: Int, val radius: Int,
) {
    val text get() = p.text.toArgb()
    val dim get() = p.text.copy(alpha = 0.7f).toArgb()
    val accent get() = p.wave.toArgb()
    val face get() = p.face.toArgb()
    val track get() = p.text.copy(alpha = 0.2f).toArgb()
    val chip get() = p.light.toArgb()
}

internal fun lookOf(ctx: Context): Look {
    val th = ctx.app.themeStore.theme
    val c = th.custom
    val style = if (c != null) ThemeStyle.fromId(c.base) else th.style
    val fx = c?.fx ?: com.varispeed.player.ui.Effects.forStyle(style.id)
    val p = paletteFor(th, ctx)
    val st = ctx.app.settings
    return Look(p, style, fx, com.varispeed.player.ui.isDarkPalette(p), st.widgetOpacity.coerceIn(0, 100), st.widgetRadius)
}

/** Everything about the player the widgets show, read once per refresh. */
internal class Snap(
    val has: Boolean, val title: String, val artist: String, val album: String, val playing: Boolean,
    val fav: Boolean, val shuffle: Boolean, val repeat: Int, val posMs: Long, val durMs: Long, val speed: Float,
    val queueSize: Int,
)

@UnstableApi
internal fun snapOf(ctx: Context, player: Player): Snap {
    val item = player.currentMediaItem
    val md = item?.mediaMetadata
    val key = md?.extras?.getString(EXTRA_STATS_KEY)
    val dur = player.duration
    return Snap(
        has = item != null,
        title = md?.title?.toString() ?: "MusivaR",
        artist = if (item == null) "Tap to open" else md?.artist?.toString().orEmpty(),
        album = md?.albumTitle?.toString().orEmpty(),
        playing = player.playWhenReady && player.playbackState != Player.STATE_ENDED,
        fav = key != null && ctx.app.favorites.isFav(key),
        shuffle = player.shuffleModeEnabled,
        repeat = player.repeatMode,
        posMs = player.currentPosition.coerceAtLeast(0L),
        durMs = if (dur == C.TIME_UNSET || dur < 0) 0L else dur,
        speed = player.playbackParameters.speed,
        queueSize = player.mediaItemCount,
    )
}

internal object WidgetViews {
    private fun rv(ctx: Context, layout: Int) = RemoteViews(ctx.packageName, layout)

    private fun card(v: RemoteViews, ctx: Context, l: Look, w: Int, h: Int) {
        v.setImageViewBitmap(R.id.w_card, WidgetCard.render(ctx, l, w, h))
        v.setInt(R.id.w_card, "setColorFilter", 0)
    }

    private val SEEK_IDS = intArrayOf(
        R.id.w_s0, R.id.w_s1, R.id.w_s2, R.id.w_s3, R.id.w_s4, R.id.w_s5, R.id.w_s6, R.id.w_s7, R.id.w_s8, R.id.w_s9,
        R.id.w_s10, R.id.w_s11, R.id.w_s12, R.id.w_s13, R.id.w_s14, R.id.w_s15, R.id.w_s16, R.id.w_s17, R.id.w_s18, R.id.w_s19,
    )

    /** The progress line is 20 invisible tap zones: each one seeks to its part of the song. */
    private fun seek(v: RemoteViews, ctx: Context, enabled: Boolean, codeBase: Int) {
        for ((i, id) in SEEK_IDS.withIndex()) {
            if (enabled) v.setOnClickPendingIntent(id, act(ctx, ACT_SEEK, codeBase + i) { putExtra("frac", (i + 0.5f) / SEEK_IDS.size) })
            else v.setOnClickPendingIntent(id, open(ctx, null, codeBase + 40))
        }
    }


    // ---- Resizing: icons, boxes and text follow the widget's size (down to 55% and up to 135%).

    private fun scaleOf(w: Int, h: Int, refW: Int, refH: Int) = minOf(w / refW.toFloat(), h / refH.toFloat()).coerceIn(0.55f, 1.35f)

    /** An icon button of [box] dp with [pad] dp of padding. Android 12+ resizes the button; older versions shrink the icon inside it. */
    private fun btn(v: RemoteViews, ctx: Context, id: Int, box: Int, pad: Int, s: Float) {
        val d = ctx.resources.displayMetrics.density
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            v.setViewLayoutWidth(id, box * s, android.util.TypedValue.COMPLEX_UNIT_DIP)
            v.setViewLayoutHeight(id, box * s, android.util.TypedValue.COMPLEX_UNIT_DIP)
            val p = (pad * s * d).toInt()
            v.setViewPadding(id, p, p, p, p)
        } else {
            val icon = (box - 2 * pad) * minOf(s, 1f)
            val p = ((box - icon) / 2f * d).toInt()
            v.setViewPadding(id, p, p, p, p)
        }
    }

    /** Sets a view's size in dp (Android 12+; older versions keep the layout's size). */
    private fun dim(v: RemoteViews, id: Int, w: Float?, h: Float?, s: Float) {
        if (android.os.Build.VERSION.SDK_INT < 31) return
        if (w != null) v.setViewLayoutWidth(id, w * s, android.util.TypedValue.COMPLEX_UNIT_DIP)
        if (h != null) v.setViewLayoutHeight(id, h * s, android.util.TypedValue.COMPLEX_UNIT_DIP)
    }

    private fun sz(v: RemoteViews, id: Int, sp: Float, s: Float) = v.setTextViewTextSize(id, android.util.TypedValue.COMPLEX_UNIT_SP, sp * s)

    private fun scaleBar(v: RemoteViews, ctx: Context, w: Int, h: Int) {
        val s = scaleOf(w, h, 250, 60)
        btn(v, ctx, R.id.w_prev, 38, 8, s); btn(v, ctx, R.id.w_play, 46, 6, s); btn(v, ctx, R.id.w_next, 38, 8, s)
        dim(v, R.id.w_art, 48f, 48f, s)
        sz(v, R.id.w_title, 14f, s); sz(v, R.id.w_artist, 12f, s)
    }

    private fun scaleBig(v: RemoteViews, ctx: Context, w: Int, h: Int) {
        val s = scaleOf(w, h, 260, 120)
        btn(v, ctx, R.id.w_shuffle, 42, 8, s); btn(v, ctx, R.id.w_prev, 46, 8, s); btn(v, ctx, R.id.w_play, 56, 8, s)
        btn(v, ctx, R.id.w_next, 46, 8, s); btn(v, ctx, R.id.w_repeat, 42, 8, s); btn(v, ctx, R.id.w_sleep, 42, 8, s)
        btn(v, ctx, R.id.w_fav, 40, 9, s)
        dim(v, R.id.w_art, 84f, 84f, s)
        sz(v, R.id.w_title, 16f, s); sz(v, R.id.w_artist, 13f, s); sz(v, R.id.w_album, 12f, s); sz(v, R.id.w_speed, 11f, s)
        sz(v, R.id.w_elapsed, 11f, s); sz(v, R.id.w_remaining, 11f, s)
    }

    private fun scaleArt(v: RemoteViews, ctx: Context, w: Int, h: Int) {
        val s = scaleOf(w, h, 150, 150)
        btn(v, ctx, R.id.w_prev, 34, 6, s); btn(v, ctx, R.id.w_play, 42, 6, s); btn(v, ctx, R.id.w_next, 34, 6, s)
        sz(v, R.id.w_title, 13f, s); sz(v, R.id.w_artist, 11f, s)
    }

    private fun scaleQueue(v: RemoteViews, ctx: Context, w: Int, h: Int) {
        val s = scaleOf(w, h, 250, 180)
        btn(v, ctx, R.id.w_prev, 34, 6, s); btn(v, ctx, R.id.w_play, 38, 6, s); btn(v, ctx, R.id.w_next, 34, 6, s)
        sz(v, R.id.w_header, 14f, s); sz(v, R.id.w_sub, 11f, s)
    }

    private fun scaleSpeed(v: RemoteViews, w: Int, h: Int) {
        val s = scaleOf(w, h, 250, 110)
        sz(v, R.id.w_caption, 12f, s); sz(v, R.id.w_song, 12f, s); sz(v, R.id.w_readout, 26f, s); sz(v, R.id.w_readout2, 12f, s)
        for (c in intArrayOf(R.id.b_m1, R.id.b_m01, R.id.b_reset, R.id.b_p01, R.id.b_p1)) dim(v, c, null, 44f, minOf(s, 1f))
        for (c in intArrayOf(R.id.b_m05, R.id.b_m001, R.id.b_snap, R.id.b_p001, R.id.b_p05)) dim(v, c, null, 36f, minOf(s, 1f))
        for (t in intArrayOf(R.id.b_m1_label, R.id.b_m01_label, R.id.b_reset_label, R.id.b_p01_label, R.id.b_p1_label)) sz(v, t, 14f, minOf(s, 1.1f))
        for (t in intArrayOf(R.id.b_m05_label, R.id.b_m001_label, R.id.b_snap_label, R.id.b_p001_label, R.id.b_p05_label)) sz(v, t, 13f, minOf(s, 1.1f))
    }

    private fun scaleQuick(v: RemoteViews, ctx: Context, w: Int, h: Int) {
        val s = scaleOf(w, h, 250, 60)
        for (i in intArrayOf(R.id.q_shuffle_icon, R.id.q_daily_icon, R.id.q_fav_icon, R.id.q_resume_icon)) btn(v, ctx, i, 30, 3, s)
        for (t in intArrayOf(R.id.q_shuffle_label, R.id.q_daily_label, R.id.q_fav_label, R.id.q_resume_label)) sz(v, t, 11f, s)
    }

    private fun scaleStats(v: RemoteViews, w: Int, h: Int) {
        val s = scaleOf(w, h, 180, 110)
        sz(v, R.id.s_caption, 12f, s); sz(v, R.id.s_today, 28f, s); sz(v, R.id.s_week, 28f, s)
        sz(v, R.id.s_today_l, 11f, s); sz(v, R.id.s_week_l, 11f, s); sz(v, R.id.s_artist, 13f, s); sz(v, R.id.s_song, 13f, s)
    }

    private fun scaleMini(v: RemoteViews, ctx: Context, w: Int, h: Int) {
        val d = ctx.resources.displayMetrics.density
        val p = (minOf(w, h) * 0.28f * d).toInt()
        v.setViewPadding(R.id.w_play, p, p, p, p)
    }

    /** Right-hand time: what is left, or the whole length, as in Now Playing. */
    fun rightTime(ctx: Context, s: Snap): String =
        if (s.durMs <= 0) "" else if (ctx.app.settings.timeRemaining) "-" + formatTime((s.durMs - s.posMs).coerceAtLeast(0)) else formatTime(s.durMs)

    private fun icon(v: RemoteViews, id: Int, res: Int, color: Int) {
        v.setImageViewResource(id, res)
        v.setInt(id, "setColorFilter", color)
    }

    private fun text(v: RemoteViews, id: Int, s: String, color: Int) {
        v.setTextViewText(id, s)
        v.setTextColor(id, color)
    }

    private fun art(v: RemoteViews, id: Int, bmp: Bitmap?, l: Look) {
        if (bmp != null) {
            v.setInt(id, "setColorFilter", 0) // clears the tint a placeholder may have left
            v.setImageViewBitmap(id, bmp)
        } else {
            v.setImageViewResource(id, R.drawable.ic_w_note)
            v.setInt(id, "setColorFilter", l.dim)
        }
    }

    private fun vis(v: RemoteViews, id: Int, show: Boolean) = v.setViewVisibility(id, if (show) View.VISIBLE else View.GONE)

    fun open(ctx: Context, launch: String?, code: Int): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (launch != null) i.putExtra(EXTRA_LAUNCH, launch)
        return PendingIntent.getActivity(ctx, code, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    fun act(ctx: Context, action: String, code: Int, extras: (Intent.() -> Unit)? = null): PendingIntent {
        val i = Intent(ctx, PlayerWidget::class.java).setAction(action)
        extras?.invoke(i)
        return PendingIntent.getBroadcast(ctx, code, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /** A thin rounded progress bar drawn in the theme colours (the stock ProgressBar can't be tinted before Android 12). */
    fun progress(l: Look, frac: Float): Bitmap {
        val w = 480
        val h = 12
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = l.track
        c.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), h / 2f, h / 2f, paint)
        if (frac > 0f) {
            paint.color = l.accent
            c.drawRoundRect(RectF(0f, 0f, maxOf(h.toFloat(), w * frac.coerceIn(0f, 1f)), h.toFloat()), h / 2f, h / 2f, paint)
        }
        return b
    }

    fun frac(s: Snap) = if (s.durMs > 0) (s.posMs.toFloat() / s.durMs).coerceIn(0f, 1f) else 0f

    private fun controls(v: RemoteViews, ctx: Context, l: Look, s: Snap, codeBase: Int, tint: Int = l.text) {
        icon(v, R.id.w_prev, R.drawable.ic_w_prev, tint)
        icon(v, R.id.w_play, if (s.playing) R.drawable.ic_w_pause else R.drawable.ic_w_play, tint)
        icon(v, R.id.w_next, R.drawable.ic_w_next, tint)
        v.setOnClickPendingIntent(R.id.w_prev, act(ctx, ACT_PREV, codeBase + 1))
        v.setOnClickPendingIntent(R.id.w_play, act(ctx, ACT_PLAY, codeBase + 2))
        v.setOnClickPendingIntent(R.id.w_next, act(ctx, ACT_NEXT, codeBase + 3))
    }

    fun build(kind: WidgetKind, ctx: Context, l: Look, s: Snap, art: Bitmap?, wDp: Int, hDp: Int, id: Int): RemoteViews = when (kind) {
        WidgetKind.Bar -> bar(ctx, l, s, art, wDp, hDp)
        WidgetKind.Big -> big(ctx, l, s, art, wDp, hDp)
        WidgetKind.Art -> artWidget(ctx, l, s, art, wDp, hDp)
        WidgetKind.Queue -> queue(ctx, l, s, id, wDp, hDp)
        WidgetKind.Speed -> speed(ctx, l, s, wDp, hDp)
        WidgetKind.Quick -> quick(ctx, l, s, wDp, hDp)
        WidgetKind.Mini -> mini(ctx, l, s, art, wDp, hDp)
        WidgetKind.Stats -> stats(ctx, l, wDp, hDp)
    }

    private fun bar(ctx: Context, l: Look, s: Snap, art: Bitmap?, w: Int, h: Int): RemoteViews {
        val v = rv(ctx, R.layout.widget_player)
        card(v, ctx, l, w, h)
        scaleBar(v, ctx, w, h)
        seek(v, ctx, s.durMs > 0, 700)
        art(v, R.id.w_art, art, l)
        text(v, R.id.w_title, s.title, l.text)
        text(v, R.id.w_artist, s.artist, l.dim)
        controls(v, ctx, l, s, 100)
        vis(v, R.id.w_prev, w >= 210)
        vis(v, R.id.w_next, w >= 170)
        v.setImageViewBitmap(R.id.w_progress, progress(l, frac(s)))
        val now = open(ctx, if (s.has) "now" else null, 110)
        v.setOnClickPendingIntent(R.id.widget_root, now)
        v.setOnClickPendingIntent(R.id.w_art, now)
        v.setOnClickPendingIntent(R.id.w_text, now)
        return v
    }

    private fun big(ctx: Context, l: Look, s: Snap, art: Bitmap?, w: Int, h: Int): RemoteViews {
        val v = rv(ctx, R.layout.widget_big)
        card(v, ctx, l, w, h)
        scaleBig(v, ctx, w, h)
        seek(v, ctx, s.durMs > 0, 800)
        art(v, R.id.w_art, art, l)
        text(v, R.id.w_title, s.title, l.text)
        text(v, R.id.w_artist, s.artist, l.dim)
        text(v, R.id.w_album, s.album, l.dim)
        val st = rateToSemitones(s.speed.toDouble())
        text(v, R.id.w_speed, "×%.3f  ·  %+.2f st".format(s.speed, st), l.accent)
        vis(v, R.id.w_album, h >= 130 && s.album.isNotEmpty())
        vis(v, R.id.w_speed, abs(s.speed - 1f) > 0.0005f)
        vis(v, R.id.w_times, h >= 130)
        text(v, R.id.w_elapsed, formatTime(s.posMs), l.dim)
        text(v, R.id.w_remaining, rightTime(ctx, s), l.dim)
        v.setOnClickPendingIntent(R.id.w_remaining, act(ctx, ACT_TIMEMODE, 207))
        v.setImageViewBitmap(R.id.w_progress, progress(l, frac(s)))

        controls(v, ctx, l, s, 200)
        icon(v, R.id.w_sleep, R.drawable.ic_w_sleep, if (ctx.app.sleepTimer.active) l.accent else l.dim)
        v.setOnClickPendingIntent(R.id.w_sleep, act(ctx, ACT_SLEEP, 208))
        vis(v, R.id.w_sleep, w >= 260)
        icon(v, R.id.w_shuffle, R.drawable.ic_w_shuffle, if (s.shuffle) l.accent else l.dim)
        icon(
            v, R.id.w_repeat,
            if (s.repeat == Player.REPEAT_MODE_ONE) R.drawable.ic_w_repeat_one else R.drawable.ic_w_repeat,
            if (s.repeat != Player.REPEAT_MODE_OFF) l.accent else l.dim,
        )
        icon(v, R.id.w_fav, if (s.fav) R.drawable.ic_w_heart else R.drawable.ic_w_heart_off, if (s.fav) l.accent else l.dim)
        v.setOnClickPendingIntent(R.id.w_shuffle, act(ctx, ACT_SHUFFLE, 204))
        v.setOnClickPendingIntent(R.id.w_repeat, act(ctx, ACT_REPEAT, 205))
        v.setOnClickPendingIntent(R.id.w_fav, act(ctx, ACT_FAV, 206))
        vis(v, R.id.w_shuffle, w >= 220)
        vis(v, R.id.w_repeat, w >= 220)
        vis(v, R.id.w_progress, h >= 100)
        vis(v, R.id.w_seek, h >= 100)
        val now = open(ctx, if (s.has) "now" else null, 210)
        v.setOnClickPendingIntent(R.id.widget_root, now)
        v.setOnClickPendingIntent(R.id.w_art, now)
        v.setOnClickPendingIntent(R.id.w_text, now)
        return v
    }

    private fun artWidget(ctx: Context, l: Look, s: Snap, art: Bitmap?, w: Int, h: Int): RemoteViews {
        val v = rv(ctx, R.layout.widget_art)
        card(v, ctx, l, w, h)
        scaleArt(v, ctx, w, h)
        val white = 0xFFFFFFFF.toInt()
        art(v, R.id.w_art, art, l)
        // Over a cover the text sits on a dark fade and is white; without one it uses the theme text colour.
        val on = if (art != null) white else l.text
        vis(v, R.id.w_scrim, art != null)
        text(v, R.id.w_title, s.title, on)
        text(v, R.id.w_artist, s.artist, if (art != null) 0xCCFFFFFF.toInt() else l.dim)
        controls(v, ctx, l, s, 300, on)
        vis(v, R.id.w_prev, w >= 190)
        vis(v, R.id.w_next, w >= 150)
        vis(v, R.id.w_artist, w >= 150)
        val now = open(ctx, if (s.has) "now" else null, 310)
        v.setOnClickPendingIntent(R.id.widget_root, now)
        v.setOnClickPendingIntent(R.id.w_art, now)
        v.setOnClickPendingIntent(R.id.w_text, now)
        return v
    }

    private fun queue(ctx: Context, l: Look, s: Snap, id: Int, w: Int, h: Int): RemoteViews {
        val v = rv(ctx, R.layout.widget_queue)
        card(v, ctx, l, w, h)
        scaleQueue(v, ctx, w, h)
        text(v, R.id.w_header, if (s.queueSize > 0) ctx.app.queues.activeName else "Up next", l.text)
        text(
            v, R.id.w_sub,
            if (s.queueSize > 0) "${s.queueSize} songs · ${formatTime(QueueSnapshot.totalMs)} · ${formatTime(QueueSnapshot.leftMs)} left" else "",
            l.dim,
        )
        vis(v, R.id.w_sub, s.queueSize > 0 && h >= 120)
        text(v, R.id.w_empty, "Nothing queued. Tap to open MusivaR.", l.dim)
        controls(v, ctx, l, s, 400)
        val svc = Intent(ctx, QueueWidgetService::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        svc.data = Uri.parse(svc.toUri(Intent.URI_INTENT_SCHEME))
        v.setRemoteAdapter(R.id.w_list, svc)
        v.setEmptyView(R.id.w_list, R.id.w_empty)
        val tmpl = Intent(ctx, PlayerWidget::class.java).setAction(ACT_JUMP)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (android.os.Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        v.setPendingIntentTemplate(R.id.w_list, PendingIntent.getBroadcast(ctx, 410, tmpl, flags))
        val now = open(ctx, if (s.has) "now" else null, 411)
        v.setOnClickPendingIntent(R.id.w_header, now)
        v.setOnClickPendingIntent(R.id.w_empty, now)
        return v
    }

    private fun speed(ctx: Context, l: Look, s: Snap, w: Int, h: Int): RemoteViews {
        val v = rv(ctx, R.layout.widget_speed)
        card(v, ctx, l, w, h)
        scaleSpeed(v, w, h)
        val st = rateToSemitones(s.speed.toDouble())
        text(v, R.id.w_caption, "Varispeed", l.dim)
        text(v, R.id.w_song, if (s.has) s.title else "", l.dim)
        text(v, R.id.w_readout, "%+.2f st".format(st), l.text)
        text(v, R.id.w_readout2, "×%.4f  ·  A4 = %.1f Hz".format(s.speed, 440.0 * s.speed), l.dim)
        vis(v, R.id.w_head, h >= 120)
        vis(v, R.id.w_readout2, h >= 100)
        val off = abs(st) > 0.005
        val chips = listOf(
            Triple(R.id.b_m1, -1.0, 500), Triple(R.id.b_m01, -0.1, 501), Triple(R.id.b_p01, 0.1, 503), Triple(R.id.b_p1, 1.0, 504),
        )
        for ((bid, delta, code) in chips) {
            v.setOnClickPendingIntent(bid, act(ctx, ACT_SPEED, code) { putExtra("delta", delta) })
        }
        v.setOnClickPendingIntent(R.id.b_reset, act(ctx, ACT_SPEED, 502) { putExtra("reset", true) })
        // Fine row: half a semitone, one cent-ish step, and snap to the nearest semitone.
        val fine = listOf(
            Triple(R.id.b_m05, -0.5, 520), Triple(R.id.b_m001, -0.01, 521), Triple(R.id.b_p001, 0.01, 523), Triple(R.id.b_p05, 0.5, 524),
        )
        for ((bid, delta, code) in fine) v.setOnClickPendingIntent(bid, act(ctx, ACT_SPEED, code) { putExtra("delta", delta) })
        v.setOnClickPendingIntent(R.id.b_snap, act(ctx, ACT_SPEED, 522) { putExtra("snap", true) })
        for (bg in intArrayOf(R.id.b_m05_bg, R.id.b_m001_bg, R.id.b_snap_bg, R.id.b_p001_bg, R.id.b_p05_bg)) v.setInt(bg, "setColorFilter", l.chip)
        for (lbl in intArrayOf(R.id.b_m05_label, R.id.b_m001_label, R.id.b_snap_label, R.id.b_p001_label, R.id.b_p05_label)) v.setTextColor(lbl, l.text)
        vis(v, R.id.w_row2, h >= 150)
        for (bg in intArrayOf(R.id.b_m1_bg, R.id.b_m01_bg, R.id.b_p01_bg, R.id.b_p1_bg)) v.setInt(bg, "setColorFilter", l.chip)
        v.setInt(R.id.b_reset_bg, "setColorFilter", if (off) l.p.selection.toArgb() else l.chip)
        for (lbl in intArrayOf(R.id.b_m1_label, R.id.b_m01_label, R.id.b_p01_label, R.id.b_p1_label)) v.setTextColor(lbl, l.text)
        v.setTextColor(R.id.b_reset_label, if (off) l.p.selectionText.toArgb() else l.text)
        v.setOnClickPendingIntent(R.id.widget_root, open(ctx, if (s.has) "now" else null, 510))
        return v
    }

    private fun quick(ctx: Context, l: Look, s: Snap, w: Int, h: Int): RemoteViews {
        val v = rv(ctx, R.layout.widget_quick)
        card(v, ctx, l, w, h)
        scaleQuick(v, ctx, w, h)
        fun btn(box: Int, iconId: Int, labelId: Int, res: Int, pi: PendingIntent) {
            icon(v, iconId, res, l.accent)
            v.setTextColor(labelId, l.text)
            vis(v, labelId, h >= 66)
            v.setOnClickPendingIntent(box, pi)
        }
        btn(R.id.q_shuffle, R.id.q_shuffle_icon, R.id.q_shuffle_label, R.drawable.ic_w_shuffle, open(ctx, "shuffle", 600))
        btn(R.id.q_daily, R.id.q_daily_icon, R.id.q_daily_label, R.drawable.ic_w_spark, open(ctx, "daily", 601))
        btn(R.id.q_fav, R.id.q_fav_icon, R.id.q_fav_label, R.drawable.ic_w_heart, open(ctx, "favorites", 602))
        btn(
            R.id.q_resume, R.id.q_resume_icon, R.id.q_resume_label,
            if (s.playing) R.drawable.ic_w_pause else R.drawable.ic_w_play, act(ctx, ACT_RESUME, 603),
        )
        v.setTextViewText(R.id.q_resume_label, if (s.playing) "Pause" else "Resume")
        return v
    }

    private fun mini(ctx: Context, l: Look, s: Snap, art: Bitmap?, w: Int, h: Int): RemoteViews {
        val v = rv(ctx, R.layout.widget_mini)
        card(v, ctx, l, w, h)
        scaleMini(v, ctx, w, h)
        art(v, R.id.w_art, art, l)
        vis(v, R.id.w_scrim, art != null)
        icon(v, R.id.w_play, if (s.playing) R.drawable.ic_w_pause else R.drawable.ic_w_play, if (art != null) 0xFFFFFFFF.toInt() else l.text)
        v.setOnClickPendingIntent(R.id.w_play, act(ctx, ACT_PLAY, 900))
        v.setOnClickPendingIntent(R.id.w_art, open(ctx, if (s.has) "now" else null, 901))
        return v
    }

    private fun stats(ctx: Context, l: Look, w: Int, h: Int): RemoteViews {
        val v = rv(ctx, R.layout.widget_stats)
        card(v, ctx, l, w, h)
        scaleStats(v, w, h)
        val d = WidgetStats.get(ctx)
        text(v, R.id.s_caption, "Listening", l.dim)
        text(v, R.id.s_today, d.today.toString(), l.accent)
        text(v, R.id.s_week, d.week.toString(), l.accent)
        text(v, R.id.s_today_l, "plays today", l.dim)
        text(v, R.id.s_week_l, "last 7 days", l.dim)
        text(v, R.id.s_artist, if (d.topArtist.isEmpty()) "No plays this week yet" else "Artist: ${d.topArtist} (${d.topArtistPlays})", l.text)
        text(v, R.id.s_song, if (d.topSong.isEmpty()) "" else "Song: ${d.topSong} (${d.topSongPlays})", l.text)
        vis(v, R.id.s_song, h >= 120 && d.topSong.isNotEmpty())
        vis(v, R.id.s_artist, h >= 100)
        v.setOnClickPendingIntent(R.id.widget_root, open(ctx, null, 910))
        return v
    }
}
