package com.varispeed.player.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.window.DialogProperties

/**
 * Dialog as the Classic-Look spec draws it: `face` with a raised edge, the window gradient and sheen, and a 5 px stripe
 * inset 3 in `title1` (glass: `title2`) along the top. Material You keeps its own dialog. Same parameters as the Material one.
 */
@Composable
fun AlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
) {
    val l = LocalLuna.current
    if (l.flat) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = onDismissRequest, confirmButton = confirmButton, modifier = modifier,
            dismissButton = dismissButton, title = title, text = text,
        )
        return
    }
    Dialog(onDismissRequest = onDismissRequest, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        CompositionLocalProvider(LocalContentColor provides l.p.text) {
            Column(modifier.padding(horizontal = 24.dp).widthIn(max = 480.dp).fillMaxWidth().raisedPanel().windowOverlay(l)) {
                Box(Modifier.padding(3.dp).fillMaxWidth().height(5.dp).background(if (l.style == ThemeStyle.Glass) l.p.title2 else l.p.title1))
                if (title != null) Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp)) {
                    ProvideTextStyle(MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)) { title() }
                }
                if (text != null) Box(Modifier.weight(1f, fill = false).padding(horizontal = 16.dp, vertical = 12.dp)) {
                    ProvideTextStyle(MaterialTheme.typography.bodyMedium) { text() }
                }
                Row(
                    Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically,
                ) {
                    dismissButton?.invoke()
                    confirmButton()
                }
            }
        }
    }
}

/** Menu per the spec: background `face` in bevel, otherwise `window`, with the raised edge (an outline in gel and glass). */
@Composable
fun DropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val l = LocalLuna.current
    if (l.flat) {
        androidx.compose.material3.DropdownMenu(expanded, onDismissRequest, modifier, content = content)
        return
    }
    androidx.compose.material3.DropdownMenu(
        expanded, onDismissRequest, modifier.bevelBorder(raised = true),
        shape = RectangleShape, containerColor = if (l.bevel) l.p.face else l.p.window, tonalElevation = 0.dp, content = content,
    )
}

/**
 * Progress bar. Bevel, gel and glass: a sunken `face` trough with the selection look in blocks 8 wide, 2 apart, inset 3.
 * Material You: a rounded track with a smooth fill.
 */
@Composable
fun AppProgress(fraction: Float, modifier: Modifier = Modifier) {
    val l = LocalLuna.current
    val f = fraction.coerceIn(0f, 1f)
    if (l.flat) {
        val shape = RoundedCornerShape(50)
        Box(modifier.height(12.dp).sunkenPanel(shape)) { Box(Modifier.fillMaxWidth(f).height(12.dp).selectionFill(l, shape)) }
        return
    }
    val look = selectionLook(l)
    Box(
        modifier.height(18.dp).background(l.p.face).bevelBorder(raised = false).drawBehind {
            val inset = 3.dp.toPx()
            val w = 8.dp.toPx()
            val gap = 2.dp.toPx()
            val room = size.width - 2 * inset
            val n = ((room + gap) / (w + gap)).toInt()
            val lit = (f * n + 0.5f).toInt().coerceIn(0, n)
            val top = inset
            val h = size.height - 2 * inset
            for (i in 0 until lit) {
                val x = inset + i * (w + gap)
                drawRect(Brush.verticalGradient(listOf(look.top, look.bottom), startY = top, endY = top + h), Offset(x, top), Size(w, h))
                if (look.glossAlpha > 0f) drawRect(Fixed.white.copy(alpha = look.glossAlpha.coerceIn(0f, 1f)), Offset(x, top), Size(w, h / 2f))
            }
        },
    )
}

/** Icon button in the spirit of a classic flat toolbar button: flat until pressed, then a pressed raised surface. */
@Composable
fun IconButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable () -> Unit) {
    val l = LocalLuna.current
    if (l.flat) {
        androidx.compose.material3.IconButton(onClick, modifier, enabled, content = content)
        return
    }
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by androidx.compose.foundation.interaction.collectIsPressedAsState(interaction)
    val shape = if (l.bevel) RectangleShape else RoundedCornerShape(l.radius)
    Box(
        modifier.defaultMinSize(40.dp, 40.dp).padding(2.dp)
            .then(if (pressed) Modifier.raisedSurface(true, shape) else Modifier)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val c = LocalContentColor.current
        CompositionLocalProvider(LocalContentColor provides if (enabled) c else c.copy(alpha = 0.38f)) { content() }
    }
}

/** Menu entry: while pressed it takes the theme's selection look with `selectionText` (the spec's menu highlight). */
@Composable
fun DropdownMenuItem(
    text: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
) {
    val l = LocalLuna.current
    if (l.flat) {
        androidx.compose.material3.DropdownMenuItem(text, onClick, modifier, leadingIcon, trailingIcon, enabled)
        return
    }
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by androidx.compose.foundation.interaction.collectIsPressedAsState(interaction)
    val fg = if (pressed) l.p.selectionText else l.p.text
    Row(
        modifier.fillMaxWidth().widthIn(min = 112.dp).defaultMinSize(minHeight = 48.dp)
            .then(if (pressed) Modifier.selectionFill(l) else Modifier)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides if (enabled) fg else fg.copy(alpha = 0.38f)) {
            if (leadingIcon != null) { leadingIcon(); androidx.compose.foundation.layout.Spacer(Modifier.padding(start = 12.dp)) }
            ProvideTextStyle(MaterialTheme.typography.bodyLarge) { text() }
            if (trailingIcon != null) { androidx.compose.foundation.layout.Spacer(Modifier.padding(start = 12.dp)); trailingIcon() }
        }
    }
}

/** Separator line: in bevel, gel and glass an etched groove (shadow over light), in Material You the plain divider. */
@Composable
fun HorizontalDivider(modifier: Modifier = Modifier, color: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Unspecified) {
    val l = LocalLuna.current
    if (l.flat) {
        if (color == androidx.compose.ui.graphics.Color.Unspecified) androidx.compose.material3.HorizontalDivider(modifier) else androidx.compose.material3.HorizontalDivider(modifier, color = color)
        return
    }
    val dark = if (color == androidx.compose.ui.graphics.Color.Unspecified) l.p.shadow else color
    Box(modifier.fillMaxWidth().height(2.dp).drawBehind {
        drawRect(dark, Offset.Zero, Size(size.width, 1.dp.toPx()))
        drawRect(l.p.light, Offset(0f, 1.dp.toPx()), Size(size.width, 1.dp.toPx()))
    })
}
