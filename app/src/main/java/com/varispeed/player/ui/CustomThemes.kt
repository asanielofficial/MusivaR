package com.varispeed.player.ui

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.graphics.Color
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * The gradients and overlays of THEMING.md "Effects". Radii are pixels (0..32), the rest are strengths (0..1).
 * The last seven decide how selections, tabs and field backgrounds look.
 */
data class Effects(
    val radius: Float, val titleRadius: Float, val gloss: Float, val innerHighlight: Float,
    val glow: Float, val titleSheen: Float, val windowSheen: Float, val windowGradient: Float,
    val selectionLift: Float = 0f, val selectionSink: Float = 0f, val selectionOutline: Float = 0f, val selectionRim: Float = 0f,
    val selectionGloss: Float = 0f, val inactiveSelection: Float = 0.55f, val fieldShade: Float = 0f,
) {
    fun get(name: String): Float = when (name) {
        "radius" -> radius; "titleRadius" -> titleRadius; "gloss" -> gloss; "innerHighlight" -> innerHighlight
        "glow" -> glow; "titleSheen" -> titleSheen; "windowSheen" -> windowSheen; "windowGradient" -> windowGradient
        "selectionLift" -> selectionLift; "selectionSink" -> selectionSink; "selectionOutline" -> selectionOutline
        "selectionRim" -> selectionRim; "selectionGloss" -> selectionGloss; "inactiveSelection" -> inactiveSelection
        else -> fieldShade
    }

    fun with(name: String, v: Float): Effects = when (name) {
        "radius" -> copy(radius = v); "titleRadius" -> copy(titleRadius = v); "gloss" -> copy(gloss = v)
        "innerHighlight" -> copy(innerHighlight = v); "glow" -> copy(glow = v); "titleSheen" -> copy(titleSheen = v)
        "windowSheen" -> copy(windowSheen = v); "windowGradient" -> copy(windowGradient = v)
        "selectionLift" -> copy(selectionLift = v); "selectionSink" -> copy(selectionSink = v)
        "selectionOutline" -> copy(selectionOutline = v); "selectionRim" -> copy(selectionRim = v)
        "selectionGloss" -> copy(selectionGloss = v); "inactiveSelection" -> copy(inactiveSelection = v)
        else -> copy(fieldShade = v)
    }

    companion object {
        val NAMES = listOf(
            "radius", "titleRadius", "gloss", "innerHighlight", "glow", "titleSheen", "windowSheen", "windowGradient",
            "selectionLift", "selectionSink", "selectionOutline", "selectionRim", "selectionGloss", "inactiveSelection", "fieldShade",
        )
        val None = Effects(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)
        val Gel = Effects(3f, 7f, 0.28f, 0.55f, 0.6f, 0.18f, 0f, 0.03f, 0.18f, 0.12f, 0.4f, 0.33f, 0f, 0.55f, 0.08f)
        val Glass = Effects(3f, 6f, 0.45f, 0.7f, 0.8f, 0.4f, 0.22f, 0.06f, 0.1f, 0.15f, 0.4f, 0.32f, 0.27f, 0.55f, 0.08f)
        fun forStyle(id: String) = when (id) { "gel" -> Gel; "glass" -> Glass; else -> None }
        fun max(name: String) = if (name == "radius" || name == "titleRadius") 32f else 1f
    }
}

/** The 17 colour tokens by their file names. */
object Tokens {
    val names = listOf(
        "face", "window", "text", "light", "shadow", "dark", "edge", "border", "selection", "selectionText",
        "title1", "title2", "titleText", "wave", "buttonTop", "buttonBottom", "hover",
    )

    fun get(p: Palette, n: String): Color = when (n) {
        "face" -> p.face; "window" -> p.window; "text" -> p.text; "light" -> p.light; "shadow" -> p.shadow
        "dark" -> p.dark; "edge" -> p.edge; "border" -> p.border; "selection" -> p.selection
        "selectionText" -> p.selectionText; "title1" -> p.title1; "title2" -> p.title2; "titleText" -> p.titleText
        "wave" -> p.wave; "buttonTop" -> p.buttonTop; "buttonBottom" -> p.buttonBottom; else -> p.hover
    }

    fun set(p: Palette, n: String, c: Color): Palette = when (n) {
        "face" -> p.copy(face = c); "window" -> p.copy(window = c); "text" -> p.copy(text = c); "light" -> p.copy(light = c)
        "shadow" -> p.copy(shadow = c); "dark" -> p.copy(dark = c); "edge" -> p.copy(edge = c); "border" -> p.copy(border = c)
        "selection" -> p.copy(selection = c); "selectionText" -> p.copy(selectionText = c); "title1" -> p.copy(title1 = c)
        "title2" -> p.copy(title2 = c); "titleText" -> p.copy(titleText = c); "wave" -> p.copy(wave = c)
        "buttonTop" -> p.copy(buttonTop = c); "buttonBottom" -> p.copy(buttonBottom = c); else -> p.copy(hover = c)
    }

    val labels = mapOf(
        "face" to "Window and button face", "window" to "List and field background", "text" to "Text", "light" to "Inner highlight",
        "shadow" to "Inner shade", "dark" to "Outer shade", "edge" to "Outer highlight", "border" to "Field outline",
        "selection" to "Selection", "selectionText" to "Selected text", "title1" to "Title bar start", "title2" to "Title bar end",
        "titleText" to "Title text", "wave" to "Waveform / accent", "buttonTop" to "Button top", "buttonBottom" to "Button bottom", "hover" to "Hover / active",
    )
}

fun Color.toHex(): String = "#%02x%02x%02x".format((red * 255f + 0.5f).toInt(), (green * 255f + 0.5f).toInt(), (blue * 255f + 0.5f).toInt())

fun parseHex(s: String): Color? {
    val h = s.trim().removePrefix("#")
    if (h.length != 6 || !h.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) return null
    return Color(0xFF000000L or h.toLong(16))
}

/**
 * A theme file entry (THEMING.md section 7): a base style, an optional accent, colour overrides for light and dark,
 * and optional effect overrides. Anything left out follows the base.
 */
data class CustomTheme(
    val id: String,
    val name: String,
    val base: String = "bevel",
    val accent: Color? = null,
    val light: Map<String, Color> = emptyMap(),
    val dark: Map<String, Color> = emptyMap(),
    val effects: Map<String, Float> = emptyMap(),
) {
    /** The base palette with the accent and the overrides applied. */
    fun palette(isDark: Boolean): Palette {
        var p = Palettes.of(base, isDark)
        accent?.let { a ->
            p = p.copy(
                selection = a,
                selectionText = if (contrast(a, Color.White) >= contrast(a, Color.Black)) Color.White else Color.Black,
                wave = if (isDark) brighter(a, 0.5f) else a,
            )
        }
        (if (isDark) dark else light).forEach { (k, v) -> p = Tokens.set(p, k, v) }
        return p
    }

    val fx: Effects get() = effects.entries.fold(Effects.forStyle(base)) { e, (k, v) -> e.with(k, v) }
}

/** The user's own themes, kept in `themes.json` (the Classic-Look theme file format). */
class CustomThemes(private val file: File) {
    val list = mutableStateListOf<CustomTheme>()

    init {
        runCatching { if (file.exists()) list.addAll(parse(file.readText()).getOrThrow()) }
    }

    fun find(id: String?): CustomTheme? = if (id.isNullOrEmpty()) null else ThemePresets.find(id) ?: list.firstOrNull { it.id == id }

    fun save() { runCatching { file.writeText(write(list)) } }

    fun upsert(t: CustomTheme, persist: Boolean = true) {
        val i = list.indexOfFirst { it.id == t.id }
        if (i >= 0) list[i] = t else list.add(t)
        if (persist) save()
    }

    fun remove(id: String) { list.removeAll { it.id == id }; save() }

    fun newId(name: String): String {
        val stem = name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "theme" }
        var id = stem
        var n = 2
        while (id in BUILT_IN || list.any { it.id == id }) id = "$stem-${n++}"
        return id
    }

    /** Adds the themes of a theme file. Returns how many were added, or the reason the file was refused (nothing is applied then). */
    fun import(text: String): Result<Int> = parse(text).map { incoming ->
        incoming.forEach { t ->
            val id = if (t.id in BUILT_IN) newId(t.id) else t.id
            upsert(t.copy(id = id))
        }
        incoming.size
    }

    companion object {
        val BUILT_IN = setOf("bevel", "gel", "glass", "material", "classic", "luna", "aero")

        fun parse(text: String): Result<List<CustomTheme>> = runCatching {
            val root = JSONObject(text)
            val arr = root.optJSONArray("themes") ?: error("No \"themes\" list in the file")
            val problems = ArrayList<String>()
            val out = ArrayList<CustomTheme>()
            fun colours(o: JSONObject?, where: String): Map<String, Color> {
                val m = LinkedHashMap<String, Color>()
                if (o == null) return m
                for (k in o.keys()) {
                    if (k !in Tokens.names) { problems.add("$where: unknown token \"$k\""); continue }
                    val c = parseHex(o.optString(k))
                    if (c == null) problems.add("$where.$k: \"${o.optString(k)}\" is not a #rrggbb colour") else m[k] = c
                }
                return m
            }
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val id = o.optString("id").trim()
                val where = id.ifEmpty { "theme ${i + 1}" }
                if (id.isEmpty()) problems.add("$where: missing id")
                val base = o.optString("base", "bevel").ifEmpty { "bevel" }
                if (base !in listOf("bevel", "gel", "glass")) problems.add("$where: base must be bevel, gel or glass")
                val accent = if (o.has("accent")) parseHex(o.optString("accent")).also { if (it == null) problems.add("$where.accent: not a #rrggbb colour") } else null
                val fx = LinkedHashMap<String, Float>()
                o.optJSONObject("effects")?.let { e ->
                    for (k in e.keys()) {
                        val v = e.optDouble(k, Double.NaN).toFloat()
                        when {
                            k !in Effects.NAMES -> problems.add("$where.effects: unknown effect \"$k\"")
                            v.isNaN() || v < 0f || v > Effects.max(k) -> problems.add("$where.effects.$k: must be 0 to ${Effects.max(k).toInt()}")
                            else -> fx[k] = v
                        }
                    }
                }
                out.add(CustomTheme(id, o.optString("name", id).ifEmpty { id }, base, accent, colours(o.optJSONObject("light"), "$where.light"), colours(o.optJSONObject("dark"), "$where.dark"), fx))
            }
            if (problems.isNotEmpty()) error(problems.take(6).joinToString("\n") + if (problems.size > 6) "\n…and ${problems.size - 6} more" else "")
            if (out.isEmpty()) error("The file has no themes")
            out
        }

        fun write(themes: List<CustomTheme>): String {
            val arr = JSONArray()
            for (t in themes) {
                val o = JSONObject().put("id", t.id).put("name", t.name).put("base", t.base)
                t.accent?.let { o.put("accent", it.toHex()) }
                fun m(map: Map<String, Color>) = JSONObject().also { j -> Tokens.names.forEach { k -> map[k]?.let { j.put(k, it.toHex()) } } }
                if (t.light.isNotEmpty()) o.put("light", m(t.light))
                if (t.dark.isNotEmpty()) o.put("dark", m(t.dark))
                if (t.effects.isNotEmpty()) o.put("effects", JSONObject().also { j -> Effects.NAMES.forEach { k -> t.effects[k]?.let { v -> j.put(k, v.toDouble()) } } })
                arr.put(o)
            }
            return JSONObject().put("version", 1).put("themes", arr).toString(2)
        }
    }
}
