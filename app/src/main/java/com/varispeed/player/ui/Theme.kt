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

/** The three themes. [id] is what gets saved; an unknown id falls back to [Classic]. */
enum class ThemeStyle(val id: String, val label: String) {
    Classic("classic", "Windows Classic"),
    Luna("luna", "Luna (XP style)"),
    Aero("aero", "Aero (7 style)");

    companion object {
        fun fromId(id: String?): ThemeStyle = entries.firstOrNull { it.id == id } ?: Classic
    }
}

data class AppTheme(
    val mode: ThemeMode = ThemeMode.Light,
    val style: ThemeStyle = ThemeStyle.Classic,
    /** Bottom tab bar shows text under the icons. */
    val tabLabels: Boolean = true,
    /** Multiplies all text sizes. */
    val textScale: Float = 1f,
)

class ThemeStore(private val prefs: SharedPreferences) {
    var theme by mutableStateOf(load())
        private set

    fun update(t: AppTheme) {
        theme = t
        prefs.edit()
            .putString(K_THEME, t.style.id)
            .putBoolean(K_DARK, t.mode == ThemeMode.Dark)
            .putBoolean("t_tablabels", t.tabLabels)
            .putFloat("t_textscale", t.textScale)
            .apply()
    }

    private fun load(): AppTheme {
        val d = AppTheme()
        return AppTheme(
            mode = if (prefs.getBoolean(K_DARK, false)) ThemeMode.Dark else ThemeMode.Light,
            style = ThemeStyle.fromId(prefs.getString(K_THEME, null)),
            tabLabels = prefs.getBoolean("t_tablabels", d.tabLabels),
            textScale = prefs.getFloat("t_textscale", d.textScale).coerceIn(0.8f, 1.4f),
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
class Luna(val style: ThemeStyle, val dark: Boolean, val p: Palette) {
    /** Always true now: every theme is custom drawn. Kept so call sites read the same as before. */
    val enabled: Boolean get() = true
    val panel: Color get() = p.face
    val list: Color get() = p.window
    val text: Color get() = p.text
    val titleText: Color get() = p.titleText
    val bevel: Boolean get() = style == ThemeStyle.Classic
    val radius get() = if (bevel) 0.dp else 3.dp
}

val LocalLuna = staticCompositionLocalOf { Luna(ThemeStyle.Classic, false, Palettes.classicLight) }

fun buildLuna(t: AppTheme): Luna {
    val dark = t.mode == ThemeMode.Dark
    return Luna(t.style, dark, Palettes.of(t.style.id, dark))
}

private fun contrastRatio(a: Color, b: Color): Float {
    val x = a.luminance() + 0.05f
    val y = b.luminance() + 0.05f
    return if (x > y) x / y else y / x
}

/** Material roles for the widgets that are not custom drawn (menus, dialogs, text fields, list items). */
private fun schemeFor(l: Luna): ColorScheme {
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
        surfaceContainer = if (l.bevel) p.face else p.window,
        surfaceContainerHigh = p.face, surfaceContainerHighest = p.light,
        outline = p.border, outlineVariant = p.shadow,
    )
}

@Composable
fun MusivaRTheme(store: ThemeStore, content: @Composable () -> Unit) {
    val t = store.theme
    val luna = remember(t.mode, t.style) { buildLuna(t) }
    val scheme = remember(luna) { schemeFor(luna) }
    val dark = luna.dark

    // Keep status/navigation bar icon colors in step with the chosen mode.
    val ctx = LocalContext.current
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
    MaterialTheme(colorScheme = scheme, shapes = shapes) {
        CompositionLocalProvider(LocalLuna provides luna, LocalDensity provides density) { content() }
    }
}
