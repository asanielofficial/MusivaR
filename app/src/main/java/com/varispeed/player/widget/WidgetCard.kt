package com.varispeed.player.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.varispeed.player.ui.ThemeStyle

/**
 * The widget background drawn per theme style, from the same recipes as the app: bevel gets the two-ring raised edge,
 * gel and glass the window gradient, glass its sheen, and a title stripe along the top. Opacity and corner radius come from Settings.
 */
internal object WidgetCard {
    private val cache = android.util.LruCache<String, Bitmap>(16)

    private fun a(c: Color, alpha: Float, mul: Float) = c.copy(alpha = (alpha * mul).coerceIn(0f, 1f)).toArgb()

    fun render(ctx: Context, l: Look, wDp: Int, hDp: Int): Bitmap {
        val w = wDp.coerceIn(40, 700)
        val h = hDp.coerceIn(40, 700)
        val key = "${l.style}|${l.p.face}|${l.p.title1}|${l.p.edge}|${l.fx}|${l.opacity}|${l.radius}|$w|$h"
        cache.get(key)?.let { return it }
        val d = ctx.resources.displayMetrics.density
        val scale = minOf(d, 640f / maxOf(w, h))
        val pw = (w * scale).toInt().coerceAtLeast(16)
        val ph = (h * scale).toInt().coerceAtLeast(16)
        val u = scale // one dp in this bitmap
        val bmp = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888)
        draw(Canvas(bmp), l, pw.toFloat(), ph.toFloat(), u, hDp)
        cache.put(key, bmp)
        return bmp
    }

    private fun draw(c: Canvas, l: Look, w: Float, h: Float, u: Float, hDp: Int) {
        val p = l.p
        val alpha = l.opacity / 100f
        val r = (if (l.radius >= 0) l.radius.toFloat() else when (l.style) { ThemeStyle.Bevel -> 0f; ThemeStyle.Material -> 24f; else -> 8f }) * u
        val rect = RectF(0f, 0f, w, h)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val dim = if (l.dark) 0.5f else 1f

        // Face, with the window gradient (and glass sheen) over it.
        paint.color = a(p.face, alpha, 1f)
        c.drawRoundRect(rect, r, r, paint)
        if (l.style != ThemeStyle.Material) {
            if (l.fx.windowGradient > 0f) {
                val top = androidx.compose.ui.graphics.lerp(p.face, Color.White, l.fx.windowGradient.coerceIn(0f, 1f))
                paint.shader = LinearGradient(0f, 0f, 0f, h * 0.6f, a(top, alpha, 1f), a(p.face, alpha, 1f), Shader.TileMode.CLAMP)
                c.drawRoundRect(rect, r, r, paint)
            }
            if (l.fx.windowSheen > 0f) {
                val reach = w * 0.38f
                paint.shader = LinearGradient(0f, 0f, reach, reach, a(Color.White, alpha, l.fx.windowSheen * dim), a(Color.White, 0f, 1f), Shader.TileMode.CLAMP)
                c.drawRoundRect(rect, r, r, paint)
            }
            paint.shader = null
        }

        // Title stripe (spec: 5 px inset 3, title1; glass: title2). Left out of strips too short to carry it.
        if (l.style != ThemeStyle.Material && hDp >= 90) {
            val inset = 3 * u
            paint.color = a(if (l.style == ThemeStyle.Glass) p.title2 else p.title1, alpha, 1f)
            val sr = maxOf(0f, r - inset)
            c.drawRoundRect(RectF(inset, inset, w - inset, inset + 4 * u), sr, sr, paint)
        }

        // Edges.
        paint.style = Paint.Style.STROKE
        when {
            l.style == ThemeStyle.Material -> {}
            l.style == ThemeStyle.Bevel && r == 0f -> {
                val t = maxOf(1f, u)
                fun ring(inset: Float, tl: Color, br: Color) {
                    val x0 = inset; val y0 = inset; val x1 = w - inset; val y1 = h - inset
                    paint.strokeWidth = t
                    paint.color = a(tl, alpha, 1f)
                    c.drawLine(x0, y0 + t / 2, x1, y0 + t / 2, paint); c.drawLine(x0 + t / 2, y0, x0 + t / 2, y1, paint)
                    paint.color = a(br, alpha, 1f)
                    c.drawLine(x0, y1 - t / 2, x1, y1 - t / 2, paint); c.drawLine(x1 - t / 2, y0, x1 - t / 2, y1, paint)
                }
                ring(0f, p.edge, p.dark)
                ring(t, p.light, p.shadow)
            }
            else -> {
                paint.strokeWidth = maxOf(1f, u)
                paint.color = a(if (l.style == ThemeStyle.Glass) p.dark else p.shadow, alpha, 1f)
                val half = paint.strokeWidth / 2
                c.drawRoundRect(RectF(half, half, w - half, h - half), maxOf(0f, r - half), maxOf(0f, r - half), paint)
            }
        }
    }
}
