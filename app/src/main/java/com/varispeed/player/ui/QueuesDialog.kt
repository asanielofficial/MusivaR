package com.varispeed.player.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.varispeed.player.app

/** Lists every queue: tap to switch, ⋮ to rename or delete, "New queue" to start another. Long-press or Select picks several. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun QueuesDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val mgr = ctx.app.queues
    var renaming by remember { mutableStateOf<Pair<Long, String>?>(null) }
    var creating by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf(setOf<Long>()) }
    var confirmDelete by remember { mutableStateOf(false) }
    fun toggle(id: Long) { picked = if (id in picked) picked - id else picked + id }
    fun stopPicking() { picking = false; picked = emptySet() }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(if (picked.size == 1) "Delete 1 queue?" else "Delete ${picked.size} queues?") },
            text = { Text("The songs themselves are not deleted.") },
            confirmButton = {
                AppButton(onClick = {
                    confirmDelete = false
                    if (mgr.deleteMany(picked)) stopPicking() else note = "The library is still loading. Try again in a moment."
                }) { Text("Delete") }
            },
            dismissButton = { AppButton(onClick = { confirmDelete = false }, tonal = true) { Text("Cancel") } },
        )
    }

    renaming?.let { (id, old) ->
        var text by remember { mutableStateOf(old) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Rename queue") },
            text = { AppTextField(text, { text = it }, "Name") },
            confirmButton = { AppButton(onClick = { mgr.rename(id, text); renaming = null }, enabled = text.isNotBlank()) { Text("Rename") } },
            dismissButton = { AppButton(onClick = { renaming = null }, tonal = true) { Text("Cancel") } },
        )
    }
    if (creating) {
        var text by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { creating = false },
            title = { Text("New queue") },
            text = { AppTextField(text, { text = it }, "Name (optional)") },
            confirmButton = { AppButton(onClick = { mgr.create(text); creating = false; onDismiss() }) { Text("Create") } },
            dismissButton = { AppButton(onClick = { creating = false }, tonal = true) { Text("Cancel") } },
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Queues") },
        text = {
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!picking) {
                        AppButton(onClick = { picking = true }, tonal = true) { Text("Select") }
                    } else {
                        Text("${picked.size} selected", style = MaterialTheme.typography.labelLarge)
                        AppButton(onClick = { picked = if (picked.size == mgr.infos.size) emptySet() else mgr.infos.map { it.id }.toSet() }, tonal = true) { Text("All") }
                        AppButton(onClick = { confirmDelete = true }, enabled = picked.isNotEmpty() && !ctx.app.together.isGuest) { Text("Delete") }
                        AppButton(onClick = {
                            if (mgr.merge(picked)) onDismiss() else note = "Nothing to merge, or the library is still loading."
                        }, enabled = picked.size > 1 && !ctx.app.together.isGuest) { Text("Merge") }
                        AppButton(onClick = { stopPicking() }, tonal = true) { Text("Done") }
                    }
                }
                mgr.infos.forEach { q ->
                    var menu by remember(q.id) { mutableStateOf(false) }
                    Row(
                        Modifier.fillMaxWidth().pickedLook(picking && q.id in picked).combinedClickable(
                            onClick = {
                                if (picking) toggle(q.id)
                                else if (ctx.app.together.isGuest) note = "Leave the listening session first."
                                else if (mgr.switchTo(q.id)) onDismiss() else note = "The library is still loading. Try again in a moment."
                            },
                            onLongClick = { picking = true; toggle(q.id) },
                        ).padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (picking) Checkbox(q.id in picked, { toggle(q.id) })
                        if (q.active) Icon(Icons.Filled.PlayArrow, "Active", tint = LocalContentColor.current)
                        else Box(Modifier.padding(start = 24.dp))
                        CompositionLocalProvider(LocalContentColor provides if (picking && q.id in picked) LocalLuna.current.p.selectionText else LocalContentColor.current) {
                            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                                Text(q.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                                Text("${q.count} songs", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        if (!picking) Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Queue options") }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = { Text("Rename…") }, onClick = { menu = false; renaming = q.id to q.name })
                                DropdownMenuItem(text = { Text("Delete") }, onClick = {
                                    menu = false
                                    if (!mgr.delete(q.id)) note = "Can't delete the only queue (or the library is still loading)."
                                })
                            }
                        }
                    }
                }
                note?.let { Text(it, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = { AppButton(onClick = { creating = true }, enabled = !ctx.app.together.isGuest) { Text("+ New queue") } },
        dismissButton = { AppButton(onClick = onDismiss, tonal = true) { Text("Close") } },
    )
}
