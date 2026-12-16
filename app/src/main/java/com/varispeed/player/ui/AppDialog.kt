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

/** Progress bar: a sunken track with the theme's selection fill. */
@Composable
fun AppProgress(fraction: Float, modifier: Modifier = Modifier) {
    val l = LocalLuna.current
    val shape = if (l.flat) RoundedCornerShape(50) else if (l.bevel) RectangleShape else RoundedCornerShape(l.radius)
    Box(modifier.height(14.dp).sunkenPanel(shape)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(14.dp).selectionFill(l, shape))
    }
}
