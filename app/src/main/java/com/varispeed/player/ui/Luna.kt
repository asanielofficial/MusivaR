package com.varispeed.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Every component here reads colours by role from the palette tokens (THEMING.md section 2) and draws the two
// primitives of section 6: edge(rect, sunken) and raised(rect, pressed). No colour literals live in this file.

// ---- Primitives -------------------------------------------------------------------------------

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

/**
 * The 3D edge. `bevel` uses two rings (raised: edge/dark then light/shadow; sunken: shadow/edge then dark/light).
 * `luna` and `aero` use one outline: `border` when sunken, `shadow` when raised.
 */
private fun DrawScope.drawEdge(l: Luna, raised: Boolean, px: Float, rings: Int) {
    if (l.flat) return // flat theme: surfaces are told apart by colour alone
    val p = l.p
    val t = px.coerceAtLeast(1f)
    if (l.bevel) {
        if (raised) {
            ring(0f, t, p.edge, p.dark)
            if (rings > 1) ring(t, t, p.light, p.shadow)
        } else {
            ring(0f, t, p.shadow, p.edge)
            if (rings > 1) ring(t, t, p.dark, p.light)
        }
    } else {
        val c = if (raised) p.shadow else p.border
        ring(0f, t, c, c)
    }
}

/** Draws the edge over the element (so children can't hide it). Each ring is one device pixel wide at 1dp or more. */
@Composable
fun Modifier.bevelBorder(raised: Boolean, rings: Int = 2): Modifier {
    val l = LocalLuna.current
    return this.drawWithContent {
        drawContent()
        drawEdge(l, raised, kotlin.math.round(1.dp.toPx()), rings)
    }
}

// ---- Effects (THEMING.md "Effects: gradients and overlays") -------------------------------------

/** Numbers for a selection highlight, as THEMING.md "Selection and backgrounds" computes them. */
class SelectionLook(val top: Color, val bottom: Color, val outline: Color?, val rimAlpha: Float, val glossAlpha: Float)

private fun desaturate(c: Color, k: Float): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(android.graphics.Color.rgb((c.red * 255f + 0.5f).toInt(), (c.green * 255f + 0.5f).toInt(), (c.blue * 255f + 0.5f).toInt()), hsv)
    hsv[1] *= k
    return Color(android.graphics.Color.HSVToColor(hsv))
}

fun selectionLook(l: Luna, active: Boolean = true): SelectionLook {
    val fx = l.fx
    val p = l.p
    val base = if (active) p.selection else androidx.compose.ui.graphics.lerp(desaturate(p.selection, 0.3f), p.face, fx.inactiveSelection)
    val dim = if (l.dark) 0.5f else 1f
    return SelectionLook(
        top = if (fx.selectionLift > 0f) brighter(base, fx.selectionLift) else base,
        bottom = if (fx.selectionSink > 0f) darker(base, fx.selectionSink) else base,
        outline = if (fx.selectionOutline > 0f) darker(base, fx.selectionOutline * (if (active) 1f else 0.625f)) else null,
        rimAlpha = fx.selectionRim * dim,
        glossAlpha = fx.selectionGloss * dim,
    )
}

/** A selected row, tab, bar or filled part of a slider: gradient, gloss over the upper half, rim, outline (flat fill when all strengths are 0). */
fun Modifier.selectionFill(l: Luna, shape: Shape = RectangleShape, active: Boolean = true): Modifier {
    if (l.flat) return this.background(l.p.selection, shape)
    val look = selectionLook(l, active)
    val glass = l.style == ThemeStyle.Glass
    return this.clip(shape).drawBehind {
        val r = l.fx.radius.dp.toPx()
        val corner = androidx.compose.ui.geometry.CornerRadius(r, r)
        val half = 0.5.dp.toPx()
        val inset = Size((size.width - 2 * half).coerceAtLeast(0f), (size.height - 2 * half).coerceAtLeast(0f))
        drawRoundRect(Brush.verticalGradient(listOf(look.top, look.bottom)), Offset(half, half), inset, corner)
        if (look.glossAlpha > 0f) drawRect(Fixed.white.copy(alpha = look.glossAlpha.coerceIn(0f, 1f)), Offset(half, half), Size(inset.width, inset.height / 2f))
        if (look.rimAlpha > 0f) {
            val a = Fixed.white.copy(alpha = look.rimAlpha.coerceIn(0f, 1f))
            if (glass) {
                val one = 1.dp.toPx()
                drawRoundRect(a, Offset(one + half, one + half), Size((size.width - 2 * one - 2 * half).coerceAtLeast(0f), (size.height - 2 * one - 2 * half).coerceAtLeast(0f)), corner, style = Stroke(one))
            } else {
                drawRect(a, Offset(r, half), Size((size.width - 2 * r).coerceAtLeast(0f), 1.dp.toPx()))
            }
        }
        look.outline?.let { drawRoundRect(it, Offset(half, half), inset, corner, style = Stroke(1.dp.toPx())) }
    }
}

/** Gloss on the upper half and a 1 px highlight under the top edge of a button. A press cuts the gloss to 30% and drops the highlight. */
private fun Modifier.glossOverlay(l: Luna, pressed: Boolean): Modifier {
    val fx = l.fx
    if (l.flat || (fx.gloss <= 0f && fx.innerHighlight <= 0f)) return this
    val dim = if (l.dark) 0.5f else 1f
    return drawBehind {
        val a = (fx.gloss * dim * (if (pressed) 0.3f else 1f)).coerceIn(0f, 1f)
        if (a > 0f) {
            if (l.style == ThemeStyle.Glass) {
                drawRect(Fixed.white.copy(alpha = a), size = Size(size.width, size.height * 0.5f))
            } else {
                val h = size.height * 0.55f
                drawRect(Brush.verticalGradient(listOf(Fixed.white.copy(alpha = a), Fixed.white.copy(alpha = 0f)), startY = 0f, endY = h), size = Size(size.width, h))
            }
        }
        if (!pressed && fx.gloss > 0.45f) {
            val from = size.height * 0.6f
            drawRect(
                Brush.verticalGradient(listOf(Fixed.white.copy(alpha = 0f), Fixed.white.copy(alpha = 0.4f * dim)), startY = from, endY = size.height),
                Offset(0f, from), Size(size.width, size.height - from),
            )
        }
        if (!pressed && fx.innerHighlight > 0f) {
            val one = 1.dp.toPx()
            drawRect(Fixed.white.copy(alpha = (fx.innerHighlight * dim).coerceIn(0f, 1f)), Offset(one, one), Size((size.width - 2 * one).coerceAtLeast(0f), one))
        }
    }
}

/** A soft ring in the hover colour just inside a button that is pressed or switched on. */
private fun Modifier.glowRing(l: Luna, on: Boolean): Modifier {
    if (!on || l.flat || l.bevel || l.fx.glow <= 0f) return this
    return drawWithContent {
        drawContent()
        val w = 1.5.dp.toPx()
        val r = l.fx.radius.dp.toPx()
        drawRoundRect(l.p.hover.copy(alpha = (l.fx.glow * 0.7f).coerceIn(0f, 1f)), Offset(w, w), Size(size.width - 2 * w, size.height - 2 * w), androidx.compose.ui.geometry.CornerRadius(r, r), style = Stroke(w))
    }
}

/** The window face: the lighter-at-the-top gradient, and for glass the diagonal sheen from the top-left corner. */
internal fun Modifier.windowOverlay(l: Luna): Modifier {
    val fx = l.fx
    if (l.flat || (fx.windowGradient <= 0f && fx.windowSheen <= 0f)) return this
    return drawBehind {
        val glass = l.style == ThemeStyle.Glass
        if (fx.windowGradient > 0f) {
            val top = androidx.compose.ui.graphics.lerp(l.p.face, Fixed.white, fx.windowGradient.coerceIn(0f, 1f))
            drawRect(Brush.verticalGradient(0f to top, 0.6f to l.p.face, 1f to l.p.face))
        }
        if (glass && fx.windowSheen > 0f) {
            val tint = l.p.title2
            drawRect(Brush.verticalGradient(listOf(tint.copy(alpha = 0.34f), tint.copy(alpha = 0f)), startY = 0f, endY = size.height * 0.4f))
        }
        if (fx.windowSheen > 0f) {
            val a = (fx.windowSheen * (if (l.dark) 0.5f else 1f)).coerceIn(0f, 1f)
            val reach = size.width * 0.38f
            drawRect(Brush.linearGradient(listOf(Fixed.white.copy(alpha = a), Fixed.white.copy(alpha = 0f)), start = Offset.Zero, end = Offset(reach, reach)))
        }
    }
}

/**
 * Raised surface: buttons and thumbs. bevel: `face` with a raised edge (pressed: sunken edge). luna and aero: a vertical
 * gradient `buttonTop` to `buttonBottom` (aero with the glass split) and an outline; pressed or toggled swaps and darkens it.
 */
@Composable
fun Modifier.raisedSurface(pressed: Boolean = false, shape: Shape? = null): Modifier {
    val l = LocalLuna.current
    val p = l.p
    if (l.bevel) return this.background(p.face).glossOverlay(l, pressed).bevelBorder(raised = !pressed)
    if (l.flat) {
        val fs = shape ?: l.buttonShape
        return this.clip(fs).background(if (pressed) p.selection else p.buttonTop)
    }
    val s = shape ?: RoundedCornerShape(l.radius)
    val top = if (pressed) darker(p.buttonBottom, 0.08f) else p.buttonTop
    val bottom = if (pressed) darker(p.buttonTop, 0.08f) else p.buttonBottom
    val brush = if (l.style == ThemeStyle.Glass) {
        Brush.verticalGradient(0f to top, 0.48f to darker(top, 0.03f), 0.52f to brighter(bottom, 0.05f), 1f to bottom)
    } else {
        Brush.verticalGradient(listOf(top, bottom))
    }
    val outline = when {
        p.buttonOutline != Color.Unspecified -> p.buttonOutline // set by the Color setting or the theme
        l.style == ThemeStyle.Glass -> p.dark
        l.dark -> Fixed.lunaOutlineDark
        else -> Fixed.lunaOutlineLight
    }
    return this.clip(s).background(brush).glossOverlay(l, pressed).border(1.dp, outline, s).glowRing(l, pressed)
}

/** Flat `face` panel with a raised edge: menus, dialogs, window frames. */
@Composable
fun Modifier.raisedPanel(shape: Shape = RectangleShape): Modifier {
    val l = LocalLuna.current
    if (l.flat) return this.clip(if (shape == RectangleShape) RoundedCornerShape(l.radius) else shape).background(l.p.light)
    return this.clip(shape).background(l.p.face).bevelBorder(raised = true)
}

/** `window` area with a sunken edge: lists, fields, trees. */
@Composable
fun Modifier.sunkenPanel(shape: Shape = RectangleShape): Modifier {
    val l = LocalLuna.current
    if (l.flat) return this.clip(if (shape == RectangleShape) RoundedCornerShape(l.radius) else shape).background(l.p.window)
    val shade = (l.fx.fieldShade * (if (l.dark) 3.75f else 1f)).coerceIn(0f, 1f)
    return this.clip(shape).background(l.p.window).then(
        if (shade > 0f) Modifier.drawBehind {
            val h = 6.dp.toPx().coerceAtMost(size.height)
            drawRect(Brush.verticalGradient(listOf(Fixed.black.copy(alpha = shade), Fixed.black.copy(alpha = 0f)), startY = 0f, endY = h), size = Size(size.width, h))
        } else Modifier,
    ).bevelBorder(raised = false)
}

/**
 * Title bar: `title1` to `title2`, left to right in bevel and top to bottom otherwise. Glass adds white over the top
 * half (35% opacity, 8% in dark). Also used for the top bar of every screen.
 */
@Composable
fun Modifier.titleBar(): Modifier {
    val l = LocalLuna.current
    val p = l.p
    if (l.flat) return this.background(p.title1)
    val brush = when (l.style) {
        ThemeStyle.Bevel -> Brush.horizontalGradient(listOf(p.title1, p.title2))
        ThemeStyle.Gel -> Brush.verticalGradient(
            0f to brighter(p.title1, 0.45f), 0.1f to p.title1, 0.42f to p.title2, 0.82f to p.title2,
            0.93f to brighter(p.title2, 0.2f), 1f to darker(p.title2, 0.35f),
        )
        else -> Brush.verticalGradient(listOf(p.title1, p.title2))
    }
    var m = this.background(brush)
    val fx = l.fx
    val dim = if (l.dark) 0.5f else 1f
    if (l.style != ThemeStyle.Bevel && (fx.gloss > 0f || fx.titleSheen > 0f || fx.innerHighlight > 0f)) {
        m = m.drawBehind {
            if (l.style == ThemeStyle.Glass) {
                drawRect(Fixed.white.copy(alpha = (fx.gloss * dim).coerceIn(0f, 1f)), size = Size(size.width, size.height * 0.5f))
                if (fx.titleSheen > 0f) {
                    // Two soft diagonal reflections, brightest down the middle.
                    for ((centre, scale) in listOf(0.30f to 1f, 0.70f to 0.6f)) {
                        val x = centre * size.width
                        val spread = 0.13f * size.width
                        val lean = 0.1f * size.height
                        val streak = Path().apply {
                            moveTo(x - spread, size.height); lineTo(x - spread + lean, 0f); lineTo(x + spread + lean, 0f); lineTo(x + spread, size.height); close()
                        }
                        val peak = Fixed.white.copy(alpha = (fx.titleSheen * scale * dim * 0.7f).coerceIn(0f, 1f))
                        drawPath(streak, Brush.horizontalGradient(0f to peak.copy(alpha = 0f), 0.5f to peak, 1f to peak.copy(alpha = 0f), startX = x - spread, endX = x + spread))
                    }
                }
            } else if (fx.titleSheen > 0f) {
                val h = size.height * 0.45f
                drawRect(
                    Brush.verticalGradient(listOf(Fixed.white.copy(alpha = (fx.titleSheen * dim).coerceIn(0f, 1f)), Fixed.white.copy(alpha = 0f)), startY = 0f, endY = h),
                    size = Size(size.width, h),
                )
            }
            if (fx.innerHighlight > 0f) drawRect(Fixed.white.copy(alpha = (fx.innerHighlight * dim).coerceIn(0f, 1f)), size = Size(size.width, 1.dp.toPx()))
        }
    }
    return m
}

/** Full-screen backdrop: `face`. */
@Composable
fun AppBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val l = LocalLuna.current
    // Without this, text on a transparent Scaffold falls back to the root default (black), which is unreadable in dark mode.
    Box(modifier.fillMaxSize().background(l.p.face).windowOverlay(l)) {
        CompositionLocalProvider(LocalContentColor provides l.p.text) { content() }
    }
}

@Composable
fun rowColors(selected: Boolean = false): androidx.compose.material3.ListItemColors {
    if (!selected) return androidx.compose.material3.ListItemDefaults.colors(containerColor = Color.Transparent)
    // A picked row is drawn as a selection, so its text uses selectionText.
    val t = LocalLuna.current.p.selectionText
    return androidx.compose.material3.ListItemDefaults.colors(
        containerColor = Color.Transparent, headlineColor = t, supportingColor = t, overlineColor = t, leadingIconColor = t, trailingIconColor = t,
    )
}

/** A row the person has ticked: the theme's selection look (gradient, gloss, rim, outline) instead of a flat tint. */
@Composable
fun Modifier.pickedLook(on: Boolean): Modifier = if (on) this.selectionFill(LocalLuna.current) else this

/** Text on a title bar: bold, `titleText`. */
@Composable
fun titleTextStyle(): TextStyle = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold, color = LocalLuna.current.p.titleText)

/** Makes text and icons inside a title bar use `titleText`. */
@Composable
fun ProvideTitleColors(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalContentColor provides LocalLuna.current.p.titleText, content = content)
}

// ---- Controls -------------------------------------------------------------------------------

/**
 * Raised button. [toggled] draws it pressed in (selected choice, playing). [tonal] marks the default button: an extra
 * frame in `dark` (bevel) or `selection`. Keyboard focus shows a dashed outline in `text`.
 */
@Composable
fun AppButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tonal: Boolean = false,
    enabled: Boolean = true,
    toggled: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    content: @Composable RowScope.() -> Unit,
) {
    val l = LocalLuna.current
    val p = l.p
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val shape = l.buttonShape
    val flatDefault = l.flat && tonal
    Row(
        modifier
            .defaultMinSize(minHeight = 36.dp)
            .then(
                if (flatDefault) Modifier.clip(shape).background(if (pressed) darker(p.selection, 0.1f) else p.selection)
                else Modifier.raisedSurface(pressed || toggled, shape)
            )
            .then(if (tonal && !l.flat) Modifier.border(if (l.bevel) 1.dp else 2.dp, if (l.bevel) p.dark else p.selection, shape) else Modifier)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .drawWithContent {
                drawContent()
                if (focused) {
                    val inset = 3.dp.toPx()
                    drawRect(
                        p.text, Offset(inset, inset), Size(size.width - 2 * inset, size.height - 2 * inset),
                        style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 2.dp.toPx()))),
                    )
                }
            }
            .padding(contentPadding),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val fg = if (flatDefault) p.selectionText else p.text
        CompositionLocalProvider(LocalContentColor provides if (enabled) fg else fg.copy(alpha = 0.5f)) {
            ProvideTextStyle(MaterialTheme.typography.labelLarge) { content() }
        }
    }
}

/** Small raised square button ([selected] draws it pressed in). */
@Composable
fun AppIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    content: @Composable () -> Unit,
) {
    AppButton(onClick, modifier.defaultMinSize(minWidth = 44.dp), toggled = selected, contentPadding = PaddingValues(10.dp)) { content() }
}

/** Big play/pause button: a raised button (round in luna and aero, square in bevel) that stays pressed in while playing. */
@Composable
fun PlayOrb(playing: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 64.dp) {
    val l = LocalLuna.current
    val icon = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow
    val shape: Shape = if (l.bevel) RectangleShape else CircleShape
    Box(
        modifier
            .size(size)
            .raisedSurface(playing, shape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, if (playing) "Pause" else "Play", Modifier.size(size * 0.5f), tint = l.p.text)
    }
}

/** Slider: sunken `window` track 6 high, `selection` fill up to a raised 11 x 20 thumb. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    Slider(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        valueRange = valueRange,
        onValueChangeFinished = onValueChangeFinished,
        thumb = {
            val l = LocalLuna.current
            if (l.flat) Box(Modifier.size(20.dp).clip(CircleShape).background(l.p.wave))
            else Box(Modifier.size(width = 11.dp, height = 20.dp).raisedSurface(false, if (l.bevel) RectangleShape else RoundedCornerShape(l.radius)))
        },
        track = { state ->
            val span = state.valueRange.endInclusive - state.valueRange.start
            val frac = if (span > 0f) (state.value - state.valueRange.start) / span else 0f
            val l = LocalLuna.current
            val trackShape = if (l.flat) RoundedCornerShape(50) else RectangleShape
            Box(Modifier.fillMaxWidth().height(if (l.flat) 8.dp else 6.dp).clip(trackShape).background(if (l.flat) l.p.light else l.p.window)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(frac.coerceIn(0f, 1f)).then(if (l.flat) Modifier.background(l.p.wave) else Modifier.selectionFill(l)))
                Box(Modifier.fillMaxSize().bevelBorder(raised = false))
            }
        },
    )
}

// ---- Title bar, tabs, toggles --------------------------------------------------------------

/**
 * Icon button for a title bar. bevel: a raised button with `text` glyphs. luna and aero: radius 3, gradient from
 * brighter(base, 0.25) to base, white outline at 80%, white glyphs (black on light aero).
 */
@Composable
fun TitleIconButton(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val l = LocalLuna.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    if (l.bevel) {
        Box(
            modifier.padding(4.dp).size(34.dp).raisedSurface(pressed)
                .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { CompositionLocalProvider(LocalContentColor provides l.p.text) { content() } }
        return
    }
    if (l.flat) {
        Box(
            modifier.padding(4.dp).size(34.dp).clip(CircleShape)
                .background(if (pressed) l.p.light else Color.Transparent)
                .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { CompositionLocalProvider(LocalContentColor provides l.p.titleText) { content() } }
        return
    }
    val base = when {
        l.p.titleButton != Color.Unspecified -> l.p.titleButton
        l.style == ThemeStyle.Gel -> Fixed.titleBtnLuna
        l.dark -> Fixed.titleBtnAeroDark
        else -> Fixed.titleBtnAeroLight
    }
    val glyph = if (l.style == ThemeStyle.Glass && !l.dark) Fixed.black else Fixed.white
    val shape = RoundedCornerShape(l.radius)
    val top = if (pressed) base else brighter(base, 0.25f)
    val bottom = if (pressed) darker(base, 0.15f) else base
    Box(
        modifier.padding(4.dp).size(34.dp).clip(shape)
            .background(Brush.verticalGradient(listOf(top, bottom)))
            .border(1.dp, Fixed.white.copy(alpha = 0.8f), shape)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { CompositionLocalProvider(LocalContentColor provides glyph) { content() } }
}

/** Front tab: `face` lightened toward the top by windowGradient x 6 (gel and glass); back tabs: `light` shaded 5% darker. */
private fun Modifier.tabBackground(l: Luna, on: Boolean): Modifier {
    val p = l.p
    if (l.bevel || l.flat) return this.background(if (on) p.face else p.light)
    if (!on) return this.background(androidx.compose.ui.graphics.lerp(p.light, Fixed.black, 0.05f))
    val top = androidx.compose.ui.graphics.lerp(p.face, Fixed.white, (l.fx.windowGradient * 6f).coerceIn(0f, 1f))
    return this.background(Brush.verticalGradient(listOf(top, p.face)))
}

/** The 4 px `selection` bar along the top of the front tab (gel and glass). */
private fun Modifier.tabStripe(l: Luna): Modifier {
    if (l.bevel || l.flat) return this
    val c = l.p.selection
    return this.drawWithContent {
        drawContent()
        drawRect(c, Offset.Zero, Size(size.width, 4.dp.toPx()))
    }
}

/** Bottom tab bar: front tab is `face`, back tabs are `light`. */
@Composable
fun LunaTabBar(labels: List<String>, icons: List<ImageVector>, selected: Int, showLabels: Boolean, onSelect: (Int) -> Unit) {
    val l = LocalLuna.current
    val p = l.p
    if (l.flat) {
        // Like Material's navigation bar: the picked tab sits in a rounded `selection` pill.
        Row(
            Modifier.fillMaxWidth().background(p.light).windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            labels.forEachIndexed { i, label ->
                val on = i == selected
                val fg = if (on) p.selectionText else p.text
                Column(
                    Modifier
                        .weight(1f)
                        .height(if (showLabels) 56.dp else 44.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (on) p.selection else Color.Transparent)
                        .clickable(role = Role.Tab) { onSelect(i) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(icons[i], label, Modifier.size(22.dp), tint = fg)
                    if (showLabels) Text(label, fontSize = 11.sp, maxLines = 1, color = fg, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
        return
    }
    Row(
        Modifier.fillMaxWidth().background(p.face).bevelBorder(raised = true).windowInsetsPadding(WindowInsets.navigationBars).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        labels.forEachIndexed { i, label ->
            val on = i == selected
            Column(
                Modifier
                    .weight(1f)
                    .height(if (showLabels) 52.dp else 40.dp)
                    .tabBackground(l, on)
                    .bevelBorder(raised = true)
                    .then(if (on) Modifier.tabStripe(l) else Modifier)
                    .clickable(role = Role.Tab) { onSelect(i) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(icons[i], label, Modifier.size(22.dp), tint = p.text)
                if (showLabels) Text(label, fontSize = 11.sp, maxLines = 1, color = p.text, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}

/** Checkbox: `window` fill, sunken edge, `text` tick. */
@Composable
fun AppToggle(checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val l = LocalLuna.current
    if (l.flat) {
        val shape = RoundedCornerShape(6.dp)
        Box(
            modifier.padding(4.dp).size(22.dp).clip(shape)
                .background(if (checked) l.p.wave else Color.Transparent)
                .border(2.dp, if (checked) l.p.wave else l.p.dark, shape)
                .clickable(role = Role.Checkbox) { onChange(!checked) },
            contentAlignment = Alignment.Center,
        ) {
            if (checked) Icon(Icons.Filled.Check, "On", Modifier.size(16.dp), tint = if (l.p.wave.luminance() > 0.5f) Fixed.black else Fixed.white)
        }
        return
    }
    Box(
        modifier
            .padding(4.dp)
            .size(22.dp)
            .background(l.p.window)
            .bevelBorder(raised = false)
            .clickable(role = Role.Checkbox) { onChange(!checked) },
        contentAlignment = Alignment.Center,
    ) {
        if (checked) Icon(Icons.Filled.Check, "On", Modifier.size(16.dp), tint = if (l.bevel) l.p.text else darker(l.p.selection, 0.3f))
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

/** Selectable option: a raised button that stays pressed in while picked. */
@Composable
fun AppChoice(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    AppButton(onClick, modifier, toggled = selected, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
        Text(label, maxLines = 1)
    }
}

/** Tab strip: front tab `face` and 3 taller, back tabs `light`; luna and aero add the 2 px top stripe on the front tab. */
@Composable
fun AppTabs(labels: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val l = LocalLuna.current
    val p = l.p
    Row(modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp).padding(top = 6.dp), verticalAlignment = Alignment.Bottom) {
        labels.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier
                    .padding(end = 2.dp)
                    .height(if (l.flat) 36.dp else if (on) 38.dp else 35.dp)
                    .clip(if (l.flat) RoundedCornerShape(50) else RoundedCornerShape(topStart = l.radius, topEnd = l.radius))
                    .then(if (l.flat) Modifier.background(if (on) p.selection else Color.Transparent) else Modifier.tabBackground(l, on))
                    .bevelBorder(raised = true)
                    .then(if (on) Modifier.tabStripe(l) else Modifier)
                    .clickable(role = Role.Tab) { onSelect(i) }
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = if (l.flat && on) p.selectionText else p.text, maxLines = 1, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}


/** Progress spinner in the theme's `selection` colour. */
@Composable
fun AppSpinner(modifier: Modifier = Modifier) {
    androidx.compose.material3.CircularProgressIndicator(
        modifier, color = LocalLuna.current.let { if (it.flat) it.p.wave else it.p.selection }, trackColor = androidx.compose.ui.graphics.Color.Transparent,
    )
}

/**
 * Seek bar with a 48 dp touch target: tap anywhere to jump, or drag. Drawn like the slider (sunken track,
 * `selection` fill, raised thumb) but a little thicker, and it can show A-B loop markers.
 */
@Composable
fun AppSeekBar(
    fraction: Float,
    onChange: (Float) -> Unit,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier,
    markA: Float? = null,
    markB: Float? = null,
) {
    val l = LocalLuna.current
    var widthPx by remember { mutableIntStateOf(1) }
    var dragging by remember { mutableStateOf(false) }
    val thumbW = if (l.flat) 18.dp else 14.dp
    val density = androidx.compose.ui.platform.LocalDensity.current
    fun frac(x: Float) = (x / widthPx.coerceAtLeast(1)).coerceIn(0f, 1f)
    Box(
        modifier.fillMaxWidth().height(48.dp)
            .onSizeChanged { widthPx = it.width }
            .pointerInput(Unit) {
                detectTapGestures { offset -> onChange(frac(offset.x)); onFinish() }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { dragging = true; onChange(frac(it.x)) },
                    onDragEnd = { dragging = false; onFinish() },
                    onDragCancel = { dragging = false; onFinish() },
                    onHorizontalDrag = { change, _ -> change.consume(); onChange(frac(change.position.x)) },
                )
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.fillMaxWidth().height(if (l.flat) 10.dp else 8.dp).clip(if (l.flat) RoundedCornerShape(50) else RectangleShape).background(if (l.flat) l.p.light else l.p.window)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).then(if (l.flat) Modifier.background(l.p.wave) else Modifier.selectionFill(l)))
            Box(Modifier.fillMaxSize().bevelBorder(raised = false))
        }
        listOf(markA, markB).forEach { m ->
            if (m != null) {
                Box(Modifier.fillMaxWidth(m.coerceIn(0f, 1f)).height(20.dp), contentAlignment = Alignment.CenterEnd) {
                    Box(Modifier.width(3.dp).fillMaxHeight().background(l.p.text))
                }
            }
        }
        // The thumb sits so its centre follows the fraction.
        val x = with(density) { (fraction.coerceIn(0f, 1f) * (widthPx - thumbW.toPx())).toDp() }
        if (l.flat) {
            Box(Modifier.offset(x = x).size(if (dragging) thumbW + 4.dp else thumbW).clip(CircleShape).background(l.p.wave))
        } else Box(
            Modifier.offset(x = x).size(width = thumbW, height = if (dragging) 28.dp else 22.dp)
                .raisedSurface(dragging, if (l.bevel) RectangleShape else RoundedCornerShape(l.radius)),
        )
    }
}
