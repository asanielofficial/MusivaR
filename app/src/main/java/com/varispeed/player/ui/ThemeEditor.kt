package com.varispeed.player.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.varispeed.player.app

private val BASES = listOf("bevel" to "Bevel", "gel" to "Gel", "glass" to "Glass")

/** The theme chooser's extras: your own themes, the editor, and theme-file import and export. Lives in Settings → Appearance. */
@Composable
fun CustomThemeSection(store: ThemeStore) {
    val ctx = LocalContext.current
    val app = ctx.app
    val t = store.theme
    val customs = store.customs
    var editing by remember { mutableStateOf(t.customId.isNotEmpty()) }
    var confirmDelete by remember { mutableStateOf(false) }
    val toast: (String) -> Unit = { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show() }
    val current = customs.find(t.customId)

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val text = runCatching { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } }.getOrNull()
            if (text == null) toast("Could not read that file")
            else customs.import(text).fold(
                { n -> toast(if (n == 1) "Added 1 theme" else "Added $n themes"); store.refresh() },
                { e -> toast("Theme file refused:\n" + (e.message ?: "invalid file")) },
            )
        }
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null && current != null) {
            runCatching { ctx.contentResolver.openOutputStream(uri, "wt")?.use { it.write(CustomThemes.write(listOf(current)).toByteArray()) } }
                .fold({ toast("Theme saved") }, { toast("Could not save: ${it.message}") })
        }
    }

    fun use(c: CustomTheme?) {
        store.update(t.copy(customId = c?.id.orEmpty(), custom = c))
        app.widgetUpdater.refresh()
    }

    Section("Your themes") {
        Text(
            "Make your own theme: start from Bevel, Gel or Glass, change any colour and the gloss, glow and corner effects, " +
                "then export it as a theme file to share. Theme files use the Classic-Look format.",
            style = MaterialTheme.typography.bodySmall,
        )
        if (customs.list.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                customs.list.forEach { c -> AppChoice(c.name, c.id == t.customId, { use(c); editing = true }) }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppButton(onClick = {
                val base = if (t.style == ThemeStyle.Material) "bevel" else t.style.id
                val c = CustomTheme(customs.newId("My theme"), "My theme", base)
                customs.upsert(c); use(c); editing = true
            }) { Text("New theme") }
            AppButton(onClick = { importer.launch(arrayOf("application/json", "*/*")) }) { Text("Import file") }
            if (current != null) {
                AppButton(onClick = { editing = !editing }, toggled = editing) { Text("Edit") }
                AppButton(onClick = {
                    val copy = current.copy(id = customs.newId(current.name + " copy"), name = current.name + " copy")
                    customs.upsert(copy); use(copy); editing = true
                }) { Text("Duplicate") }
                AppButton(onClick = { exporter.launch(current.id + ".json") }) { Text("Export") }
                AppButton(onClick = { confirmDelete = true }) { Text("Delete") }
            }
        }
        if (current != null) {
            AppChoice("Stop using ${current.name}", false, { use(null) })
        }
    }

    if (current != null && editing) ThemeEditor(store, current)

    if (confirmDelete && current != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${current.name}?") },
            text = { Text("The theme is removed from this device. Export it first if you want to keep it.") },
            confirmButton = {
                AppButton(onClick = { confirmDelete = false; customs.remove(current.id); store.refresh(); app.widgetUpdater.refresh(); editing = false }, tonal = true) { Text("Delete") }
            },
            dismissButton = { AppButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ThemeEditor(store: ThemeStore, c: CustomTheme) {
    val t = store.theme
    val dark = t.mode == ThemeMode.Dark
    val app = LocalContext.current.app
    var pick by remember { mutableStateOf<String?>(null) } // a token name, or "accent"

    fun apply(n: CustomTheme, persist: Boolean = true) {
        store.customs.upsert(n, persist)
        store.refresh()
        if (persist) app.widgetUpdater.refresh()
    }

    val shown = c.palette(dark)
    val overrides = if (dark) c.dark else c.light

    Section("Edit theme") {
        AppTextField(c.name, { apply(c.copy(name = it.take(40)), persist = false) }, "Name")
        Text("Base style", style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BASES.forEach { (id, label) -> AppChoice(label, c.base == id, { apply(c.copy(base = id)) }) }
        }
        Text("Editing the ${if (dark) "dark" else "light"} version. The preview is the whole app.", style = MaterialTheme.typography.bodySmall)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeMode.entries.forEach { m -> AppChoice(m.label, t.mode == m, { store.update(t.copy(mode = m)); app.widgetUpdater.refresh() }) }
        }
    }

    Section("Colours") {
        Text("Tap a colour to change it. Colours you changed are marked; reset puts the base value back.", style = MaterialTheme.typography.bodySmall)
        SwatchRow("Accent (selection and waveform)", c.accent ?: shown.selection, c.accent != null, { pick = "accent" }) { apply(c.copy(accent = null)) }
        Tokens.names.forEach { n ->
            SwatchRow(Tokens.labels[n] ?: n, Tokens.get(shown, n), overrides.containsKey(n), { pick = n }) {
                apply(if (dark) c.copy(dark = c.dark - n) else c.copy(light = c.light - n))
            }
        }
    }

    Section("Effects") {
        Text("Gloss, highlights and corners. Glow shows on buttons that are pressed or switched on. The selection effects style the active tab, the filled part of sliders and seek bars, and chosen items.", style = MaterialTheme.typography.bodySmall)
        val fx = c.fx
        listOf(
            "radius" to "Button corner radius", "gloss" to "Gloss", "innerHighlight" to "Top highlight", "glow" to "Glow",
            "titleSheen" to "Title bar sheen", "windowSheen" to "Window sheen", "windowGradient" to "Window gradient",
            "selectionLift" to "Selection: lighter top", "selectionSink" to "Selection: darker bottom", "selectionOutline" to "Selection: outline",
            "selectionRim" to "Selection: top rim", "selectionGloss" to "Selection: gloss", "fieldShade" to "List and field inner shade",
        ).forEach { (k, label) ->
            val v = fx.get(k)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Text(if (k == "radius") "${v.toInt()} px" else "${(v * 100f).toInt()}%", style = MaterialTheme.typography.labelMedium)
            }
            AppSlider(
                value = v,
                onValueChange = { nv -> apply(c.copy(effects = c.effects + (k to if (k == "radius") nv.toInt().toFloat() else nv)), persist = false) },
                valueRange = 0f..Effects.max(k),
                onValueChangeFinished = { store.customs.save(); app.widgetUpdater.refresh() },
            )
        }
        AppButton(onClick = { apply(c.copy(effects = emptyMap())) }) { Text("Reset effects to the base style") }
    }

    pick?.let { which ->
        val start = if (which == "accent") (c.accent ?: shown.selection) else Tokens.get(shown, which)
        ColorPickerDialog(
            title = if (which == "accent") "Accent" else Tokens.labels[which] ?: which,
            start = start,
            onDismiss = { pick = null },
            onPick = { col ->
                pick = null
                apply(
                    when {
                        which == "accent" -> c.copy(accent = col)
                        dark -> c.copy(dark = c.dark + (which to col))
                        else -> c.copy(light = c.light + (which to col))
                    },
                )
            },
        )
    }
}

@Composable
private fun SwatchRow(label: String, colour: Color, changed: Boolean, onTap: () -> Unit, onReset: () -> Unit) {
    val l = LocalLuna.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onTap).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(28.dp).background(colour).border(1.dp, l.p.text.copy(alpha = 0.5f)))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(colour.toHex() + if (changed) "  ·  changed" else "", style = MaterialTheme.typography.labelSmall)
        }
        if (changed) AppButton(onClick = onReset, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 4.dp)) { Text("Reset") }
    }
}

/** Hue, saturation and brightness sliders plus a hex box. */
@Composable
fun ColorPickerDialog(title: String, start: Color, onDismiss: () -> Unit, onPick: (Color) -> Unit) {
    val hsv = remember(start) {
        val a = FloatArray(3)
        android.graphics.Color.colorToHSV(android.graphics.Color.rgb((start.red * 255f + 0.5f).toInt(), (start.green * 255f + 0.5f).toInt(), (start.blue * 255f + 0.5f).toInt()), a)
        a
    }
    var h by remember(start) { mutableStateOf(hsv[0]) }
    var s by remember(start) { mutableStateOf(hsv[1]) }
    var v by remember(start) { mutableStateOf(hsv[2]) }
    fun colour() = Color(android.graphics.Color.HSVToColor(floatArrayOf(h, s, v)))
    var hex by remember(start) { mutableStateOf(start.toHex()) }
    fun sync() { hex = colour().toHex() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.fillMaxWidth().size(48.dp).background(colour()).border(1.dp, LocalLuna.current.p.text.copy(alpha = 0.5f)))
                Text("Hue", style = MaterialTheme.typography.labelMedium)
                AppSlider(h, { h = it; sync() }, valueRange = 0f..359f)
                Text("Saturation", style = MaterialTheme.typography.labelMedium)
                AppSlider(s, { s = it; sync() })
                Text("Brightness", style = MaterialTheme.typography.labelMedium)
                AppSlider(v, { v = it; sync() })
                AppTextField(hex, { x ->
                    hex = x
                    parseHex(x)?.let { c ->
                        val a = FloatArray(3)
                        android.graphics.Color.colorToHSV(android.graphics.Color.rgb((c.red * 255f + 0.5f).toInt(), (c.green * 255f + 0.5f).toInt(), (c.blue * 255f + 0.5f).toInt()), a)
                        h = a[0]; s = a[1]; v = a[2]
                    }
                }, "Hex colour (#rrggbb)")
            }
        },
        confirmButton = { AppButton(onClick = { onPick(parseHex(hex) ?: colour()) }, tonal = true) { Text("Use colour") } },
        dismissButton = { AppButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
