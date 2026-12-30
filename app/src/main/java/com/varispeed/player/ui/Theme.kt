package com.varispeed.player.ui

import android.content.SharedPreferences
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.math.sqrt

/** Theme and mode are two separate settings (THEMING.md section 1). */
enum class ThemeMode(val label: String) { Light("Light"), Dark("Dark") }

/** The themes. [id] is what gets saved; an unknown id falls back to [Bevel]. The old ids classic, luna and aero still load. */
enum class ThemeStyle(val id: String, val label: String) {
    Bevel("bevel", "Bevel"),
    Gel("gel", "Gel"),
    Glass("glass", "Glass"),
    Material("material", "Material You (flat)");

    companion object {
        fun fromId(id: String?): ThemeStyle = entries.firstOrNull { it.id == id } ?: when (id) {
            "luna" -> Gel
            "aero" -> Glass
            else -> Bevel
        }
    }
}

data class AppTheme(
    val mode: ThemeMode = ThemeMode.Light,
    val style: ThemeStyle = ThemeStyle.Bevel,
    /** Bottom tab bar shows text under the icons. */
    val tabLabels: Boolean = true,
    /** Multiplies all text sizes. */
    val textScale: Float = 1f,
    /** The Color setting: id from [ThemeColours]. "default" keeps the theme's own colours. */
    val colour: String = "default",
    /** Id of the user's own theme in use ("" = a built-in one); [custom] is that theme's current contents. */
    val customId: String = "",
    val custom: CustomTheme? = null,
    /** Typeface for the whole app: default, serif, mono or rounded. */
    val font: String = "default",
)

class ThemeStore(private val prefs: SharedPreferences, filesDir: java.io.File) {
    val customs = CustomThemes(java.io.File(filesDir, "themes.json"))

    var theme by mutableStateOf(load())
        private set

    /** Re-reads the chosen custom theme (after it was edited, imported or deleted). */
    fun refresh() {
        val c = customs.find(theme.customId)
        theme = if (theme.customId.isNotEmpty() && c == null) theme.copy(customId = "", custom = null) else theme.copy(custom = c)
        if (theme.customId.isEmpty()) prefs.edit().putString("t_custom", "").apply()
    }

    fun update(t: AppTheme) {
        theme = t
        prefs.edit()
            .putString(K_THEME, t.style.id)
            .putBoolean(K_DARK, t.mode == ThemeMode.Dark)
            .putString("colour", t.colour)
            .putBoolean("t_tablabels", t.tabLabels)
            .putFloat("t_textscale", t.textScale)
            .putString("t_custom", t.customId)
            .putString("t_font", t.font)
            .apply()
    }

    private fun load(): AppTheme {
        val d = AppTheme()
        return AppTheme(
            mode = if (prefs.getBoolean(K_DARK, false)) ThemeMode.Dark else ThemeMode.Light,
            style = ThemeStyle.fromId(prefs.getString(K_THEME, null)),
            colour = ThemeColours.find(prefs.getString("colour", null)).id,
            tabLabels = prefs.getBoolean("t_tablabels", d.tabLabels),
            textScale = prefs.getFloat("t_textscale", d.textScale).coerceIn(0.8f, 1.4f),
            customId = prefs.getString("t_custom", "").orEmpty().takeIf { customs.find(it) != null }.orEmpty(),
            custom = customs.find(prefs.getString("t_custom", null)),
            font = prefs.getString("t_font", "default") ?: "default",
        )
    }

    private companion object {
        const val K_THEME = "theme"
        const val K_DARK = "darkMode"
    }
}

// ---- Fixed values from THEMING.md section 4 ---------------------------------------------------

/** Constants the recipes fix independently of the palette. Together with ThemePalettes.kt, the only colour literals. */
object Fixed {
    val lunaOutlineLight = Color(0xFF24518F)
    val lunaOutlineDark = Color(0xFF6D8FC2)
    val titleBtnLuna = Color(0xFF2F6FEA)
    val titleBtnAeroLight = Color(0xFFBDD3EA)
    val titleBtnAeroDark = Color(0xFF46627F)
    val aeroHoverTopLight = Color(0xFFEAF6FD)
    val aeroHoverBottomLight = Color(0xFFA7D9F5)
    val aeroHoverTopDark = Color(0xFF40637F)
    val aeroHoverBottomDark = Color(0xFF27465F)
    val white = Color.White
    val black = Color.Black
}

/** `darker(c, a)` = c / (1 + a) per channel. */
fun darker(c: Color, a: Float) = Color(c.red / (1 + a), c.green / (1 + a), c.blue / (1 + a), c.alpha)

/** `brighter(c, a)` = 1 - (1 - c) / (1 + a) per channel. */
fun brighter(c: Color, a: Float) = Color(1 - (1 - c.red) / (1 + a), 1 - (1 - c.green) / (1 + a), 1 - (1 - c.blue) / (1 + a), c.alpha)

/** A palette is dark when sqrt(0.241 r² + 0.691 g² + 0.068 b²) of `face` is below 0.5. */
fun isDarkPalette(p: Palette) =
    sqrt(0.241f * p.face.red * p.face.red + 0.691f * p.face.green * p.face.green + 0.068f * p.face.blue * p.face.blue) < 0.5f

/** The resolved look handed to every component: the palette, the style that decides how edges are drawn, and the mode. */
@Immutable
class Luna(val style: ThemeStyle, val dark: Boolean, val p: Palette, val base: ColorScheme? = null, val fx: Effects = Effects.forStyle(style.id)) {
    /** Always true now: every theme is custom drawn. Kept so call sites read the same as before. */
    val enabled: Boolean get() = true
    val panel: Color get() = p.face
    val list: Color get() = p.window
    val text: Color get() = p.text
    val titleText: Color get() = p.titleText
    val bevel: Boolean get() = style == ThemeStyle.Bevel

    /** The flat Material You theme: no edges or gradients, rounded shapes, filled buttons. */
    val flat: Boolean get() = style == ThemeStyle.Material
    val radius get() = if (flat) 14.dp else fx.radius.dp
    val buttonShape: androidx.compose.ui.graphics.Shape get() = if (flat) RoundedCornerShape(50) else RoundedCornerShape(radius)
}

val LocalLuna = staticCompositionLocalOf { Luna(ThemeStyle.Bevel, false, Palettes.bevelLight) }

fun buildLuna(t: AppTheme, ctx: android.content.Context? = null): Luna {
    val dark = t.mode == ThemeMode.Dark
    // With the Color setting at "default", Material widgets use the real (wallpaper) scheme; otherwise the palette decides.
    val base = if (t.style == ThemeStyle.Material && t.colour == "default") materialScheme(ctx, dark) else null
    val c = t.custom
    if (c != null) {
        // Some looks are dark in both modes, so ask the colours rather than the mode.
        val p = paletteFor(t, ctx)
        return Luna(ThemeStyle.fromId(c.base), isDarkPalette(p), p, null, c.fx)
    }
    return Luna(t.style, dark, paletteFor(t, ctx), base)
}

/** The palette for all three settings: mode, theme and Color. */
fun paletteFor(t: AppTheme, ctx: android.content.Context? = null): Palette {
    val dark = t.mode == ThemeMode.Dark
    val c = t.custom
    val style = if (c != null) ThemeStyle.fromId(c.base) else t.style
    val base = when {
        c != null -> c.palette(dark)
        t.style == ThemeStyle.Material -> materialPalette(materialScheme(ctx, dark))
        else -> Palettes.of(t.style.id, dark)
    }
    val colour = ThemeColours.find(t.colour).value ?: return if (c != null && !c.id.startsWith(ThemePresets.PREFIX)) base else readable(base)
    return readable(withColour(base, style, dark, colour))
}

/**
 * Small contrast fixes where the spec's own values fall below 4.5:1 (selected text, title text). Text keeps its colour
 * and the background is darkened a little; failing that, the text turns black.
 */
private fun readable(p: Palette): Palette {
    fun darken(c: Color, a: Float) = Color(c.red / (1f + a), c.green / (1f + a), c.blue / (1f + a), c.alpha)
    var out = p
    if (contrast(out.selectionText, out.selection) < 4.5f) {
        var sel = out.selection
        var a = 0f
        while (a < 0.35f && contrast(out.selectionText, sel) < 4.5f) { a += 0.05f; sel = darken(out.selection, a) }
        out = if (contrast(out.selectionText, sel) >= 4.5f) out.copy(selection = sel)
        else if (contrast(Fixed.black, out.selection) >= 4.5f) out.copy(selectionText = Fixed.black)
        else out.copy(selection = sel)
    }
    fun worst(pp: Palette) = minOf(contrast(pp.titleText, pp.title1), contrast(pp.titleText, pp.title2))
    // Title text is large and bold, so 3:1 is enough and the bars keep their full colour.
    if (worst(out) < 3f) {
        var a = 0f
        var t = out
        while (a < 0.3f && worst(t) < 3f) { a += 0.05f; t = out.copy(title1 = darken(out.title1, a), title2 = darken(out.title2, a)) }
        if (worst(t) > worst(out)) out = t
    }
    return out
}

// ---- The Color setting (THEMING.md, "Color") ---------------------------------------------------

private fun linear(v: Float) = if (v <= 0.04045f) v / 12.92f else Math.pow(((v + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()

/** WCAG relative luminance. */
private fun relLum(c: Color) = 0.2126f * linear(c.red) + 0.7152f * linear(c.green) + 0.0722f * linear(c.blue)

internal fun contrast(a: Color, b: Color): Float {
    val x = relLum(a); val y = relLum(b)
    return (maxOf(x, y) + 0.05f) / (minOf(x, y) + 0.05f)
}

/** HSB components of [c]: hue 0..1, saturation 0..1, brightness 0..1. */
private fun hsb(c: Color): FloatArray {
    val mx = maxOf(c.red, c.green, c.blue); val mn = minOf(c.red, c.green, c.blue)
    val d = mx - mn
    val h = when {
        d == 0f -> 0f
        mx == c.red -> ((c.green - c.blue) / d).let { if (it < 0) it + 6f else it } / 6f
        mx == c.green -> ((c.blue - c.red) / d + 2f) / 6f
        else -> ((c.red - c.green) / d + 4f) / 6f
    }
    return floatArrayOf(h, if (mx == 0f) 0f else d / mx, mx)
}

private fun fromHsb(h: Float, s: Float, v: Float, alpha: Float = 1f): Color {
    val hh = (h - kotlin.math.floor(h)) * 6f
    val i = hh.toInt(); val f = hh - i
    val p = v * (1 - s); val q = v * (1 - s * f); val t = v * (1 - s * (1 - f))
    return when (i % 6) {
        0 -> Color(v, t, p, alpha); 1 -> Color(q, v, p, alpha); 2 -> Color(p, v, t, alpha)
        3 -> Color(p, q, v, alpha); 4 -> Color(t, p, v, alpha); else -> Color(v, p, q, alpha)
    }
}

/** [c] with another hue and saturation at the same luminance. Too-dark hues give up saturation instead. */
private fun sameLuminance(c: Color, hue: Float, sat: Float): Color {
    val target = relLum(c)
    val fade = relLum(fromHsb(hue, sat, 1f)) < target
    fun trial(x: Float) = if (fade) fromHsb(hue, sat * (1f - x), 1f) else fromHsb(hue, sat, x)
    var low = 0f; var high = 1f
    repeat(16) { val mid = (low + high) / 2f; if (relLum(trial(mid)) < target) low = mid else high = mid }
    return trial((low + high) / 2f).copy(alpha = c.alpha)
}

private fun orElse(c: Color, fallback: Color) = if (c == Color.Unspecified) fallback else c

/** Recolours any theme: selection, its text, the waveform, title bars, field borders and (luna, aero) button accents. */
fun withColour(original: Palette, style: ThemeStyle, dark: Boolean, colour: Color): Palette {
    val strength = minOf(1f, hsb(colour)[1] * 2f) // muted for greyish colours
    val hue = hsb(colour)[0]
    fun tint(c: Color) = sameLuminance(c, hue, hsb(c)[1] * strength)
    val selText = if (contrast(colour, Fixed.white) >= contrast(colour, Fixed.black)) Fixed.white else Fixed.black
    var p = original.copy(selection = colour, selectionText = selText, wave = if (dark) brighter(colour, 0.5f) else colour)
    p = p.copy(title1 = tint(original.title1), title2 = tint(original.title2), border = tint(original.border))
    fun worst(text: Color) = minOf(contrast(text, p.title1), contrast(text, p.title2))
    if (worst(p.titleText) < 3f) p = p.copy(titleText = if (worst(Fixed.white) >= worst(Fixed.black)) Fixed.white else Fixed.black)
    val luna = style == ThemeStyle.Gel
    val aero = style == ThemeStyle.Glass
    if (luna || aero) {
        val outline = if (luna) (if (dark) Fixed.lunaOutlineDark else Fixed.lunaOutlineLight) else original.dark
        val button = if (luna) Fixed.titleBtnLuna else if (dark) Fixed.titleBtnAeroDark else Fixed.titleBtnAeroLight
        p = p.copy(buttonOutline = tint(orElse(original.buttonOutline, outline)), titleButton = tint(orElse(original.titleButton, button)))
    }
    if (aero) { // luna keeps its contrasting hover ring
        p = p.copy(
            hover = tint(original.hover),
            hoverTop = tint(orElse(original.hoverTop, if (dark) Fixed.aeroHoverTopDark else Fixed.aeroHoverTopLight)),
            hoverBottom = tint(orElse(original.hoverBottom, if (dark) Fixed.aeroHoverBottomDark else Fixed.aeroHoverBottomLight)),
        )
    }
    return p
}

private fun contrastRatio(a: Color, b: Color): Float {
    val x = a.luminance() + 0.05f
    val y = b.luminance() + 0.05f
    return if (x > y) x / y else y / x
}

/** Material roles for the widgets that are not custom drawn (menus, dialogs, text fields, list items). */
private fun schemeFor(l: Luna): ColorScheme {
    l.base?.let { return it }
    val p = l.p
    val base = if (l.dark) darkColorScheme() else lightColorScheme()
    // `primary` tints icons and text on face/window, so use `wave` where it reads at 4.5:1 on both, else plain `text`.
    val accent = if (contrastRatio(p.wave, p.face) >= 4.5f && contrastRatio(p.wave, p.window) >= 4.5f) p.wave else p.text
    return base.copy(
        primary = accent, onPrimary = p.window,
        primaryContainer = p.selection, onPrimaryContainer = p.selectionText,
        secondary = accent, onSecondary = p.window,
        secondaryContainer = p.selection, onSecondaryContainer = p.selectionText,
        background = p.face, onBackground = p.text,
        surface = p.face, onSurface = p.text,
        surfaceVariant = p.light, onSurfaceVariant = p.text,
        surfaceTint = accent,
        surfaceContainerLowest = p.window, surfaceContainerLow = p.window,
        // Menus use surfaceContainer: `face` in bevel, `window` otherwise. Dialogs use surfaceContainerHigh: `face`.
        surfaceContainer = if (l.bevel) p.face else if (l.flat) p.light else p.window,
        surfaceContainerHigh = if (l.flat) p.light else p.face, surfaceContainerHighest = p.light,
        outline = p.border, outlineVariant = p.shadow,
    )
}

/** Typefaces the user can pick for the whole app. */
val FONTS = listOf("default" to "Default", "serif" to "Serif", "mono" to "Monospace")

private fun typographyFor(font: String): androidx.compose.material3.Typography {
    val base = androidx.compose.material3.Typography()
    val family = when (font) {
        "serif" -> androidx.compose.ui.text.font.FontFamily.Serif
        "mono" -> androidx.compose.ui.text.font.FontFamily.Monospace
        else -> return base
    }
    return androidx.compose.material3.Typography(
        displayLarge = base.displayLarge.copy(fontFamily = family), displayMedium = base.displayMedium.copy(fontFamily = family),
        displaySmall = base.displaySmall.copy(fontFamily = family), headlineLarge = base.headlineLarge.copy(fontFamily = family),
        headlineMedium = base.headlineMedium.copy(fontFamily = family), headlineSmall = base.headlineSmall.copy(fontFamily = family),
        titleLarge = base.titleLarge.copy(fontFamily = family), titleMedium = base.titleMedium.copy(fontFamily = family),
        titleSmall = base.titleSmall.copy(fontFamily = family), bodyLarge = base.bodyLarge.copy(fontFamily = family),
        bodyMedium = base.bodyMedium.copy(fontFamily = family), bodySmall = base.bodySmall.copy(fontFamily = family),
        labelLarge = base.labelLarge.copy(fontFamily = family), labelMedium = base.labelMedium.copy(fontFamily = family),
        labelSmall = base.labelSmall.copy(fontFamily = family),
    )
}

@Composable
fun MusivaRTheme(store: ThemeStore, content: @Composable () -> Unit) {
    val t = store.theme
    val ctx = LocalContext.current
    val luna = remember(t.mode, t.style, t.colour, t.custom) { buildLuna(t, ctx) }
    val scheme = remember(luna) { schemeFor(luna) }
    val dark = luna.dark

    // Keep status/navigation bar icon colors in step with the chosen mode.
    val activity = ctx as? ComponentActivity
    DisposableEffect(activity, dark) {
        val clear = android.graphics.Color.TRANSPARENT
        val style = if (dark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear)
        activity?.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
        onDispose { }
    }

    val base = LocalDensity.current
    val density = remember(base, t.textScale) { Density(base.density, base.fontScale * t.textScale) }
    val shape = RoundedCornerShape(luna.radius)
    val shapes = Shapes(shape, shape, shape, shape, shape)
    val typography = remember(t.font) { typographyFor(t.font) }
    MaterialTheme(colorScheme = scheme, shapes = shapes, typography = typography) {
        CompositionLocalProvider(LocalLuna provides luna, LocalDensity provides density) { content() }
    }
}
