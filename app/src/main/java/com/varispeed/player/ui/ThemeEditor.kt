package com.varispeed.player.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.varispeed.player.app

private val BASES = listOf("bevel" to "Bevel", "gel" to "Gel", "glass" to "Glass")
private val FAMILIES = listOf("bevel" to "Bevel", "gel" to "Gel", "glass" to "Glass", "material" to "Flat", "mine" to "Mine")

/** One-tap effect sets for the editor. */
private val LOOKS: List<Pair<String, Map<String, Float>>> = listOf(
    "Flat" to mapOf("radius" to 2f, "gloss" to 0f, "innerHighlight" to 0f, "glow" to 0f, "titleSheen" to 0f, "windowSheen" to 0f, "windowGradient" to 0f, "selectionLift" to 0f, "selectionSink" to 0f, "selectionOutline" to 0f, "selectionRim" to 0f, "selectionGloss" to 0f, "fieldShade" to 0f),
    "Soft" to mapOf("radius" to 8f, "gloss" to 0.18f, "innerHighlight" to 0.35f, "glow" to 0.4f, "titleSheen" to 0.1f, "windowSheen" to 0f, "windowGradient" to 0.04f, "selectionLift" to 0.12f, "selectionSink" to 0.08f, "selectionOutline" to 0.2f, "selectionRim" to 0.2f, "selectionGloss" to 0f, "fieldShade" to 0.06f),
    "Glossy" to mapOf("radius" to 5f, "gloss" to 0.38f, "innerHighlight" to 0.6f, "glow" to 0.7f, "titleSheen" to 0.3f, "windowSheen" to 0.05f, "windowGradient" to 0.05f, "selectionLift" to 0.22f, "selectionSink" to 0.15f, "selectionOutline" to 0.4f, "selectionRim" to 0.35f, "selectionGloss" to 0.15f, "fieldShade" to 0.1f),
    "Candy" to mapOf("radius" to 16f, "gloss" to 0.65f, "innerHighlight" to 0.85f, "glow" to 0.8f, "titleSheen" to 0.4f, "windowSheen" to 0.1f, "windowGradient" to 0.08f, "selectionLift" to 0.3f, "selectionSink" to 0.18f, "selectionOutline" to 0.45f, "selectionRim" to 0.4f, "selectionGloss" to 0.4f, "fieldShade" to 0.12f),
    "Glass" to mapOf("radius" to 4f, "gloss" to 0.5f, "innerHighlight" to 0.75f, "glow" to 1f, "titleSheen" to 0.55f, "windowSheen" to 0.3f, "windowGradient" to 0.08f, "selectionLift" to 0.12f, "selectionSink" to 0.18f, "selectionOutline" to 0.4f, "selectionRim" to 0.35f, "selectionGloss" to 0.35f, "fieldShade" to 0.08f),
)

/** A small working model of a theme, drawn with the same code as the real app. */
@Composable
private fun ThemeCard(theme: AppTheme, name: String, chosen: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val outer = LocalLuna.current
    val look = remember(theme.mode, theme.style, theme.colour, theme.custom) { buildLuna(theme, ctx) }
    val frame = RoundedCornerShape(10.dp)
    Column(
        modifier.clip(frame)
            .border(if (chosen) 3.dp else 1.dp, if (chosen) outer.p.selection else outer.p.text.copy(alpha = 0.25f), frame)
            .clickable(onClick = onClick).padding(4.dp),
    ) {
        CompositionLocalProvider(LocalLuna provides look, LocalContentColor provides look.p.text) {
            val p = look.p
            val small = MaterialTheme.typography.labelSmall
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(if (look.bevel) 0.dp else 7.dp)).background(p.face).windowOverlay(look)) {
                Row(Modifier.fillMaxWidth().titleBar().padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(name, Modifier.weight(1f), color = p.titleText, style = small, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Box(Modifier.size(10.dp).raisedSurface(shape = RoundedCornerShape(2.dp)))
                }
                Column(Modifier.padding(5.dp).fillMaxWidth().sunkenPanel()) {
                    Text("Now playing", Modifier.fillMaxWidth().selectionFill(look).padding(horizontal = 5.dp, vertical = 2.dp), color = p.selectionText, style = small)
                    Text("Next song", Modifier.padding(horizontal = 5.dp, vertical = 2.dp), color = p.text, style = small)
                }
                Row(Modifier.padding(start = 5.dp, end = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(width = 30.dp, height = 18.dp).raisedSurface(), Alignment.Center) { Text("▶", color = p.text, style = small) }
                    Spacer(Modifier.width(6.dp))
                    Box(Modifier.weight(1f).height(8.dp).sunkenPanel()) { Box(Modifier.fillMaxWidth(0.6f).height(8.dp).selectionFill(look)) }
                }
            }
        }
        Text(if (chosen) "✓ $name" else name, Modifier.fillMaxWidth().padding(top = 3.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Settings → Appearance: pick a look from pictures, recolour it, or copy it and change anything. */
@Composable
fun ThemeStudio(store: ThemeStore) {
    val ctx = LocalContext.current
    val app = ctx.app
    val t = store.theme
    val customs = store.customs
    val current = customs.find(t.customId)
    val mine = current != null && !current.id.startsWith(ThemePresets.PREFIX)
    var family by remember {
        mutableStateOf(if (mine) "mine" else current?.base ?: t.style.id)
    }
    var editing by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val toast: (String) -> Unit = { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show() }

    fun set(n: AppTheme) { store.update(n); app.widgetUpdater.refresh() }
    fun use(c: CustomTheme) = set(t.copy(customId = c.id, custom = c, colour = "default"))
    fun useStyle(s: ThemeStyle) = set(t.copy(style = s, customId = "", custom = null, colour = "default"))

    /** A copy of whatever is showing now, in "Mine", ready to edit. */
    fun customise() {
        val from = current
        val name = ((from?.name ?: if (t.style == ThemeStyle.Material) "Bevel" else t.style.label) + " copy").take(40)
        val accent = ThemeColours.find(t.colour).value
        var copy = from?.copy(id = customs.newId(name), name = name)
            ?: CustomTheme(customs.newId(name), name, if (t.style == ThemeStyle.Material) "bevel" else t.style.id)
        if (accent != null) copy = copy.copy(accent = accent)
        customs.upsert(copy); use(copy)
        family = "mine"; editing = true
    }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val text = runCatching { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } }.getOrNull()
            if (text == null) toast("Could not read that file")
            else customs.import(text).fold(
                { n -> toast(if (n == 1) "Added 1 theme" else "Added $n themes"); family = "mine"; store.refresh() },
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

    Section("Theme") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeMode.entries.forEach { m -> AppChoice(m.label, t.mode == m, { set(t.copy(mode = m)) }) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FAMILIES.forEach { (id, label) -> AppChoice(label, family == id, { family = id }) }
        }

        // What the chosen family offers: a name, how it would look, whether it is in use, and how to use it.
        val cards: List<Card> = buildList {
            fun builtIn(s: ThemeStyle, label: String) = add(
                Card(label, t.copy(style = s, customId = "", custom = null, colour = "default"), t.customId.isEmpty() && t.style == s) { useStyle(s) },
            )
            fun custom(c: CustomTheme) = add(
                Card(c.name, t.copy(customId = c.id, custom = c, colour = "default"), t.customId == c.id) { use(c) },
            )
            when (family) {
                "material" -> builtIn(ThemeStyle.Material, "Material You")
                "mine" -> customs.list.forEach { custom(it) }
                else -> {
                    builtIn(ThemeStyle.fromId(family), "Classic " + FAMILIES.first { it.first == family }.second)
                    ThemePresets.all.filter { it.base == family }.forEach { custom(it) }
                }
            }
        }
        cards.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { c -> ThemeCard(c.theme, c.name, c.chosen, c.pick, Modifier.weight(1f)) }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        if (family == "mine") {
            if (cards.isEmpty()) Text("Nothing here yet. Pick any look and press Customise, or import a theme file.", style = MaterialTheme.typography.bodySmall)
            AppButton(onClick = { importer.launch(arrayOf("application/json", "*/*")) }) { Text("Import theme file") }
        }
    }

    Section("Accent colour") {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val ring = LocalLuna.current.p.text
            ThemeColours.all.forEach { c ->
                val on = ThemeColours.find(t.colour).id == c.id
                Box(
                    Modifier.size(38.dp).clip(CircleShape)
                        .background(c.value?.let { Brush.verticalGradient(listOf(brighter(it, 0.45f), it, darker(it, 0.2f))) } ?: Brush.sweepGradient(listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)))
                        .border(if (on) 3.dp else 1.dp, if (on) ring else ring.copy(alpha = 0.3f), CircleShape)
                        .clickable { set(t.copy(colour = c.id)) },
                )
            }
        }
        Text(ThemeColours.find(t.colour).let { if (it.value == null) "Using the theme's own colours." else "${it.label} highlights, title bars and borders." }, style = MaterialTheme.typography.bodySmall)
    }

    Section("Make it yours") {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (mine) {
                AppButton(onClick = { editing = !editing }, toggled = editing) { Text("Edit") }
                AppButton(onClick = { customise() }) { Text("Duplicate") }
                AppButton(onClick = { exporter.launch(current!!.id + ".json") }) { Text("Export") }
                AppButton(onClick = { confirmDelete = true }) { Text("Delete") }
            } else {
                AppButton(onClick = { customise() }, tonal = true) { Text("Customise this theme") }
            }
        }
        Text("Customising makes a copy you can change colour by colour. The ready-made looks stay as they are.", style = MaterialTheme.typography.bodySmall)
    }

    if (mine && editing) ThemeEditor(store, current!!)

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

private class Card(val name: String, val theme: AppTheme, val chosen: Boolean, val pick: () -> Unit)

private val GROUPS = listOf(
    "Highlight" to listOf("accent", "selection", "selectionText", "wave", "hover"),
    "Background and text" to listOf("face", "window", "text"),
    "Title bar" to listOf("title1", "title2", "titleText"),
    "Buttons" to listOf("buttonTop", "buttonBottom"),
    "3D edges and outlines" to listOf("edge", "light", "shadow", "dark", "border"),
)

private val SHORT = mapOf(
    "accent" to "Accent", "selection" to "Selection", "selectionText" to "Selected text", "wave" to "Waveform", "hover" to "Glow",
    "face" to "Face", "window" to "Lists", "text" to "Text", "title1" to "Start", "title2" to "End", "titleText" to "Text",
    "buttonTop" to "Top", "buttonBottom" to "Bottom", "edge" to "Highlight", "light" to "Inner light", "shadow" to "Shade", "dark" to "Outer shade", "border" to "Outline",
)

@Composable
private fun ThemeEditor(store: ThemeStore, c: CustomTheme) {
    val t = store.theme
    val dark = t.mode == ThemeMode.Dark
    val app = LocalContext.current.app
    var pick by remember { mutableStateOf<String?>(null) } // a token name, or "accent"
    var advanced by remember { mutableStateOf(false) }

    fun apply(n: CustomTheme, persist: Boolean = true) {
        store.customs.upsert(n, persist)
        store.refresh()
        if (persist) app.widgetUpdater.refresh()
    }

    val shown = c.palette(dark)
    val overrides = if (dark) c.dark else c.light
    fun colourOf(n: String) = if (n == "accent") (c.accent ?: shown.selection) else Tokens.get(shown, n)
    fun isChanged(n: String) = if (n == "accent") c.accent != null else overrides.containsKey(n)

    Section("Edit theme") {
        AppTextField(c.name, { apply(c.copy(name = it.take(40)), persist = false) }, "Name")
        Text("Shape", style = MaterialTheme.typography.titleSmall)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BASES.forEach { (id, label) -> AppChoice(label, c.base == id, { apply(c.copy(base = id)) }) }
        }
        Text("Finish", style = MaterialTheme.typography.titleSmall)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LOOKS.forEach { (label, fx) -> AppChoice(label, fx.all { (k, v) -> c.fx.get(k) == v }, { apply(c.copy(effects = fx)) }) }
        }
        Text("Editing the ${if (dark) "dark" else "light"} colours. The whole app is the preview.", style = MaterialTheme.typography.bodySmall)
    }

    Section("Colours") {
        GROUPS.forEach { (group, names) ->
            Text(group, style = MaterialTheme.typography.titleSmall)
            names.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { n ->
                        val col = colourOf(n)
                        Column(Modifier.weight(1f).clickable { pick = n }, horizontalAlignment = Alignment.CenterHorizontally) {
                            val shape = RoundedCornerShape(8.dp)
                            Box(Modifier.fillMaxWidth().height(40.dp).clip(shape).background(col).border(1.dp, LocalLuna.current.p.text.copy(alpha = 0.4f), shape))
                            Text((SHORT[n] ?: n) + if (isChanged(n)) " •" else "", style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        Text("Tap a colour to change it. A dot marks the ones you changed.", style = MaterialTheme.typography.bodySmall)
    }

    Section("Fine tuning") {
        AppButton(onClick = { advanced = !advanced }, toggled = advanced) { Text(if (advanced) "Hide sliders" else "Show every slider") }
        if (advanced) {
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
            AppButton(onClick = { apply(c.copy(effects = emptyMap())) }) { Text("Reset effects") }
        }
    }

    pick?.let { which ->
        ColorPickerDialog(
            title = SHORT[which]?.takeIf { which == "accent" } ?: Tokens.labels[which] ?: which,
            start = colourOf(which),
            onDismiss = { pick = null },
            onReset = if (!isChanged(which)) null else {
                {
                    pick = null
                    apply(
                        when {
                            which == "accent" -> c.copy(accent = null)
                            dark -> c.copy(dark = c.dark - which)
                            else -> c.copy(light = c.light - which)
                        },
                    )
                }
            },
            onPick = { col ->
                pick = null
                apply(
                    when {
                        which == "accent" -> {
                            // The accent only shows where no colour of its own is set, so clear the ones it drives.
                            val driven = setOf("selection", "selectionText", "wave")
                            c.copy(accent = col, light = c.light - driven, dark = c.dark - driven)
                        }
                        dark -> c.copy(dark = c.dark + (which to col))
                        else -> c.copy(light = c.light + (which to col))
                    },
                )
            },
        )
    }
}

private val QUICK = listOf(
    0xFFFF1744, 0xFFFF6D00, 0xFFFFC400, 0xFF76E000, 0xFF00C853, 0xFF00BFA5, 0xFF00B0FF, 0xFF2962FF,
    0xFF651FFF, 0xFFD500F9, 0xFFFF4081, 0xFF800000, 0xFF000080, 0xFF008080, 0xFFC0C0C0, 0xFFFFFFFF, 0xFF808080, 0xFF000000,
).map { Color(it) }

private fun hsvOf(c: Color): FloatArray {
    val a = FloatArray(3)
    android.graphics.Color.colorToHSV(android.graphics.Color.rgb((c.red * 255f + 0.5f).toInt(), (c.green * 255f + 0.5f).toInt(), (c.blue * 255f + 0.5f).toInt()), a)
    return a
}

private fun hsv(h: Float, s: Float, v: Float) = Color(android.graphics.Color.HSVToColor(floatArrayOf(h, s, v)))

/** Reports where a finger is inside the box, as fractions of its width and height, for as long as it is down. */
private fun Modifier.dragPoint(key: Any?, on: (Float, Float) -> Unit): Modifier = pointerInput(key) {
    awaitEachGesture {
        val down = awaitFirstDown()
        fun report(p: Offset) = on((p.x / size.width).coerceIn(0f, 1f), (p.y / size.height).coerceIn(0f, 1f))
        report(down.position)
        down.consume()
        while (true) {
            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) break
            report(change.position)
            change.consume()
        }
    }
}

/** A colour square (saturation across, brightness down), a hue strip, ready-made colours and a hex box. */
@Composable
fun ColorPickerDialog(title: String, start: Color, onDismiss: () -> Unit, onPick: (Color) -> Unit, onReset: (() -> Unit)? = null) {
    var h by remember(start) { mutableStateOf(hsvOf(start)[0]) }
    var s by remember(start) { mutableStateOf(hsvOf(start)[1]) }
    var v by remember(start) { mutableStateOf(hsvOf(start)[2]) }
    var hex by remember(start) { mutableStateOf(start.toHex()) }
    fun sync() { hex = hsv(h, s, v).toHex() }
    fun take(c: Color) { val a = hsvOf(c); h = a[0]; s = a[1]; v = a[2] }
    val line = LocalLuna.current.p.text.copy(alpha = 0.5f)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth().height(28.dp).border(1.dp, line)) {
                    Box(Modifier.weight(1f).height(28.dp).background(start))
                    Box(Modifier.weight(1f).height(28.dp).background(hsv(h, s, v)))
                }
                Box(
                    Modifier.fillMaxWidth().height(150.dp).border(1.dp, line)
                        .background(Brush.horizontalGradient(listOf(Color.White, hsv(h, 1f, 1f))))
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                        .drawBehind {
                            val at = Offset(s * size.width, (1f - v) * size.height)
                            drawCircle(Color.Black, 9.dp.toPx(), at, style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx()))
                            drawCircle(Color.White, 9.dp.toPx(), at, style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
                        }
                        .dragPoint(start) { x, y -> s = x; v = 1f - y; sync() },
                )
                Box(
                    Modifier.fillMaxWidth().height(30.dp).border(1.dp, line)
                        .background(Brush.horizontalGradient((0..6).map { hsv((it * 60f) % 360f, 1f, 1f) }))
                        .drawBehind {
                            val x = h / 360f * size.width
                            drawRect(Color.Black, Offset(x - 4.dp.toPx(), 0f), androidx.compose.ui.geometry.Size(8.dp.toPx(), size.height), style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx()))
                            drawRect(Color.White, Offset(x - 4.dp.toPx(), 0f), androidx.compose.ui.geometry.Size(8.dp.toPx(), size.height), style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
                        }
                        .dragPoint(start) { x, _ -> h = x * 359f; sync() },
                )
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    QUICK.forEach { q -> Box(Modifier.size(30.dp).background(q).border(1.dp, line).clickable { take(q); hex = q.toHex() }) }
                }
                AppTextField(hex, { x -> hex = x; parseHex(x)?.let { take(it) } }, "Hex colour (#rrggbb)")
                if (onReset != null) AppButton(onClick = onReset) { Text("Back to the theme's colour") }
            }
        },
        confirmButton = { AppButton(onClick = { onPick(parseHex(hex) ?: hsv(h, s, v)) }, tonal = true) { Text("Use colour") } },
        dismissButton = { AppButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
