package com.varispeed.player.ui

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.min

enum class ThemeMode(val label: String) { System("System"), Light("Light"), Dark("Dark") }

enum class ThemeStyle(val label: String) {
    MaterialYou("Material You"),
    Classic("Classic"),
    /** Windows XP "Luna": bevels, gradient buttons, blue title bar. (Kept as `Aero` so saved settings still load.) */
    Aero("Luna (XP)"),
}

/** Luna color schemes. In dark mode the title bars are darkened and the body goes charcoal. */
enum class Backdrop(
    val label: String,
    val title: List<Color>,
    val titleText: Color,
    val desktop: List<Color>,
    /** Hue used to tint panels and buttons so they match the title bar instead of clashing with it. */
    val tint: Color,
) {
    Blue(
        "Blue",
        listOf(Color(0xFF3F8CFF), Color(0xFF0A5BE8), Color(0xFF0053D6), Color(0xFF0A46B4)),
        Color.White,
        listOf(Color(0xFF5A8FE8), Color(0xFF2A62C9)),
        Color(0xFF2F6BD8),
    ),
    Olive(
        "Olive green",
        listOf(Color(0xFF7C9A47), Color(0xFF5F7F33), Color(0xFF547429), Color(0xFF466020)),
        Color.White,
        listOf(Color(0xFFA8BE76), Color(0xFF6F8F3E)),
        Color(0xFF6F8F3E),
    ),
    Silver(
        "Silver",
        listOf(Color(0xFFE9EAF2), Color(0xFFC9CBDB), Color(0xFFB4B7CE), Color(0xFF9DA0BA)),
        Color(0xFF1A1A1A),
        listOf(Color(0xFFD5D7E3), Color(0xFF9EA2BD)),
        Color(0xFF8087A8),
    ),
}

/** Where Luna gets the color of its gray-ish panels and buttons. */
enum class Tone(val label: String) {
    Palette("Match palette"),
    Accent("Match accent"),
    Classic("Classic beige"),
    Clean("Clean white"),
}

data class AppTheme(
    val mode: ThemeMode = ThemeMode.System,
    val style: ThemeStyle = ThemeStyle.Classic,
    /** ARGB. Used by Classic and Luna. Material You takes colors from the wallpaper instead. */
    val accent: Int = 0xFF6C8CFF.toInt(),
    val backdrop: Backdrop = Backdrop.Blue,
    /** Luna: tint of panels and buttons. */
    val tone: Tone = Tone.Palette,
    /** Luna: 0 flat, 1 subtle, 2 full two-ring bevel. */
    val bevel: Int = 2,
    /** Luna: 0 square, 1 slightly rounded, 2 rounded corners on buttons and tabs. */
    val rounding: Int = 1,
    /** Luna: glossy highlight on the title bar and tab bar. */
    val gloss: Boolean = true,
    /** Bottom tab bar shows text under the icons. */
    val tabLabels: Boolean = true,
    /** Multiplies all text sizes. */
    val textScale: Float = 1f,
    /** Classic dark: true black background. */
    val amoled: Boolean = false,
)

class ThemeStore(private val prefs: SharedPreferences) {
    var theme by mutableStateOf(load())
        private set

    fun update(t: AppTheme) {
        theme = t
        prefs.edit()
            .putString("t_mode", t.mode.name)
            .putString("t_style", t.style.name)
            .putInt("t_accent", t.accent)
            .putString("t_backdrop", t.backdrop.name)
            .putString("t_tone", t.tone.name)
            .putInt("t_bevel", t.bevel)
            .putInt("t_round", t.rounding)
            .putBoolean("t_gloss", t.gloss)
            .putBoolean("t_tablabels", t.tabLabels)
            .putFloat("t_textscale", t.textScale)
            .putBoolean("t_amoled", t.amoled)
            .apply()
    }

    private fun load(): AppTheme {
        val d = AppTheme()
        return AppTheme(
            mode = runCatching { ThemeMode.valueOf(prefs.getString("t_mode", null) ?: "") }.getOrDefault(d.mode),
            style = runCatching { ThemeStyle.valueOf(prefs.getString("t_style", null) ?: "") }.getOrDefault(d.style),
            accent = prefs.getInt("t_accent", d.accent),
            backdrop = runCatching { Backdrop.valueOf(prefs.getString("t_backdrop", null) ?: "") }.getOrDefault(d.backdrop),
            tone = runCatching { Tone.valueOf(prefs.getString("t_tone", null) ?: "") }.getOrDefault(d.tone),
            bevel = prefs.getInt("t_bevel", d.bevel).coerceIn(0, 2),
            rounding = prefs.getInt("t_round", d.rounding).coerceIn(0, 2),
            gloss = prefs.getBoolean("t_gloss", d.gloss),
            tabLabels = prefs.getBoolean("t_tablabels", d.tabLabels),
            textScale = prefs.getFloat("t_textscale", d.textScale).coerceIn(0.8f, 1.4f),
            amoled = prefs.getBoolean("t_amoled", d.amoled),
        )
    }
}

/** Resolved Luna look. When [enabled] is false every Luna helper falls back to the normal Material look. */
@Immutable
data class Luna(
    val enabled: Boolean,
    val dark: Boolean,
    /** Flat panel / window face. */
    val panel: Color,
    /** Raised button face, top to bottom. */
    val faceTop: Color,
    val faceMid: Color,
    val faceBottom: Color,
    /** 3D edge colors: light edge on top/left of raised things, dark edge on bottom/right. */
    val edgeLight: Color,
    val edgeDark: Color,
    val border: Color,
    /** Background of lists and text fields (the "sunken" areas). */
    val list: Color,
    val text: Color,
    val title: List<Color>,
    val titleText: Color,
    val desktop: List<Color>,
    /** Soft color used for selected states and subtle fills. */
    val tint: Color = Color.Unspecified,
    val rings: Int = 2,
    val radius: Dp = 4.dp,
    val gloss: Boolean = true,
)

private val LunaOff = Luna(
    false, false, Color.Transparent, Color.Transparent, Color.Transparent, Color.Transparent,
    Color.Transparent, Color.Transparent, Color.Transparent, Color.Transparent, Color.Unspecified,
    emptyList(), Color.Unspecified, emptyList(),
)

val LocalLuna = staticCompositionLocalOf { LunaOff }

private fun toneColor(t: AppTheme): Color = when (t.tone) {
    Tone.Palette -> t.backdrop.tint
    Tone.Accent -> Color(t.accent)
    Tone.Classic -> Color(0xFFB9AE82) // the old XP beige, as a tint
    Tone.Clean -> Color(0xFF8A94A6)
}

/** Strength of the tint: Classic keeps the old beige look, Clean is barely tinted. */
private fun toneAmount(t: AppTheme): Float = when (t.tone) {
    Tone.Clean -> 0.35f
    else -> 1f
}

private fun buildLuna(t: AppTheme, dark: Boolean): Luna {
    if (t.style != ThemeStyle.Aero) return LunaOff
    val b = t.backdrop
    val tint = toneColor(t)
    val a = toneAmount(t)
    val radius = when (t.rounding) { 0 -> 0.dp; 2 -> 8.dp; else -> 4.dp }
    return if (!dark) {
        val classic = t.tone == Tone.Classic
        Luna(
            enabled = true, dark = false,
            panel = if (classic) Color(0xFFECE9D8) else lerp(Color(0xFFFAFBFC), tint, 0.15f * a),
            faceTop = Color.White,
            faceMid = lerp(Color.White, tint, if (classic) 0.10f else 0.13f * a),
            faceBottom = lerp(Color.White, tint, if (classic) 0.28f else 0.26f * a),
            edgeLight = Color.White,
            edgeDark = if (classic) Color(0xFF716F64) else lerp(Color(0xFF14181F), tint, 0.50f),
            border = if (classic) Color(0xFF003C74) else lerp(Color(0xFF0A0D12), tint, 0.62f),
            list = lerp(Color.White, tint, 0.02f * a), text = Color(0xFF1A1A1A),
            title = b.title, titleText = b.titleText, desktop = b.desktop,
            tint = tint, rings = t.bevel, radius = radius, gloss = t.gloss,
        )
    } else {
        Luna(
            enabled = true, dark = true,
            panel = lerp(Color(0xFF1C1E24), tint, 0.16f * a),
            faceTop = lerp(Color(0xFF4C4F58), tint, 0.14f * a),
            faceMid = lerp(Color(0xFF3A3D45), tint, 0.16f * a),
            faceBottom = lerp(Color(0xFF2B2D34), tint, 0.18f * a),
            edgeLight = lerp(Color(0xFF6E727C), tint, 0.25f * a),
            edgeDark = lerp(Color(0xFF08090B), tint, 0.10f * a),
            border = lerp(Color(0xFF08090B), tint, 0.10f * a),
            list = lerp(Color(0xFF121318), tint, 0.07f * a), text = Color(0xFFF2F2F2),
            title = b.title.map { lerp(it, Color.Black, 0.55f) }, titleText = Color.White,
            desktop = b.desktop.map { lerp(it, Color.Black, 0.75f) },
            tint = tint, rings = t.bevel, radius = radius, gloss = t.gloss,
        )
    }
}

private fun contrast(a: Color, b: Color): Float {
    val l1 = a.luminance()
    val l2 = b.luminance()
    return (max(l1, l2) + 0.05f) / (min(l1, l2) + 0.05f)
}

/** Nudges [c] toward black or white (whichever is away from [bg]) until it reaches [minRatio] contrast on [bg]. */
private fun readableOn(bg: Color, c: Color, minRatio: Float = 4.5f): Color {
    var out = c
    val toward = if (bg.luminance() > 0.5f) Color.Black else Color.White
    repeat(24) {
        if (contrast(out, bg) >= minRatio) return out
        out = lerp(out, toward, 0.07f)
    }
    return out
}

private fun bestOn(bg: Color): Color =
    if (contrast(Color.White, bg) >= contrast(Color.Black, bg)) Color.White else Color.Black

private fun accentScheme(t: AppTheme, dark: Boolean): ColorScheme {
    val luna = t.style == ThemeStyle.Aero
    val lp = buildLuna(t, dark)
    val base = when {
        luna && dark -> darkColorScheme(
            background = lp.panel, surface = lp.panel, surfaceVariant = lerp(lp.panel, lp.faceTop, 0.5f),
            surfaceContainerLow = lerp(lp.panel, lp.faceMid, 0.3f), surfaceContainer = lerp(lp.panel, lp.faceMid, 0.6f),
            surfaceContainerHigh = lp.faceMid, surfaceContainerHighest = lerp(lp.faceMid, lp.faceTop, 0.5f),
            onSurface = lp.text, onBackground = lp.text,
            onSurfaceVariant = lerp(lp.text, lp.panel, 0.2f), outline = lerp(lp.edgeLight, lp.text, 0.3f),
        )
        luna -> lightColorScheme(
            background = lp.panel, surface = lp.panel, surfaceVariant = lerp(lp.panel, lp.faceBottom, 0.7f),
            surfaceContainerLow = lerp(lp.panel, Color.White, 0.4f), surfaceContainer = lp.panel,
            surfaceContainerHigh = lerp(lp.panel, lp.faceBottom, 0.5f), surfaceContainerHighest = lerp(lp.panel, lp.faceBottom, 0.9f),
            onSurface = lp.text, onBackground = lp.text,
            onSurfaceVariant = lerp(lp.text, lp.panel, 0.15f), outline = lp.edgeDark,
        )
        dark -> darkColorScheme(
            background = if (t.amoled) Color.Black else Color(0xFF0E0E11), surface = if (t.amoled) Color.Black else Color(0xFF0E0E11), surfaceVariant = Color(0xFF26262B),
            surfaceContainerLow = Color(0xFF131316), surfaceContainer = Color(0xFF17171B),
            surfaceContainerHigh = Color(0xFF1E1E23), surfaceContainerHighest = Color(0xFF26262B),
            onSurface = Color(0xFFE6E6EA), onSurfaceVariant = Color(0xFFB4B4BC), outline = Color(0xFF5A5A63),
        )
        else -> lightColorScheme()
    }
    val accent = Color(t.accent)
    // Accent is used as text/icon color all over (selected tabs, links, text buttons), so make sure it stays readable.
    val start = if (dark) lerp(accent, Color.White, 0.30f) else accent
    val primary = readableOn(base.surface, start)
    val onPrimary = bestOn(primary)
    val container = if (dark) lerp(accent, Color.Black, 0.55f) else lerp(accent, Color.White, 0.80f)
    val onContainer = bestOn(container)
    return base.copy(
        primary = primary, onPrimary = onPrimary,
        primaryContainer = container, onPrimaryContainer = onContainer,
        secondary = primary, onSecondary = onPrimary,
        secondaryContainer = container, onSecondaryContainer = onContainer,
        surfaceTint = primary,
    )
}

private fun buildColorScheme(t: AppTheme, dark: Boolean, ctx: Context): ColorScheme =
    if (t.style == ThemeStyle.MaterialYou && Build.VERSION.SDK_INT >= 31) {
        if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
    } else {
        accentScheme(t, dark)
    }

@Composable
fun MusivaRTheme(store: ThemeStore, content: @Composable () -> Unit) {
    val t = store.theme
    val dark = when (t.mode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Dark -> true
        ThemeMode.Light -> false
    }
    val ctx = LocalContext.current
    val scheme = remember(t, dark) { buildColorScheme(t, dark, ctx) }
    val luna = remember(t, dark) { buildLuna(t, dark) }

    // Keep status/navigation bar icon colors in step with the app's own light/dark choice.
    val activity = ctx as? ComponentActivity
    DisposableEffect(activity, dark) {
        val clear = android.graphics.Color.TRANSPARENT
        val style = if (dark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear)
        activity?.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
        onDispose { }
    }

    val base = LocalDensity.current
    val density = remember(base, t.textScale) { Density(base.density, base.fontScale * t.textScale) }
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(LocalLuna provides luna, LocalDensity provides density) { content() }
    }
}
