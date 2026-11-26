package com.varispeed.player.ui

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ListItemDefaults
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

enum class ThemeMode(val label: String) { System("System"), Light("Light"), Dark("Dark") }

enum class ThemeStyle(val label: String) {
    MaterialYou("Material You"),
    Classic("Classic"),
    Aero("Aero glass"),
}

enum class Backdrop(val label: String, val colors: List<Color>) {
    Sky("Sky", listOf(Color(0xFFBFE3FA), Color(0xFF5FB4E8), Color(0xFF2C7FC4))),
    Aurora("Aurora", listOf(Color(0xFFB9F2E1), Color(0xFF4FC3C0), Color(0xFF2D6FB3))),
    Sunset("Sunset", listOf(Color(0xFFFFE0B8), Color(0xFFFF9E80), Color(0xFFB2518B))),
    Graphite("Graphite", listOf(Color(0xFFDDE3EA), Color(0xFF9AA7B5), Color(0xFF566272))),
}

data class AppTheme(
    val mode: ThemeMode = ThemeMode.System,
    val style: ThemeStyle = ThemeStyle.Classic,
    /** ARGB. Used by Classic and Aero. Material You takes colors from the wallpaper instead. */
    val accent: Int = 0xFF6C8CFF.toInt(),
    /** Aero only: how opaque the glass panels are. */
    val glass: Float = 0.55f,
    val backdrop: Backdrop = Backdrop.Sky,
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
            .putFloat("t_glass", t.glass)
            .putString("t_backdrop", t.backdrop.name)
            .apply()
    }

    private fun load(): AppTheme {
        val d = AppTheme()
        return AppTheme(
            mode = runCatching { ThemeMode.valueOf(prefs.getString("t_mode", null) ?: "") }.getOrDefault(d.mode),
            style = runCatching { ThemeStyle.valueOf(prefs.getString("t_style", null) ?: "") }.getOrDefault(d.style),
            accent = prefs.getInt("t_accent", d.accent),
            glass = prefs.getFloat("t_glass", d.glass),
            backdrop = runCatching { Backdrop.valueOf(prefs.getString("t_backdrop", null) ?: "") }.getOrDefault(d.backdrop),
        )
    }
}

/** Resolved glass look. When [enabled] is false every glass helper is a no-op. */
@Immutable
data class Glass(
    val enabled: Boolean,
    val dark: Boolean,
    val panel: Color,
    val border: Color,
    val backdrop: List<Color>,
)

val LocalGlass = staticCompositionLocalOf {
    Glass(enabled = false, dark = false, panel = Color.Transparent, border = Color.Transparent, backdrop = emptyList())
}

private fun buildGlass(t: AppTheme, dark: Boolean): Glass {
    if (t.style != ThemeStyle.Aero) return LocalGlassOff
    val base = if (dark) Color(0xFF0B1620) else Color.White
    return Glass(
        enabled = true,
        dark = dark,
        panel = base.copy(alpha = t.glass.coerceIn(0.15f, 0.95f)),
        border = if (dark) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.85f),
        backdrop = t.backdrop.colors.map { if (dark) lerp(it, Color.Black, 0.62f) else it },
    )
}

private val LocalGlassOff = Glass(false, false, Color.Transparent, Color.Transparent, emptyList())

/** Translucent panel with a light border and a glossy highlight across the top half (Aero look). */
@Composable
fun Modifier.glassPanel(shape: Shape = RoundedCornerShape(16.dp)): Modifier {
    val g = LocalGlass.current
    if (!g.enabled) return this
    val a = g.panel.alpha
    val gloss = if (g.dark) 0.10f else 0.30f
    return this
        .clip(shape)
        .background(Brush.verticalGradient(listOf(g.panel, g.panel.copy(alpha = a * 0.72f))))
        .drawBehind {
            drawRect(
                brush = Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = gloss), Color.White.copy(alpha = 0.02f)),
                    endY = size.height * 0.5f,
                ),
                size = Size(size.width, size.height * 0.5f),
            )
        }
        .border(1.dp, g.border, shape)
}

/** Full-screen backdrop: gradient in Aero, plain background otherwise. */
@Composable
fun AppBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val g = LocalGlass.current
    val bg = if (g.enabled) Modifier.background(Brush.verticalGradient(g.backdrop))
    else Modifier.background(MaterialTheme.colorScheme.background)
    Box(modifier.fillMaxSize().then(bg), content = content)
}

@Composable
fun rowColors() = ListItemDefaults.colors(containerColor = Color.Transparent)

private fun accentScheme(t: AppTheme, dark: Boolean): ColorScheme {
    val aero = t.style == ThemeStyle.Aero
    val base = when {
        aero && dark -> darkColorScheme(
            background = Color(0xFF0B1620), surface = Color(0xFF0B1620),
            surfaceContainer = Color(0xFF13222F), surfaceContainerHigh = Color(0xFF1A2C3C),
            surfaceContainerHighest = Color(0xFF223648), onSurface = Color(0xFFEAF2F8),
            onSurfaceVariant = Color(0xFFB8CAD9),
        )
        aero -> lightColorScheme(
            onSurface = Color(0xFF0B2239), onBackground = Color(0xFF0B2239),
            onSurfaceVariant = Color(0xFF35506B),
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
    val primary = if (dark) lerp(accent, Color.White, 0.30f) else accent
    val onPrimary = if (primary.luminance() > 0.5f) Color.Black else Color.White
    val container = if (dark) lerp(accent, Color.Black, 0.55f) else lerp(accent, Color.White, 0.80f)
    val onContainer = if (container.luminance() > 0.5f) Color.Black else Color.White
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
    val glass = remember(t, dark) { buildGlass(t, dark) }

    // Keep status/navigation bar icon colors in step with the app's own light/dark choice.
    val activity = ctx as? ComponentActivity
    DisposableEffect(activity, dark) {
        val clear = android.graphics.Color.TRANSPARENT
        val style = if (dark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear)
        activity?.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
        onDispose { }
    }

    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(LocalGlass provides glass) { content() }
    }
}
