package com.varispeed.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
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

/** One 45-degree mitered ring, [t] px thick, [inset] px in from the edge. Whole pixels only, so no faint stray lines. */
private fun DrawScope.ring(inset: Float, t: Float, topLeft: Color, bottomRight: Color) {
    val x0 = inset
    val y0 = inset
    val x1 = size.width - inset
    val y1 = size.height - inset
    if (x1 - x0 <= 2 * t || y1 - y0 <= 2 * t) return
    fun poly(c: Color, vararg pts: Float) {
        val path = Path().apply {
            moveTo(pts[0], pts[1])
            var i = 2
            while (i < pts.size) { lineTo(pts[i], pts[i + 1]); i += 2 }
            close()
        }
        drawPath(path, c)
    }
    poly(topLeft, x0, y0, x1, y0, x1 - t, y0 + t, x0 + t, y0 + t)
    poly(topLeft, x0, y0, x0 + t, y0 + t, x0 + t, y1 - t, x0, y1)
    poly(bottomRight, x0, y1, x0 + t, y1 - t, x1 - t, y1 - t, x1, y1)
    poly(bottomRight, x1, y0, x1, y1, x1 - t, y1 - t, x1 - t, y0 + t)
}

/** Classic two-ring 3D edge, [px] pixels per ring. Raised: light top/left. Sunken: the reverse. */
private fun DrawScope.drawBevel(l: Luna, raised: Boolean, rings: Int, px: Float) {
    val t = px.coerceAtLeast(1f)
    if (l.rings <= 0) { // flat: one plain outline
        ring(0f, t, l.edgeDark, l.edgeDark)
        return
    }
    val outerHi: Color
    val outerLo: Color
    val innerHi: Color
    val innerLo: Color
    if (raised) {
        outerHi = l.edgeLight; outerLo = l.edgeDark
        innerHi = lerp(l.panel, l.edgeLight, 0.55f); innerLo = lerp(l.panel, l.edgeDark, 0.45f)
        ring(0f, t, outerHi, outerLo)
        if (rings > 1 && l.rings > 1) ring(t, t, innerHi, innerLo)
    } else {
        outerHi = lerp(l.panel, l.edgeDark, 0.55f); outerLo = l.edgeLight
        innerHi = l.edgeDark; innerLo = lerp(l.panel, l.edgeLight, 0.5f)
        ring(0f, t, outerHi, outerLo)
        if (rings > 1 && l.rings > 1) ring(t, t, innerHi, innerLo)
    }
}

/** Draws a 3D edge over the element (so children can't hide it). Each ring is one device pixel wide at 1dp or more. */
@Composable
fun Modifier.bevelBorder(raised: Boolean, rings: Int = 2): Modifier {
    val l = LocalLuna.current
    if (!l.enabled) return this
    return this.drawWithContent {
        drawContent()
        drawBevel(l, raised, rings, kotlin.math.round(1.dp.toPx()))
    }
}

/** Flat window-face panel with a raised 3D edge. No-op outside Luna. */
@Composable
fun Modifier.raisedPanel(shape: Shape = RectangleShape): Modifier {
    val l = LocalLuna.current
    if (!l.enabled) return this
    return this.clip(shape).background(l.panel).bevelBorder(raised = true)
}

/** White (or charcoal) list area with a sunken 3D edge. No-op outside Luna. */
@Composable
fun Modifier.sunkenPanel(shape: Shape = RectangleShape): Modifier {
    val l = LocalLuna.current
    if (!l.enabled) return this
    return this.clip(shape).background(l.list).bevelBorder(raised = false)
}

/**
 * The XP title bar: blue gradient, glossy upper half, a light line along the top and a dark line along the bottom.
 * Also used for the bottom tab bar ("taskbar"). No-op outside Luna.
 */
@Composable
fun Modifier.titleBar(): Modifier {
    val l = LocalLuna.current
    if (!l.enabled || l.title.size < 4) return this
    return this
        .background(Brush.verticalGradient(0f to l.title[0], 0.12f to l.title[1], 0.55f to l.title[2], 1f to l.title[3]))
        .drawBehind {
            if (l.gloss) drawRect(
                Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.30f), Color.White.copy(alpha = 0.03f)), endY = size.height * 0.5f),
                size = Size(size.width, size.height * 0.5f),
            )
        }
        .drawWithContent {
            drawContent()
            val px = kotlin.math.round(1.dp.toPx()).coerceAtLeast(1f)
            drawRect(Color.White.copy(alpha = 0.55f), Offset.Zero, Size(size.width, px))
            drawRect(Color.Black.copy(alpha = 0.40f), Offset(0f, size.height - px), Size(size.width, px))
        }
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
    val shape = RoundedCornerShape(l.radius)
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
            .drawWithContent {
                drawContent()
                // Inner highlight / shade just inside the border; flips when pressed.
                val px = kotlin.math.round(1.dp.toPx()).coerceAtLeast(1f)
                val r = l.radius.toPx().coerceAtLeast(2.dp.toPx())
                val hi = if (pressed) l.edgeDark.copy(alpha = 0.35f) else l.edgeLight.copy(alpha = 0.95f)
                val lo = if (pressed) l.edgeLight.copy(alpha = 0.5f) else l.edgeDark.copy(alpha = 0.40f)
                val ins = (if (tonal) 2.dp.toPx() else 1.dp.toPx())
                val w = size.width
                val h = size.height
                drawRect(hi, Offset(ins + r, ins), Size(w - 2 * (ins + r), px))
                drawRect(hi, Offset(ins, ins + r), Size(px, h - 2 * (ins + r)))
                drawRect(lo, Offset(ins + r, h - ins - px), Size(w - 2 * (ins + r), px))
                drawRect(lo, Offset(w - ins - px, ins + r), Size(px, h - 2 * (ins + r)))
            }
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


// ---- More Luna controls -----------------------------------------------------------------------

/** Icon button for use on a title bar: XP "caption button" (blue glass square with a white border) in Luna. */
@Composable
fun TitleIconButton(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val l = LocalLuna.current
    if (!l.enabled) {
        IconButton(onClick, modifier) { content() }
        return
    }
    val shape = RoundedCornerShape(4.dp)
    val border = if (l.titleText.luminance() > 0.5f) Color.White else l.titleText
    Box(
        modifier
            .padding(horizontal = 4.dp, vertical = 4.dp)
            .size(34.dp)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(lerp(l.title[1], Color.White, 0.35f), l.title[2], lerp(l.title[3], Color.Black, 0.1f))))
            .border(1.5.dp, border, shape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides l.titleText) { content() }
    }
}

/** Bottom tab bar. XP taskbar look in Luna: tabs are raised buttons and the current one is pressed in. */
@Composable
fun LunaTabBar(labels: List<String>, icons: List<ImageVector>, selected: Int, showLabels: Boolean, onSelect: (Int) -> Unit) {
    val l = LocalLuna.current
    val accent = MaterialTheme.colorScheme.primary
    Row(
        Modifier.fillMaxWidth().titleBar().windowInsetsPadding(WindowInsets.navigationBars).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        labels.forEachIndexed { i, label ->
            val on = i == selected
            val face = if (on) Brush.verticalGradient(listOf(lerp(l.faceMid, accent, 0.30f), lerp(l.faceBottom, accent, 0.22f)))
            else Brush.verticalGradient(listOf(l.faceTop, l.faceMid, l.faceBottom))
            Column(
                Modifier
                    .weight(1f)
                    .height(if (showLabels) 52.dp else 40.dp)
                    .clip(RoundedCornerShape(l.radius))
                    .background(face)
                    .bevelBorder(raised = !on)
                    .clickable(role = Role.Tab) { onSelect(i) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(icons[i], label, Modifier.size(22.dp), tint = l.text)
                if (showLabels) Text(label, fontSize = 11.sp, maxLines = 1, color = l.text, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}

/** On/off control: XP checkbox (sunken white box with a tick) in Luna, Material switch otherwise. */
@Composable
fun AppToggle(checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val l = LocalLuna.current
    if (!l.enabled) {
        Switch(checked = checked, onCheckedChange = onChange, modifier = modifier)
        return
    }
    Box(
        modifier
            .padding(4.dp)
            .size(22.dp)
            .background(l.list)
            .bevelBorder(raised = false)
            .clickable(role = Role.Checkbox) { onChange(!checked) },
        contentAlignment = Alignment.Center,
    ) {
        if (checked) Icon(Icons.Filled.Check, "On", Modifier.size(16.dp), tint = l.text)
    }
}

/** Label on the left, toggle on the right, with optional small description underneath. */
@Composable
fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit, description: String? = null) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            if (description != null) Text(description, style = MaterialTheme.typography.bodySmall)
        }
        AppToggle(checked, onChange)
    }
}

/** Selectable option: tonal (accent border) when picked. Used instead of chips so Luna keeps its raised look. */
@Composable
fun AppChoice(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    AppButton(onClick, modifier, tonal = selected, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
        Text(label, maxLines = 1)
    }
}

/** Tab strip for settings. XP property-sheet tabs in Luna (current tab is joined to the page below), Material tabs otherwise. */
@Composable
fun AppTabs(labels: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val l = LocalLuna.current
    if (!l.enabled) {
        androidx.compose.material3.ScrollableTabRow(selectedTabIndex = selected, modifier = modifier, edgePadding = 8.dp) {
            labels.forEachIndexed { i, label ->
                androidx.compose.material3.Tab(selected = i == selected, onClick = { onSelect(i) }, text = { Text(label, maxLines = 1) })
            }
        }
        return
    }
    Row(modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp).padding(top = 6.dp), verticalAlignment = Alignment.Bottom) {
        labels.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier
                    .padding(end = 2.dp)
                    .height(if (on) 38.dp else 32.dp)
                    .clip(RoundedCornerShape(topStart = l.radius, topEnd = l.radius))
                    .background(if (on) l.panel else lerp(l.panel, l.edgeDark, 0.12f))
                    .bevelBorder(raised = true)
                    .clickable(role = Role.Tab) { onSelect(i) }
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = l.text, maxLines = 1, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}
