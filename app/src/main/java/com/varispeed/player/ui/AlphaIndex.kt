package com.varispeed.player.ui

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.Normalizer

private val LETTERS: List<Char> = listOf('#') + ('A'..'Z')

/** 'A'..'Z' for the first letter (accents stripped), '#' for everything else. */
fun letterOf(s: String): Char {
    val c = s.trimStart().firstOrNull() ?: return '#'
    val base = Normalizer.normalize(c.toString(), Normalizer.Form.NFD).firstOrNull()?.uppercaseChar() ?: return '#'
    return if (base in 'A'..'Z') base else '#'
}

/** For a list already sorted by [keys], the index of the first entry of each letter. */
fun buildLetterIndex(keys: List<String>): Map<Char, Int> {
    val m = HashMap<Char, Int>()
    keys.forEachIndexed { i, k -> m.putIfAbsent(letterOf(k), i) }
    return m
}

/**
 * A–Z strip along the right edge. Tap or drag to jump; a bubble shows the current letter.
 * Letters with no entries are dimmed and skip to the next available letter.
 * Put it in a Box on top of the list and give it a modifier that fills the Box; only the strip takes touches.
 */
@Composable
fun AlphaIndex(firstIndex: Map<Char, Int>, modifier: Modifier = Modifier, onJump: (Int) -> Unit) {
    var active by remember { mutableStateOf<Char?>(null) }
    val jumpTo by rememberUpdatedState(onJump)
    val colors = MaterialTheme.colorScheme

    fun jump(y: Float, h: Int) {
        if (h <= 0) return
        val i = (y / h * LETTERS.size).toInt().coerceIn(0, LETTERS.size - 1)
        val target = (i until LETTERS.size).firstOrNull { LETTERS[it] in firstIndex }
            ?: (i downTo 0).firstOrNull { LETTERS[it] in firstIndex }
        if (target != null) {
            active = LETTERS[target]
            jumpTo(firstIndex.getValue(LETTERS[target]))
        }
    }

    Box(modifier) {
        active?.let { c ->
            Surface(
                shape = CircleShape,
                color = colors.primary.copy(alpha = 0.92f),
                modifier = Modifier.align(Alignment.Center).size(68.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(c.toString(), fontSize = 30.sp, color = colors.onPrimary)
                }
            }
        }
        Column(
            Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(22.dp)
                .padding(vertical = 6.dp)
                .pointerInput(firstIndex) {
                    detectTapGestures(onPress = { off ->
                        jump(off.y, size.height)
                        tryAwaitRelease()
                        active = null
                    })
                }
                .pointerInput(firstIndex) {
                    detectVerticalDragGestures(
                        onDragStart = { jump(it.y, size.height) },
                        onDragEnd = { active = null },
                        onDragCancel = { active = null },
                        onVerticalDrag = { change, _ ->
                            change.consume()
                            jump(change.position.y, size.height)
                        },
                    )
                },
            verticalArrangement = Arrangement.SpaceEvenly,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            LETTERS.forEach { c ->
                Text(
                    c.toString(),
                    fontSize = 10.sp,
                    lineHeight = 10.sp,
                    color = if (c in firstIndex) colors.primary else colors.onSurface.copy(alpha = 0.5f),
                )
            }
        }
    }
}
