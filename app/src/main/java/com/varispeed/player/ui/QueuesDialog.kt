package com.varispeed.player.ui

import androidx.compose.foundation.clickable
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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

/** Lists every queue: tap to switch, ⋮ to rename or delete, "New queue" to start another. */
@Composable
fun QueuesDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val mgr = ctx.app.queues
    var renaming by remember { mutableStateOf<Pair<Long, String>?>(null) }
    var creating by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }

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
                mgr.infos.forEach { q ->
                    var menu by remember(q.id) { mutableStateOf(false) }
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            if (mgr.switchTo(q.id)) onDismiss() else note = "The library is still loading. Try again in a moment."
                        }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (q.active) Icon(Icons.Filled.PlayArrow, "Active", tint = MaterialTheme.colorScheme.primary)
                        else Box(Modifier.padding(start = 24.dp))
                        Column(Modifier.weight(1f).padding(start = 8.dp)) {
                            Text(q.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                            Text("${q.count} songs", style = MaterialTheme.typography.bodySmall)
                        }
                        Box {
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
        confirmButton = { AppButton(onClick = { creating = true }) { Text("+ New queue") } },
        dismissButton = { AppButton(onClick = onDismiss, tonal = true) { Text("Close") } },
    )
}
