package com.varispeed.player.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.varispeed.player.data.Rule
import com.varispeed.player.data.RuleField
import com.varispeed.player.data.RuleList
import com.varispeed.player.data.RuleOp
import com.varispeed.player.data.RuleOrder

@Composable
private fun <T> Pick(current: T, options: List<T>, label: (T) -> String, modifier: Modifier = Modifier, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.Box(modifier) {
        AppButton(onClick = { open = true }) { Text(label(current), maxLines = 1) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { o -> DropdownMenuItem(text = { Text(label(o)) }, onClick = { open = false; onPick(o) }) }
        }
    }
}

/** Create or change a rule-based smart playlist. */
@Composable
fun RuleListEditor(initial: RuleList, isNew: Boolean, onSave: (RuleList) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(initial.name) }
    var matchAll by remember { mutableStateOf(initial.matchAll) }
    var order by remember { mutableStateOf(initial.order) }
    var limit by remember { mutableStateOf(if (initial.limit > 0) initial.limit.toString() else "") }
    val rules = remember { mutableStateListOf<Rule>().also { it.addAll(initial.rules) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "New smart playlist" else "Edit smart playlist") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppTextField(name, { name = it }, "Name")
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Songs that match")
                    Pick(matchAll, listOf(true, false), { if (it) "all" else "any" }) { matchAll = it }
                    Text("of:")
                }
                rules.forEachIndexed { i, r ->
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Pick(r.field, RuleField.entries, { it.label }) { f ->
                                val ops = RuleOp.forKind(f.kind)
                                rules[i] = r.copy(field = f, op = if (r.op in ops) r.op else ops[0], value = if (f.kind == r.field.kind) r.value else "")
                            }
                            Pick(r.op, RuleOp.forKind(r.field.kind), { it.label }) { rules[i] = r.copy(op = it) }
                            AppButton(onClick = { rules.removeAt(i) }) { Text("✕") }
                        }
                        if (r.field.kind != 2) AppTextField(r.value, { rules[i] = r.copy(value = it) }, if (r.field.kind == 1) "Number" else "Text")
                    }
                }
                AppButton(onClick = { rules += Rule() }) { Text("+ Add rule") }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Order")
                    Pick(order, RuleOrder.entries, { it.label }) { order = it }
                }
                AppTextField(limit, { limit = it.filter(Char::isDigit).take(5) }, "Maximum songs (empty = no limit)")
            }
        },
        confirmButton = {
            AppButton(onClick = {
                onSave(initial.copy(name = name.trim(), matchAll = matchAll, rules = rules.toList(), order = order, limit = limit.toIntOrNull() ?: 0))
            }, enabled = name.isNotBlank()) { Text("Save") }
        },
        dismissButton = { AppButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
