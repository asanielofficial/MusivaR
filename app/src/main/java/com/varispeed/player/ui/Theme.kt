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
) {
    Blue(
        "Blue",
        listOf(Color(0xFF3F8CFF), Color(0xFF0A5BE8), Color(0xFF0053D6), Color(0xFF0A46B4)),
        Color.White,
        listOf(Color(0xFF5A8FE8), Color(0xFF2A62C9)),
    ),
    Olive(
        "Olive green",
        listOf(Color(0xFF7C9A47), Color(0xFF5F7F33), Color(0xFF547429), Color(0xFF466020)),
        Color.White,
        listOf(Color(0xFFA8BE76), Color(0xFF6F8F3E)),
    ),
    Silver(
        "Silver",
        listOf(Color(0xFFE9EAF2), Color(0xFFC9CBDB), Color(0xFFB4B7CE), Color(0xFF9DA0BA)),
        Color(0xFF1A1A1A),
        listOf(Color(0xFFD5D7E3), Color(0xFF9EA2BD)),
    ),
}

data class AppTheme(
    val mode: ThemeMode = ThemeMode.System,
    val style: ThemeStyle = ThemeStyle.Classic,
    /** ARGB. Used by Classic and Luna. Material You takes colors from the wallpaper instead. */
    val accent: Int = 0xFF6C8CFF.toInt(),
    val backdrop: Backdrop = Backdrop.Blue,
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
            .apply()
    }

    private fun load(): AppTheme {
        val d = AppTheme()
        return AppTheme(
            mode = runCatching { ThemeMode.valueOf(prefs.getString("t_mode", null) ?: "") }.getOrDefault(d.mode),
            style = runCatching { ThemeStyle.valueOf(prefs.getString("t_style", null) ?: "") }.getOrDefault(d.style),
            accent = prefs.getInt("t_accent", d.accent),
            backdrop = runCatching { Backdrop.valueOf(prefs.getString("t_backdrop", null) ?: "") }.getOrDefault(d.backdrop),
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
)

private val LunaOff = Luna(
    false, false, Color.Transparent, Color.Transparent, Color.Transparent, Color.Transparent,
    Color.Transparent, Color.Transparent, Color.Transparent, Color.Transparent, Color.Unspecified,
    emptyList(), Color.Unspecified, emptyList(),
)

val LocalLuna = staticCompositionLocalOf { LunaOff }

private fun buildLuna(t: AppTheme, dark: Boolean): Luna {
    if (t.style != ThemeStyle.Aero) return LunaOff
    val b = t.backdrop
    return if (!dark) {
        Luna(
            enabled = true, dark = false,
            panel = Color(0xFFECE9D8),
            faceTop = Color.White, faceMid = Color(0xFFECEBE5), faceBottom = Color(0xFFD6D0C5),
            edgeLight = Color.White, edgeDark = Color(0xFF716F64), border = Color(0xFF003C74),
            list = Color.White, text = Color(0xFF1A1A1A),
            title = b.title, titleText = b.titleText, desktop = b.desktop,
        )
    } else {
        Luna(
            enabled = true, dark = true,
            panel = Color(0xFF2B2D33),
            faceTop = Color(0xFF55585F), faceMid = Color(0xFF3E4047), faceBottom = Color(0xFF2E3037),
            edgeLight = Color(0xFF6E727C), edgeDark = Color(0xFF0B0B0E), border = Color(0xFF0B0B0E),
            list = Color(0xFF16171B), text = Color(0xFFF2F2F2),
            title = b.title.map { lerp(it, Color.Black, 0.55f) }, titleText = Color.White,
            desktop = b.desktop.map { lerp(it, Color.Black, 0.75f) },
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
    val base = when {
        luna && dark -> darkColorScheme(
            background = Color(0xFF2B2D33), surface = Color(0xFF2B2D33), surfaceVariant = Color(0xFF3A3D44),
            surfaceContainerLow = Color(0xFF2F3137), surfaceContainer = Color(0xFF33363C),
            surfaceContainerHigh = Color(0xFF3A3D44), surfaceContainerHighest = Color(0xFF42454D),
            onSurface = Color(0xFFF2F2F2), onBackground = Color(0xFFF2F2F2),
            onSurfaceVariant = Color(0xFFCFD2D9), outline = Color(0xFF8B8F99),
        )
        luna -> lightColorScheme(
            background = Color(0xFFECE9D8), surface = Color(0xFFECE9D8), surfaceVariant = Color(0xFFDDD9C6),
            surfaceContainerLow = Color(0xFFEFEDE0), surfaceContainer = Color(0xFFECE9D8),
            surfaceContainerHigh = Color(0xFFE4E0CC), surfaceContainerHighest = Color(0xFFDAD6C0),
            onSurface = Color(0xFF1A1A1A), onBackground = Color(0xFF1A1A1A),
            onSurfaceVariant = Color(0xFF3D3D3D), outline = Color(0xFF716F64),
        )
        dark -> darkColorScheme(
            background = Color(0xFF0E0E11), surface = Color(0xFF0E0E11), surfaceVariant = Color(0xFF26262B),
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

    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(LocalLuna provides luna) { content() }
    }
}
