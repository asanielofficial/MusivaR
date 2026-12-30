package com.varispeed.player.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/**
 * Ready-made looks, each modelled on a desktop or device style of its time. A preset is just a [CustomTheme]
 * that ships with the app: it can be used as it is, or copied into "Mine" and edited.
 */
object ThemePresets {
    const val PREFIX = "preset-"

    private fun c(hex: String): Color = parseHex(hex)!!
    private fun on(bg: Color): Color = if (contrast(bg, Color.White) >= contrast(bg, Color.Black)) Color.White else Color.Black
    private fun mix(a: Color, b: Color, t: Float) = lerp(a, b, t)

    /**
     * Builds both modes from a handful of colours. The light version uses them as they are; the dark version keeps
     * the hues and takes the surfaces from [tint] mixed towards black.
     */
    private fun preset(
        id: String, name: String, base: String,
        face: String, window: String, sel: String, title1: String, title2: String,
        btnTop: String? = null, btnBottom: String? = null, hover: String? = null, tint: String? = null,
        text: String = "#000000", titleText: String? = null, effects: Map<String, Float> = emptyMap(), alwaysDark: Boolean = false,
    ): CustomTheme {
        val f = c(face); val w = c(window); val s = c(sel); val t1 = c(title1); val t2 = c(title2); val tx = c(text)
        val bevel = base == "bevel"
        val top = btnTop?.let(::c) ?: if (bevel) f else mix(f, Color.White, 0.7f)
        val bottom = btnBottom?.let(::c) ?: if (bevel) f else mix(f, Color.Black, 0.08f)
        val tt = titleText?.let(::c) ?: on(mix(t1, t2, 0.5f))

        val light = mapOf(
            "face" to f, "window" to w, "text" to tx,
            "light" to mix(f, Color.White, if (alwaysDark) 0.12f else 0.5f),
            "shadow" to mix(f, Color.Black, 0.32f),
            "dark" to mix(f, Color.Black, if (bevel) 0.85f else 0.55f),
            "edge" to mix(f, Color.White, if (alwaysDark) 0.3f else 0.9f),
            "border" to mix(s, f, if (bevel) 0.55f else 0.25f),
            "selection" to s, "selectionText" to on(s), "title1" to t1, "title2" to t2, "titleText" to tt,
            "wave" to if (alwaysDark) brighter(s, 0.3f) else s,
            "buttonTop" to top, "buttonBottom" to bottom,
            "hover" to (hover?.let(::c) ?: s),
        )
        if (alwaysDark) return CustomTheme(PREFIX + id, name, base, null, light, light, effects)

        val k = tint?.let(::c) ?: s
        val df = mix(k, Color(0xFF101014), 0.78f)
        val dark = mapOf(
            "face" to df, "window" to mix(k, Color(0xFF050508), 0.9f), "text" to Color(0xFFF0F0F4),
            "light" to mix(df, Color.White, 0.1f), "shadow" to mix(df, Color.Black, 0.5f),
            "dark" to if (bevel) Color.Black else mix(df, Color.White, 0.35f),
            "edge" to mix(df, Color.White, 0.3f), "border" to mix(s, df, 0.4f),
            "selection" to s, "selectionText" to on(s),
            "title1" to mix(t1, Color.Black, 0.2f), "title2" to mix(t2, Color.Black, 0.35f),
            "titleText" to on(mix(mix(t1, Color.Black, 0.2f), mix(t2, Color.Black, 0.35f), 0.5f)),
            "wave" to brighter(s, 0.55f),
            "buttonTop" to if (bevel) df else mix(df, k, 0.45f),
            "buttonBottom" to if (bevel) df else mix(df, k, 0.18f),
            "hover" to (hover?.let(::c) ?: brighter(s, 0.4f)),
        )
        return CustomTheme(PREFIX + id, name, base, null, light, dark, effects)
    }

    private val aqua = mapOf("radius" to 14f, "gloss" to 0.6f, "innerHighlight" to 0.8f, "selectionGloss" to 0.35f, "selectionLift" to 0.25f, "titleSheen" to 0.3f)
    private val xp = mapOf("radius" to 4f, "gloss" to 0.35f, "selectionLift" to 0.2f, "titleSheen" to 0.3f)
    private val aero = mapOf("radius" to 4f, "gloss" to 0.5f, "titleSheen" to 0.55f, "windowSheen" to 0.3f, "glow" to 1f, "selectionGloss" to 0.35f)

    val all: List<CustomTheme> by lazy {
        listOf(
            // ---- Bevel: mid-90s desktop colour schemes ----
            preset("teal-desktop", "Teal Desktop", "bevel", "#c0c0c0", "#ffffff", "#000080", "#007070", "#00b0b0", tint = "#008080"),
            preset("brick", "Brick", "bevel", "#c8c0a0", "#fffdf2", "#8c0000", "#800000", "#c84838"),
            preset("rose", "Rose", "bevel", "#d4a8b8", "#fff4f7", "#a0305c", "#8c2050", "#d86890"),
            preset("spruce", "Spruce", "bevel", "#98c8a0", "#f4fff5", "#1c6b30", "#10602a", "#48a860"),
            preset("rainy", "Rainy Day", "bevel", "#8099b8", "#f2f6fc", "#2c4a70", "#24405e", "#5a80a8"),
            preset("eggplant", "Eggplant", "bevel", "#8cb8a8", "#f4fbf8", "#5c2868", "#50205c", "#388878"),
            preset("plum", "Plum", "bevel", "#b098b0", "#fbf6fb", "#582858", "#481848", "#885888"),
            preset("desert", "Desert", "bevel", "#d8ccb0", "#fffaee", "#007c7c", "#006868", "#40a0a0"),
            preset("hotdog", "Hot Dog Stand", "bevel", "#ff1010", "#ffff20", "#000000", "#000000", "#400000", text = "#000000", titleText = "#ffff20", tint = "#c00000"),
            preset("green-screen", "Green Screen", "bevel", "#0c180c", "#000600", "#00c030", "#003808", "#007818", text = "#38ff60", titleText = "#a0ffb0", alwaysDark = true),
            preset("amber", "Amber Terminal", "bevel", "#1c1204", "#080400", "#ffa000", "#3c2400", "#805000", text = "#ffb838", titleText = "#ffd888", alwaysDark = true),
            preset("hifi", "Hi-Fi Rack", "bevel", "#2c2c44", "#000000", "#20d040", "#10103c", "#40407c", text = "#30f060", titleText = "#ffd040", alwaysDark = true),

            // ---- Gel: early-2000s glossy desktops ----
            preset("olive", "Olive", "gel", "#ece9d8", "#ffffff", "#7c9430", "#b4c870", "#6c8428", btnBottom = "#d4ceae", hover = "#e89020", effects = xp),
            preset("silver", "Silver", "gel", "#dcdce8", "#ffffff", "#5860a0", "#e8e8f4", "#8c8cac", btnTop = "#ffffff", btnBottom = "#b4b4cc", hover = "#f0a020", tint = "#7070a0", effects = xp),
            preset("royale", "Royale", "gel", "#e8ecf8", "#ffffff", "#0c5cd8", "#2890ff", "#0038a8", btnBottom = "#c0d0f4", hover = "#ff9c10", effects = xp),
            preset("aqua", "Aqua", "gel", "#e8eef6", "#ffffff", "#0a7cff", "#dfe6ee", "#aab8cc", btnTop = "#eaf6ff", btnBottom = "#58b0ff", tint = "#1060c0", titleText = "#101820", effects = aqua),
            preset("tangerine", "Tangerine", "gel", "#fff0dc", "#ffffff", "#f06000", "#ffa018", "#e05000", btnTop = "#fff4e0", btnBottom = "#ffb850", effects = aqua),
            preset("grape", "Grape", "gel", "#f0e6fa", "#ffffff", "#7a18d0", "#a850f0", "#580ca8", btnTop = "#f8f0ff", btnBottom = "#c898f8", effects = aqua),
            preset("lime", "Lime", "gel", "#eef8d8", "#ffffff", "#4c8c00", "#a0e020", "#4c9400", btnTop = "#f8ffe4", btnBottom = "#b8e860", effects = aqua),
            preset("bubblegum", "Bubblegum", "gel", "#ffe8f4", "#ffffff", "#e0147c", "#ff60b0", "#d00868", btnTop = "#fff0f8", btnBottom = "#ff9ccc", effects = aqua),
            preset("cherry", "Cherry", "gel", "#f8e8e8", "#ffffff", "#c8101c", "#ff4448", "#98000c", btnTop = "#fff2f2", btnBottom = "#f8a0a4", effects = aqua),

            // ---- Glass: late-2000s translucent ----
            preset("sky", "Sky Meadow", "glass", "#dcf4fc", "#ffffff", "#0a8c3c", "#90dcff", "#18a0e8", btnTop = "#f4ffff", btnBottom = "#98e488", tint = "#0878a8", effects = aero),
            preset("ocean", "Deep Ocean", "glass", "#d8ecfc", "#fbfdff", "#0058c8", "#48b0f8", "#0448a0", btnBottom = "#90c8f8", effects = aero),
            preset("emerald", "Emerald", "glass", "#dcf6e8", "#fbfffd", "#007c50", "#60e0a8", "#007850", btnBottom = "#90e8c0", effects = aero),
            preset("ruby", "Ruby", "glass", "#fce4e8", "#fffbfb", "#c00830", "#f86880", "#980424", btnBottom = "#f8a0b0", effects = aero),
            preset("sunset", "Sunset", "glass", "#ffeadc", "#fffdfb", "#d83c00", "#ffc040", "#e83868", btnBottom = "#ffb080", effects = aero),
            preset("violet", "Twilight", "glass", "#eae4fc", "#fdfcff", "#5828c8", "#9080ff", "#401c98", btnBottom = "#b8acf8", effects = aero),
            preset("midnight", "Midnight Glass", "glass", "#10141c", "#04060a", "#0c90ff", "#3c4c64", "#06080c", btnTop = "#3c4a60", btnBottom = "#10161e", hover = "#40d0ff", text = "#eef4ff", effects = aero, alwaysDark = true),
        )
    }

    fun find(id: String?): CustomTheme? = if (id == null || !id.startsWith(PREFIX)) null else all.firstOrNull { it.id == id }
}
