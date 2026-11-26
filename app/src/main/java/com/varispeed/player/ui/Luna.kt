package com.varispeed.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarItemColors
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// ---- Surfaces -------------------------------------------------------------------------------

private fun DrawScope.bevel(topLeft: Color, bottomRight: Color, width: Float) {
    val h = width / 2f
    drawLine(topLeft, Offset(0f, h), Offset(size.width, h), width)
    drawLine(topLeft, Offset(h, 0f), Offset(h, size.height), width)
    drawLine(bottomRight, Offset(0f, size.height - h), Offset(size.width, size.height - h), width)
    drawLine(bottomRight, Offset(size.width - h, 0f), Offset(size.width - h, size.height), width)
}

/** Flat window-face panel with a raised 3D edge. No-op outside Luna. */
@Composable
fun Modifier.raisedPanel(shape: Shape = RectangleShape): Modifier {
    val l = LocalLuna.current
    if (!l.enabled) return this
    return this
        .clip(shape)
        .background(l.panel)
        .drawBehind { bevel(l.edgeLight, l.edgeDark, 2.dp.toPx()) }
}

/** White (or charcoal) list area with a sunken 3D edge. No-op outside Luna. */
@Composable
fun Modifier.sunkenPanel(shape: Shape = RectangleShape): Modifier {
    val l = LocalLuna.current
    if (!l.enabled) return this
    return this
        .clip(shape)
        .background(l.list)
        .drawBehind { bevel(l.edgeDark, l.edgeLight, 2.dp.toPx()) }
}

/** The blue XP title-bar gradient (also used for the bottom tab bar). No-op outside Luna. */
@Composable
fun Modifier.titleBar(): Modifier {
    val l = LocalLuna.current
    if (!l.enabled || l.title.size < 4) return this
    return this.background(
        Brush.verticalGradient(
            0f to l.title[0], 0.12f to l.title[1], 0.55f to l.title[2], 1f to l.title[3],
        )
    )
}

/** Full-screen backdrop: desktop gradient in Luna, plain background otherwise. */
@Composable
fun AppBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val l = LocalLuna.current
    val bg = if (l.enabled) Modifier.background(Brush.verticalGradient(l.desktop))
    else Modifier.background(MaterialTheme.colorScheme.background)
    // Without this, text on a transparent Scaffold falls back to the root default (black), which is unreadable in dark mode.
    Box(modifier.fillMaxSize().then(bg)) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) { content() }
    }
}

@Composable
fun rowColors() = androidx.compose.material3.ListItemDefaults.colors(containerColor = Color.Transparent)

/** Text on a title bar: bold with a small shadow so it stays readable. */
@Composable
fun titleTextStyle(): TextStyle {
    val l = LocalLuna.current
    val base = MaterialTheme.typography.titleLarge
    if (!l.enabled) return base
    val shadow = if (l.titleText.luminance() > 0.5f) Color.Black.copy(alpha = 0.5f) else Color.White.copy(alpha = 0.7f)
    return base.copy(fontWeight = FontWeight.Bold, shadow = Shadow(shadow, Offset(1.5f, 1.5f), 2f))
}

/** Makes text and icons inside a title bar use the title-bar color. */
@Composable
fun ProvideTitleColors(content: @Composable () -> Unit) {
    val l = LocalLuna.current
    if (l.enabled) CompositionLocalProvider(LocalContentColor provides l.titleText, content = content) else content()
}

@Composable
fun navItemColors(): NavigationBarItemColors {
    val l = LocalLuna.current
    if (!l.enabled) return NavigationBarItemDefaults.colors()
    return NavigationBarItemDefaults.colors(
        selectedIconColor = l.titleText,
        selectedTextColor = l.titleText,
        unselectedIconColor = l.titleText.copy(alpha = 0.92f),
        unselectedTextColor = l.titleText.copy(alpha = 0.92f),
        indicatorColor = l.titleText.copy(alpha = 0.24f),
    )
}

// ---- Controls -------------------------------------------------------------------------------

/**
 * Raised gradient button with a dark border (pressed state flips to sunken). In normal themes it is a
 * regular Material button: outlined, or tonal when [tonal] is true. In Luna, [tonal] draws the thicker
 * accent border, like XP's default button.
 */
@Composable
fun AppButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tonal: Boolean = false,
    enabled: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    content: @Composable RowScope.() -> Unit,
) {
    val l = LocalLuna.current
    if (!l.enabled) {
        if (tonal) FilledTonalButton(onClick, modifier, enabled, contentPadding = contentPadding, content = content)
        else OutlinedButton(onClick, modifier, enabled, contentPadding = contentPadding, content = content)
        return
    }
    val shape = RoundedCornerShape(4.dp)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val brush = if (pressed) Brush.verticalGradient(listOf(l.faceBottom, l.faceMid))
    else Brush.verticalGradient(listOf(l.faceTop, l.faceMid, l.faceBottom))
    val borderColor = if (tonal) MaterialTheme.colorScheme.primary else l.border
    Row(
        modifier
            .defaultMinSize(minHeight = 36.dp)
            .clip(shape)
            .background(brush)
            .border(if (tonal) 2.dp else 1.dp, borderColor, shape)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(contentPadding),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides if (enabled) l.text else l.text.copy(alpha = 0.45f)) {
            ProvideTextStyle(MaterialTheme.typography.labelLarge) { content() }
        }
    }
}

/** Icon button: plain in normal themes, small raised square in Luna ([selected] adds the accent border). */
@Composable
fun AppIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    content: @Composable () -> Unit,
) {
    val l = LocalLuna.current
    if (!l.enabled) {
        IconButton(onClick, modifier) { content() }
    } else {
        AppButton(onClick, modifier.defaultMinSize(minWidth = 44.dp), tonal = selected, contentPadding = PaddingValues(10.dp)) { content() }
    }
}

/** Big round play/pause button: glossy glowing orb in Luna (glows while playing), filled button otherwise. */
@Composable
fun PlayOrb(playing: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 64.dp) {
    val l = LocalLuna.current
    val icon = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow
    if (!l.enabled) {
        FilledIconButton(onClick, modifier.size(size)) { Icon(icon, if (playing) "Pause" else "Play", Modifier.size(size * 0.55f)) }
        return
    }
    val p = MaterialTheme.colorScheme.primary
    val iconColor = if (p.luminance() > 0.45f) Color.Black else Color.White
    Box(
        modifier
            .size(size)
            .drawBehind {
                if (playing) {
                    val r = this.size.minDimension * 0.78f
                    drawCircle(Brush.radialGradient(listOf(p.copy(alpha = 0.55f), Color.Transparent), radius = r), radius = r)
                }
            }
            .padding(4.dp)
            .clip(CircleShape)
            .background(Brush.verticalGradient(listOf(lerp(p, Color.White, 0.45f), p, lerp(p, Color.Black, 0.35f))))
            .border(1.5.dp, lerp(p, Color.Black, 0.55f), CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .padding(top = 3.dp)
                .fillMaxWidth(0.72f)
                .fillMaxHeight(0.42f)
                .clip(RoundedCornerShape(percent = 50))
                .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.75f), Color.White.copy(alpha = 0.05f)))),
        )
        Icon(icon, if (playing) "Pause" else "Play", Modifier.align(Alignment.Center).size(size * 0.5f), tint = iconColor)
    }
}

/** Slider drawn as a glossy glass tube in Luna; standard Material slider otherwise. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val l = LocalLuna.current
    if (!l.enabled) {
        Slider(value, onValueChange, modifier, valueRange = valueRange, onValueChangeFinished = onValueChangeFinished)
        return
    }
    Slider(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        valueRange = valueRange,
        onValueChangeFinished = onValueChangeFinished,
        thumb = { LunaThumb() },
        track = { state ->
            val span = state.valueRange.endInclusive - state.valueRange.start
            val frac = if (span > 0f) (state.value - state.valueRange.start) / span else 0f
            LunaTube(frac)
        },
    )
}

@Composable
private fun LunaTube(fraction: Float) {
    val l = LocalLuna.current
    val p = MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(8.dp)
    Box(
        Modifier.fillMaxWidth().height(16.dp).clip(shape).background(l.list).border(1.dp, l.edgeDark, shape),
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .background(Brush.verticalGradient(listOf(lerp(p, Color.White, 0.55f), p, lerp(p, Color.Black, 0.25f), lerp(p, Color.White, 0.18f))))
                .drawBehind {
                    drawRect(
                        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.45f), Color.White.copy(alpha = 0.03f)), endY = size.height * 0.5f),
                        size = Size(size.width, size.height * 0.5f),
                    )
                },
        )
    }
}

@Composable
private fun LunaThumb() {
    val l = LocalLuna.current
    val shape = RoundedCornerShape(4.dp)
    Box(
        Modifier
            .size(width = 14.dp, height = 26.dp)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(l.faceTop, l.faceMid, l.faceBottom)))
            .border(1.dp, l.border, shape),
    )
}
