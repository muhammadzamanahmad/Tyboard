package com.tynote.tyboard.store

import android.content.Context
import android.graphics.Color
import com.tynote.tyboard.data.K
import com.tynote.tyboard.data.Settings
import com.tynote.tyboard.ime.BackgroundImage
import com.tynote.tyboard.ime.LayoutDef
import com.tynote.tyboard.ime.Layouts
import com.tynote.tyboard.net.Http
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * A downloadable style pack. Packs are plain data (JSON): they never contain code, so installing one
 * can only change colours, key shapes, fonts, a background image or add a letter layout.
 */
data class Pack(
    val id: String,
    val name: String,
    val type: String, // "theme" or "layout"
    val author: String,
    val description: String,
    // theme fields
    val dark: Boolean = false,
    val background: Int = 0xFF1F2030.toInt(),
    val key: Int = 0xFF2D2F45.toInt(),
    val text: Int = 0xFFFFFFFF.toInt(),
    val accent: Int = 0xFF5B5BF5.toInt(),
    val keyStyle: String = "raised",
    val corner: Int = 8,
    val border: Boolean = false,
    val font: String = "sans",
    val opacity: Int = 100,
    val imageUrl: String = "",
    // layout fields
    val rows: List<String> = emptyList(),
    val popups: Map<String, String> = emptyMap(),
    val speechLocale: String = "en-US",
    val dictId: String = ""
) {
    val isTheme: Boolean get() = type == "theme"

    fun toJson(): JSONObject {
        val o = JSONObject()
        o.put("id", id).put("name", name).put("type", type).put("author", author).put("description", description)
        if (isTheme) {
            o.put("dark", dark)
            o.put("colors", JSONObject().put("background", hex(background)).put("key", hex(key)).put("text", hex(text)).put("accent", hex(accent)))
            o.put("keyStyle", keyStyle).put("corner", corner).put("border", border).put("font", font).put("opacity", opacity)
            if (imageUrl.isNotEmpty()) o.put("image", imageUrl)
        } else {
            o.put("rows", JSONArray(rows))
            val p = JSONObject()
            for ((k, v) in popups) p.put(k, v)
            o.put("popups", p).put("speechLocale", speechLocale).put("dictionary", dictId)
        }
        return o
    }

    companion object {
        fun hex(c: Int): String = String.format("#%06X", c and 0xFFFFFF)

        private val idRegex = Regex("^[a-z0-9_-]{1,40}$")
        private val styles = setOf("raised", "flat", "outlined")
        private val fonts = setOf("sans", "medium", "condensed", "serif", "mono", "casual")

        private fun color(o: JSONObject, key: String): Int {
            val s = o.getString(key)
            return Color.parseColor(s) or 0xFF000000.toInt()
        }

        /** Validates and parses one pack. Throws [IllegalArgumentException] with a readable reason. */
        fun parse(o: JSONObject): Pack {
            val id = o.optString("id")
            require(idRegex.matches(id)) { "Pack id must be lowercase letters, digits, - or _" }
            val name = o.optString("name").trim().take(40)
            require(name.isNotEmpty()) { "Pack has no name" }
            val author = o.optString("author", "Unknown").take(40)
            val desc = o.optString("description", "").take(200)
            return when (o.optString("type")) {
                "theme" -> {
                    val c = o.getJSONObject("colors")
                    val style = o.optString("keyStyle", "raised")
                    val font = o.optString("font", "sans")
                    val image = o.optString("image", "")
                    require(image.isEmpty() || image.startsWith("https://")) { "Background images must use https" }
                    Pack(
                        id, name, "theme", author, desc,
                        dark = o.optBoolean("dark", false),
                        background = color(c, "background"), key = color(c, "key"), text = color(c, "text"), accent = color(c, "accent"),
                        keyStyle = if (style in styles) style else "raised",
                        corner = o.optInt("corner", 8).coerceIn(0, 20),
                        border = o.optBoolean("border", false),
                        font = if (font in fonts) font else "sans",
                        opacity = o.optInt("opacity", 100).coerceIn(30, 100),
                        imageUrl = image
                    )
                }
                "layout" -> {
                    val arr = o.getJSONArray("rows")
                    require(arr.length() == 3) { "A layout needs exactly 3 letter rows" }
                    val rows = (0 until 3).map { arr.getString(it).lowercase() }
                    require(rows[0].length in 5..10 && rows[1].length in 5..10 && rows[2].length in 3..9) { "Row lengths are out of range" }
                    require(rows.all { r -> r.all { it.isLetter() } }) { "Layout rows may contain letters only" }
                    val pops = HashMap<String, String>()
                    o.optJSONObject("popups")?.let { po ->
                        for (k in po.keys()) if (k.length == 1) pops[k] = po.getString(k).take(12)
                    }
                    Pack(
                        id, name, "layout", author, desc,
                        rows = rows, popups = pops,
                        speechLocale = o.optString("speechLocale", "en-US"),
                        dictId = o.optString("dictionary", "").takeIf { it in setOf("en", "es", "de") } ?: ""
                    )
                }
                else -> throw IllegalArgumentException("Unknown pack type")
            }
        }
    }
}

/** Installed packs live in the app's private storage (files/packs). */
object PackStore {
    private fun dir(context: Context) = File(context.filesDir, "packs").also { it.mkdirs() }

    @Volatile
    private var loaded: List<Pack> = emptyList()

    fun installed(): List<Pack> = loaded

    fun isInstalled(id: String): Boolean = loaded.any { it.id == id }

    /** Reads installed packs from disk and registers installed layouts with [Layouts]. */
    @Synchronized
    fun load(context: Context) {
        val list = ArrayList<Pack>()
        dir(context).listFiles { f -> f.extension == "json" }?.sortedBy { it.name }?.forEach { f ->
            try {
                list.add(Pack.parse(JSONObject(f.readText())))
            } catch (e: Exception) {
                // ignore corrupt or invalid files
            }
        }
        loaded = list
        Layouts.custom = list.filter { !it.isTheme }.map {
            LayoutDef("pack-${it.id}", it.name, it.speechLocale, it.rows, it.popups, it.dictId)
        }
    }

    /** Blocking: downloads the optional image, then stores the pack. Run on a background thread. */
    fun install(context: Context, pack: Pack) {
        if (pack.isTheme && pack.imageUrl.isNotEmpty()) {
            val bytes = Http.bytes(pack.imageUrl, 20000)
            require(bytes.size <= 3 * 1024 * 1024) { "Background image is too large" }
            File(dir(context), pack.id + ".img").writeBytes(bytes)
        }
        File(dir(context), pack.id + ".json").writeText(pack.toJson().toString())
        load(context)
        Settings.get(context).pushRecent(K.STORE_RECENT, pack.id, 8)
    }

    fun uninstall(context: Context, pack: Pack) {
        File(dir(context), pack.id + ".json").delete()
        File(dir(context), pack.id + ".img").delete()
        val s = Settings.get(context)
        if (!pack.isTheme) {
            val layoutId = "pack-${pack.id}"
            val ids = s.csv(K.ENABLED_LANGS, "en").filter { it != layoutId }
            s.putStr(K.ENABLED_LANGS, (if (ids.isEmpty()) listOf("en") else ids).joinToString(","))
            if (s.str(K.CURRENT_LANG, "en") == layoutId) s.putStr(K.CURRENT_LANG, "en")
        }
        if (s.str(K.APPLIED_PACK, "") == pack.id) s.remove(K.APPLIED_PACK)
        load(context)
    }

    /** Applies an installed theme pack by writing its values into the normal appearance settings. */
    fun apply(context: Context, pack: Pack) {
        require(pack.isTheme) { "Not a theme" }
        val s = Settings.get(context)
        s.putInt(K.CUSTOM_BG, pack.background)
        s.putInt(K.CUSTOM_KEY, pack.key)
        s.putInt(K.CUSTOM_TEXT, pack.text)
        s.putInt(K.CUSTOM_ACCENT, pack.accent)
        s.putStr(K.KEY_STYLE, pack.keyStyle)
        s.putInt(K.KEY_CORNER, pack.corner)
        s.putBool(K.KEY_BORDER, pack.border)
        s.putStr(K.FONT, pack.font)
        s.putInt(K.KEY_OPACITY, pack.opacity)
        s.putStr(K.MODE, if (pack.dark) "dark" else "light")
        val img = File(dir(context), pack.id + ".img")
        if (img.exists()) {
            img.copyTo(BackgroundImage.file(context), overwrite = true)
            s.putBool(K.BG_IMAGE, true)
        } else {
            BackgroundImage.delete(context)
            s.putBool(K.BG_IMAGE, false)
        }
        s.putInt(K.BG_VERSION, s.int(K.BG_VERSION, 0) + 1)
        s.putStr(K.APPLIED_PACK, pack.id)
        s.putBool(K.USE_CUSTOM, true)
    }

    /** Enables an installed layout so it shows up in the keyboard's language switcher. */
    fun enableLayout(context: Context, pack: Pack) {
        val s = Settings.get(context)
        val id = "pack-${pack.id}"
        val ids = s.csv(K.ENABLED_LANGS, "en").toMutableList()
        if (!ids.contains(id)) ids.add(id)
        s.putStr(K.ENABLED_LANGS, ids.joinToString(","))
    }

    /** Blocking: fetches a store index (a JSON array of packs, or {"packs":[...]}). */
    fun fetchIndex(url: String): List<Pack> {
        require(url.startsWith("https://")) { "Store address must start with https://" }
        val raw = Http.get(url, 12000)
        val arr = if (raw.trimStart().startsWith("[")) JSONArray(raw) else JSONObject(raw).getJSONArray("packs")
        val out = ArrayList<Pack>()
        for (i in 0 until arr.length()) {
            try {
                out.add(Pack.parse(arr.getJSONObject(i)))
            } catch (e: Exception) {
                // skip invalid entries
            }
        }
        return out
    }

    /** Blocking: downloads one pack file from a URL. */
    fun fetchOne(url: String): Pack {
        require(url.startsWith("https://")) { "Address must start with https://" }
        return Pack.parse(JSONObject(Http.get(url, 12000)))
    }
}
