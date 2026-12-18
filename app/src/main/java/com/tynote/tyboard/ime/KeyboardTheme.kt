package com.tynote.tyboard.ime

import android.content.Context
import android.graphics.Typeface
import com.tynote.tyboard.blend
import com.tynote.tyboard.data.K
import com.tynote.tyboard.data.Settings
import com.tynote.tyboard.isSystemDark
import com.tynote.tyboard.onColor

data class KeyboardTheme(
    val id: String,
    val name: String,
    val dark: Boolean,
    val background: Int,
    val key: Int,
    val keyPressed: Int,
    val special: Int,
    val text: Int,
    val hint: Int,
    val accent: Int,
    val onAccent: Int,
    val bubble: Int,
    val strip: Int
)

object Themes {
    data class Preset(val id: String, val name: String, val accent: Int, val amoled: Boolean = false)

    val presets: List<Preset> = listOf(
        Preset("indigo", "Indigo", 0xFF5B5BF5.toInt()),
        Preset("ocean", "Ocean", 0xFF1E88E5.toInt()),
        Preset("teal", "Lagoon", 0xFF00A99D.toInt()),
        Preset("forest", "Forest", 0xFF2E9E5B.toInt()),
        Preset("sunset", "Sunset", 0xFFF4743B.toInt()),
        Preset("rose", "Rose", 0xFFE0457B.toInt()),
        Preset("lavender", "Lavender", 0xFF9B6BE8.toInt()),
        Preset("gold", "Gold", 0xFFE0A100.toInt()),
        Preset("graphite", "Graphite", 0xFF6B7280.toInt()),
        Preset("amoled", "AMOLED Black", 0xFF4DD0E1.toInt(), amoled = true)
    )

    fun presetById(id: String): Preset = presets.firstOrNull { it.id == id } ?: presets[0]

    fun build(p: Preset, dark: Boolean): KeyboardTheme {
        val white = 0xFFFFFFFF.toInt()
        return if (dark || p.amoled) {
            val bg = if (p.amoled) 0xFF000000.toInt() else blend(0xFF0F1014.toInt(), p.accent, 0.10f)
            val key = blend(bg, white, 0.12f)
            KeyboardTheme(
                id = p.id, name = p.name, dark = true,
                background = bg,
                key = key,
                keyPressed = blend(key, p.accent, 0.45f),
                special = blend(bg, white, 0.06f),
                text = 0xFFEDEEF3.toInt(),
                hint = 0xFF9AA0AE.toInt(),
                accent = p.accent,
                onAccent = onColor(p.accent),
                bubble = blend(bg, white, 0.20f),
                strip = blend(bg, 0xFF000000.toInt(), 0.12f)
            )
        } else {
            val bg = blend(white, p.accent, 0.10f)
            KeyboardTheme(
                id = p.id, name = p.name, dark = false,
                background = bg,
                key = white,
                keyPressed = blend(white, p.accent, 0.35f),
                special = blend(bg, p.accent, 0.12f),
                text = 0xFF1B1C22.toInt(),
                hint = 0xFF6B7080.toInt(),
                accent = p.accent,
                onAccent = onColor(p.accent),
                bubble = white,
                strip = blend(white, p.accent, 0.04f)
            )
        }
    }

    /** Resolves the active theme from settings, including light/dark mode and custom colors. */
    fun resolve(context: Context, s: Settings): KeyboardTheme {
        val preset = presetById(s.str(K.THEME, "indigo"))
        val dark = when (s.str(K.MODE)) {
            "light" -> false
            "dark" -> true
            else -> context.isSystemDark()
        }
        var t = build(preset, dark)
        if (s.bool(K.USE_CUSTOM, false)) {
            t = fromColors(
                t, s.int(K.CUSTOM_BG, t.background), s.int(K.CUSTOM_KEY, t.key),
                s.int(K.CUSTOM_TEXT, t.text), s.int(K.CUSTOM_ACCENT, t.accent)
            )
        }
        return t
    }

    /** Derives a full theme from four base colours (used for custom colours and store packs). */
    fun fromColors(base: KeyboardTheme, bg: Int, key: Int, text: Int, accent: Int, dark: Boolean = base.dark): KeyboardTheme =
        base.copy(
            dark = dark,
            background = bg,
            key = key,
            keyPressed = blend(key, accent, 0.45f),
            special = blend(bg, key, 0.5f),
            text = text,
            hint = blend(text, bg, 0.45f),
            accent = accent,
            onAccent = onColor(accent),
            bubble = key,
            strip = blend(bg, 0xFF000000.toInt(), 0.08f)
        )

    fun typeface(id: String): Typeface = when (id) {
        "medium" -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
        "condensed" -> Typeface.create("sans-serif-condensed", Typeface.NORMAL)
        "serif" -> Typeface.SERIF
        "mono" -> Typeface.MONOSPACE
        "casual" -> Typeface.create("casual", Typeface.NORMAL)
        else -> Typeface.SANS_SERIF
    }
}
