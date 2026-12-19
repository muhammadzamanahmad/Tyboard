package com.tynote.tyboard.ime

object Codes {
    const val NONE = 0
    const val SHIFT = -1
    const val SYMBOLS = -2
    const val LETTERS = -3
    const val SYMBOLS2 = -4
    const val DELETE = -5
    const val LANGUAGE = -6
    const val EMOJI = -7
    const val NUMPAD = -8
    const val ENTER = 10
    const val SPACE = 32
}

/**
 * One key. For character keys [label] is the lowercase character it types (shift upper-cases it);
 * special keys use [code] with a negative value from [Codes].
 */
data class Key(
    val label: String,
    val code: Int,
    val weight: Float = 1f,
    val popups: List<String> = emptyList(),
    val special: Boolean = false,
    val hint: String? = null,
    /** Fully rounded (pill) shape, used for the mode and action keys. */
    val pill: Boolean = false
) {
    val isChar: Boolean get() = code > 0 && code != Codes.ENTER && code != Codes.SPACE
    val isLetter: Boolean get() = isChar && label.length == 1 && label[0].isLetter()
}

enum class Page { LETTERS, SYMBOLS, SYMBOLS2, NUMPAD }

/** A language layout: rows of lowercase letters plus long-press alternates. */
class LayoutDef(
    val id: String,
    val name: String,
    val speechLocale: String,
    val letterRows: List<String>,
    val popups: Map<String, String>,
    /** Which dictionary asset (dict_<dictId>.txt) powers suggestions for this layout; "" means none ships. */
    val dictId: String = id
)

object Layouts {
    private val digitHints = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")

    val english = LayoutDef(
        id = "en", name = "English", speechLocale = "en-US",
        letterRows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm"),
        popups = mapOf(
            "a" to "àáâäæãåā", "e" to "èéêëēėę", "i" to "ìíîïīį", "o" to "òóôöõøœō", "u" to "ùúûüū",
            "c" to "çćč", "n" to "ñń", "s" to "ßśš", "y" to "ýÿ", "z" to "žźż", "l" to "ł", "d" to "đ"
        )
    )

    val spanish = LayoutDef(
        id = "es", name = "Español", speechLocale = "es-ES",
        letterRows = listOf("qwertyuiop", "asdfghjklñ", "zxcvbnm"),
        popups = mapOf(
            "a" to "áàâäãå", "e" to "éèêë", "i" to "íìîï", "o" to "óòôöõ", "u" to "úùûü", "n" to "ñ", "c" to "ç"
        )
    )

    val german = LayoutDef(
        id = "de", name = "Deutsch", speechLocale = "de-DE",
        letterRows = listOf("qwertzuiop", "asdfghjkl", "yxcvbnm"),
        popups = mapOf(
            "a" to "äàáâã", "o" to "öòóôõ", "u" to "üùúû", "s" to "ßśš", "e" to "éèêë", "i" to "íìîï"
        )
    )

    /** Alternative English arrangement; shares the English dictionary. */
    val colemak = LayoutDef(
        id = "colemak", name = "English (Colemak)", speechLocale = "en-US",
        letterRows = listOf("qwfpgjluy", "arstdhneio", "zxcvbkm"),
        popups = english.popups,
        dictId = "en"
    )

    /** French AZERTY. Typing only: no French word list ships yet, so there are no suggestions. */
    val french = LayoutDef(
        id = "fr", name = "Français (AZERTY)", speechLocale = "fr-FR",
        letterRows = listOf("azertyuiop", "qsdfghjklm", "wxcvbn"),
        popups = mapOf(
            "a" to "àâæáä", "e" to "éèêëę", "i" to "îïíì", "o" to "ôœöó", "u" to "ùûüú", "c" to "ç", "y" to "ÿ"
        ),
        dictId = ""
    )

    val builtin: List<LayoutDef> = listOf(english, spanish, german, french, colemak)

    /** Layouts installed from the theme store; filled in by PackStore. */
    @Volatile
    var custom: List<LayoutDef> = emptyList()

    val all: List<LayoutDef> get() = builtin + custom

    fun byId(id: String): LayoutDef = all.firstOrNull { it.id == id } ?: english

    private val topSymbolPopups = mapOf(
        "." to listOf("…", ",", "?", "!", "'", "\"", ":", ";", "-", "@"),
        "," to listOf("'", ";", ":", "!", "?", "\"")
    )

    /**
     * Build the key rows for a page.
     * @param numberRow add a dedicated digit row on the letters page
     * @param enterLabel label for the enter key, or null for the default arrow
     * @param multiLang show the language-switch key
     */
    fun rows(def: LayoutDef, page: Page, numberRow: Boolean, enterLabel: String?, multiLang: Boolean): List<List<Key>> {
        val out = ArrayList<List<Key>>()
        val enter = Key(enterLabel ?: "↵", Codes.ENTER, 1.5f, special = true, pill = true)
        val del = Key("⌫", Codes.DELETE, 1.5f, special = true)

        when (page) {
            Page.LETTERS -> {
                if (numberRow) {
                    out.add(digitHints.map { Key(it, it[0].code) })
                }
                val r1 = def.letterRows[0].mapIndexed { i, c -> letter(def, c, if (numberRow) null else digitHints[i]) }
                out.add(r1)
                val r2 = ArrayList<Key>()
                r2.add(Key("", Codes.NONE, 0.5f))
                for (c in def.letterRows[1]) r2.add(letter(def, c, null))
                // keep row visually centred when the row has 10 keys (e.g. ñ)
                if (def.letterRows[1].length >= 10) r2.removeAt(0) else r2.add(Key("", Codes.NONE, 0.5f))
                out.add(r2)
                val r3 = ArrayList<Key>()
                r3.add(Key("⇧", Codes.SHIFT, 1.5f, special = true))
                for (c in def.letterRows[2]) r3.add(letter(def, c, null))
                r3.add(del)
                out.add(r3)
                out.add(bottomRow(Codes.SYMBOLS, "?123", multiLang, enter))
            }
            Page.SYMBOLS -> {
                out.add(digitHints.map { Key(it, it[0].code) })
                out.add("@#\$_&-+()/".map { Key(it.toString(), it.code) })
                val r3 = ArrayList<Key>()
                r3.add(Key("=\\<", Codes.SYMBOLS2, 1.5f, special = true))
                for (c in "*\"':;!?") r3.add(Key(c.toString(), c.code))
                r3.add(del)
                out.add(r3)
                out.add(bottomRow(Codes.LETTERS, "ABC", multiLang, enter, numpad = true))
            }
            Page.NUMPAD -> {
                val e = enter.copy(weight = 1f)
                out.add(listOf(Key("1", '1'.code), Key("2", '2'.code), Key("3", '3'.code), Key("⌫", Codes.DELETE, 1f, special = true)))
                out.add(
                    listOf(
                        Key("4", '4'.code), Key("5", '5'.code), Key("6", '6'.code),
                        Key("-", '-'.code, popups = listOf("+", "*", "#", "/", "(", ")", "=", "%"))
                    )
                )
                out.add(listOf(Key("7", '7'.code), Key("8", '8'.code), Key("9", '9'.code), e))
                out.add(
                    listOf(
                        Key("ABC", Codes.LETTERS, 1f, special = true), Key(",", ','.code), Key("0", '0'.code, popups = listOf("+")),
                        Key(".", '.'.code)
                    )
                )
            }
            Page.SYMBOLS2 -> {
                out.add("~`|•√π÷×¶∆".map { Key(it.toString(), it.code) })
                out.add("£¢€¥^°={}\\".map { Key(it.toString(), it.code) })
                val r3 = ArrayList<Key>()
                r3.add(Key("?123", Codes.SYMBOLS, 1.5f, special = true))
                for (c in "%©®™✓[]") r3.add(Key(c.toString(), c.code))
                r3.add(del)
                out.add(r3)
                out.add(bottomRow(Codes.LETTERS, "ABC", multiLang, enter, numpad = true))
            }
        }
        return out
    }

    private fun letter(def: LayoutDef, c: Char, hint: String?): Key {
        val pop = def.popups[c.toString()]?.map { it.toString() } ?: emptyList()
        val withDigit = if (hint != null) listOf(hint) + pop else pop
        return Key(c.toString(), c.code, popups = withDigit, hint = hint)
    }

    private fun bottomRow(modeCode: Int, modeLabel: String, multiLang: Boolean, enter: Key, numpad: Boolean = false): List<Key> {
        val row = ArrayList<Key>()
        row.add(Key(modeLabel, modeCode, 1.5f, special = true, pill = true))
        row.add(Key(",", ','.code, 1f, popups = topSymbolPopups[","] ?: emptyList(), special = true))
        row.add(Key("😀", Codes.EMOJI, 1f, special = true))
        if (numpad) row.add(Key("123", Codes.NUMPAD, 1f, special = true))
        if (multiLang) row.add(Key("🌐", Codes.LANGUAGE, 1f, special = true))
        row.add(Key(" ", Codes.SPACE, (if (multiLang) 3.2f else 4.2f) - (if (numpad) 1f else 0f)))
        row.add(Key(".", '.'.code, 1f, popups = topSymbolPopups["."] ?: emptyList(), special = true))
        row.add(enter)
        return row
    }
}
