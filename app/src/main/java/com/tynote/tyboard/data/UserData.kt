package com.tynote.tyboard.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Personal dictionary: words the user added or the keyboard learned. Encrypted at rest. */
class UserDictionary(context: Context) {
    private val sp = SecureStore.get(context)
    private val words = LinkedHashMap<String, Int>()

    init {
        reload()
    }

    @Synchronized
    fun reload() {
        words.clear()
        val raw = sp.getString(KEY, "") ?: ""
        for (line in raw.split("\n")) {
            if (line.isBlank()) continue
            val parts = line.split("\t")
            val w = parts[0]
            val c = parts.getOrNull(1)?.toIntOrNull() ?: 1
            if (w.isNotEmpty()) words[w] = c
        }
    }

    @Synchronized
    private fun save() {
        val sb = StringBuilder()
        for ((w, c) in words) sb.append(w).append('\t').append(c).append('\n')
        sp.edit().putString(KEY, sb.toString()).apply()
    }

    @Synchronized
    fun all(): List<Pair<String, Int>> = words.entries.map { it.key to it.value }.sortedBy { it.first.lowercase() }

    @Synchronized
    fun contains(word: String): Boolean = words.containsKey(word.lowercase())

    @Synchronized
    fun count(word: String): Int = words[word.lowercase()] ?: 0

    /** Explicitly add a word (from the settings screen). */
    @Synchronized
    fun add(word: String) {
        val w = word.trim().lowercase()
        if (w.isEmpty() || w.any { it.isWhitespace() }) return
        words[w] = (words[w] ?: 0) + 5
        save()
    }

    /** Learned automatically from typing. A word must be seen twice before it is kept. */
    @Synchronized
    fun learn(word: String) {
        val w = word.trim().lowercase()
        if (w.length < 2 || w.length > 30 || w.any { !it.isLetter() && it != '\'' }) return
        words[w] = (words[w] ?: 0) + 1
        if (words.size > MAX_WORDS) {
            val victim = words.entries.minByOrNull { it.value }?.key
            if (victim != null) words.remove(victim)
        }
        save()
    }

    @Synchronized
    fun remove(word: String) {
        words.remove(word.lowercase())
        save()
    }

    @Synchronized
    fun clear() {
        words.clear()
        save()
    }

    /** Words that count as known for correction purposes (seen at least twice, or added by hand). */
    @Synchronized
    fun confirmedWords(): List<Pair<String, Int>> = words.entries.filter { it.value >= 2 }.map { it.key to it.value }

    companion object {
        private const val KEY = "user_dictionary"
        private const val MAX_WORDS = 5000
    }
}

/** Text shortcuts, e.g. "omw" expands to "On my way!". Encrypted at rest. */
/**
 * Remembers which corrections the user accepted (typed -> chosen word), encrypted on this device.
 * A pair must be accepted twice before it is used, so a single slip never teaches the keyboard a bad habit.
 */
class CorrectionStore(context: Context) {
    private val sp = SecureStore.get(context)
    private val counts = LinkedHashMap<String, Int>() // "typed	word" -> count

    init {
        for (line in (sp.getString(KEY, "") ?: "").split("\n")) {
            val p = line.split("\t")
            if (p.size == 3) counts[p[0] + "\t" + p[1]] = p[2].toIntOrNull() ?: 1
        }
    }

    @Synchronized
    fun record(typed: String, word: String) {
        val t = typed.lowercase()
        val w = word.lowercase()
        if (t == w || t.length < 2 || w.length < 2 || t.any { it.isWhitespace() } || w.any { it.isWhitespace() }) return
        val k = t + "\t" + w
        counts[k] = (counts[k] ?: 0) + 1
        if (counts.size > 500) counts.entries.minByOrNull { it.value }?.let { counts.remove(it.key) }
        save()
    }

    @Synchronized
    fun preferred(): Map<String, String> {
        val best = HashMap<String, Pair<String, Int>>()
        for ((k, c) in counts) {
            if (c < 2) continue
            val p = k.split("\t")
            val cur = best[p[0]]
            if (cur == null || c > cur.second) best[p[0]] = p[1] to c
        }
        return best.mapValues { it.value.first }
    }

    @Synchronized
    fun clear() {
        counts.clear()
        save()
    }

    private fun save() {
        sp.edit().putString(KEY, counts.entries.joinToString("\n") { it.key + "\t" + it.value }).apply()
    }

    companion object {
        private const val KEY = "corrections"
    }
}

class ShortcutStore(context: Context) {
    private val sp = SecureStore.get(context)
    private val map = LinkedHashMap<String, String>()

    init {
        reload()
    }

    @Synchronized
    fun reload() {
        map.clear()
        if (!sp.getBoolean(SEEDED, false)) {
            map["omw"] = "On my way!"
            map["brb"] = "Be right back"
            map["(c)"] = "©"
            map["(r)"] = "®"
            map["(tm)"] = "™"
            map["->"] = "→"
            map["<-"] = "←"
            map["1/2"] = "½"
            map["deg"] = "°"
            save()
            sp.edit().putBoolean(SEEDED, true).apply()
            return
        }
        val raw = sp.getString(KEY, "") ?: ""
        for (line in raw.split("\n")) {
            val i = line.indexOf('\t')
            if (i <= 0) continue
            map[line.substring(0, i)] = line.substring(i + 1).replace("\\n", "\n")
        }
    }

    @Synchronized
    private fun save() {
        val sb = StringBuilder()
        for ((k, v) in map) sb.append(k).append('\t').append(v.replace("\n", "\\n")).append('\n')
        sp.edit().putString(KEY, sb.toString()).apply()
    }

    @Synchronized
    fun all(): List<Pair<String, String>> = map.entries.map { it.key to it.value }

    @Synchronized
    fun expansionFor(trigger: String): String? = map[trigger] ?: map[trigger.lowercase()]

    @Synchronized
    fun put(trigger: String, expansion: String) {
        val t = trigger.trim()
        if (t.isEmpty() || t.any { it.isWhitespace() } || expansion.isEmpty()) return
        map[t] = expansion
        save()
    }

    @Synchronized
    fun remove(trigger: String) {
        map.remove(trigger)
        save()
    }

    @Synchronized
    fun clear() {
        map.clear()
        save()
    }

    companion object {
        private const val KEY = "text_shortcuts"
        private const val SEEDED = "text_shortcuts_seeded"
    }
}

data class ClipItem(val id: Long, val text: String, val pinned: Boolean, val time: Long)

/** Clipboard history. Encrypted at rest; sensitive-looking content is never stored. */
class ClipboardStore(private val context: Context) {
    private val sp = SecureStore.get(context)
    private val settings = Settings.get(context)
    private val items = ArrayList<ClipItem>()

    init {
        reload()
    }

    @Synchronized
    fun reload() {
        items.clear()
        try {
            val arr = JSONArray(sp.getString(KEY, "[]") ?: "[]")
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                items.add(ClipItem(o.getLong("id"), o.getString("text"), o.optBoolean("pinned"), o.optLong("time")))
            }
        } catch (e: Exception) {
            items.clear()
        }
        prune(persist = false)
    }

    @Synchronized
    private fun save() {
        val arr = JSONArray()
        for (it in items) {
            arr.put(JSONObject().put("id", it.id).put("text", it.text).put("pinned", it.pinned).put("time", it.time))
        }
        sp.edit().putString(KEY, arr.toString()).apply()
    }

    @Synchronized
    private fun prune(persist: Boolean = true) {
        val expireH = settings.int(K.CLIP_EXPIRE_HOURS)
        val now = System.currentTimeMillis()
        var changed = false
        if (expireH > 0) {
            val cutoff = now - expireH * 3_600_000L
            changed = items.removeAll { !it.pinned && it.time < cutoff } || changed
        }
        val max = settings.int(K.CLIP_MAX)
        val unpinned = items.filter { !it.pinned }
        if (unpinned.size > max) {
            val drop = unpinned.sortedBy { it.time }.take(unpinned.size - max).map { it.id }.toSet()
            changed = items.removeAll { it.id in drop } || changed
        }
        if (changed && persist) save()
    }

    /** All items: pinned first, then newest first. */
    @Synchronized
    fun all(): List<ClipItem> {
        prune()
        return items.sortedWith(compareByDescending<ClipItem> { it.pinned }.thenByDescending { it.time })
    }

    /** Returns true if the text was stored. */
    @Synchronized
    fun addCopied(text: String, flaggedSensitive: Boolean): Boolean {
        if (!settings.bool(K.CLIP_ENABLED) || settings.incognito) return false
        if (text.isBlank() || text.length > 5000) return false
        if (settings.bool(K.CLIP_SKIP_SENSITIVE) && (flaggedSensitive || SensitiveText.looksSensitive(text))) return false
        val existing = items.indexOfFirst { it.text == text }
        if (existing >= 0) {
            val old = items.removeAt(existing)
            items.add(old.copy(time = System.currentTimeMillis()))
        } else {
            items.add(ClipItem(System.nanoTime(), text, false, System.currentTimeMillis()))
        }
        prune(persist = false)
        save()
        return true
    }

    @Synchronized
    fun setPinned(id: Long, pinned: Boolean) {
        val i = items.indexOfFirst { it.id == id }
        if (i >= 0) {
            items[i] = items[i].copy(pinned = pinned)
            save()
        }
    }

    @Synchronized
    fun edit(id: Long, newText: String) {
        val i = items.indexOfFirst { it.id == id }
        if (i >= 0 && newText.isNotBlank()) {
            items[i] = items[i].copy(text = newText)
            save()
        }
    }

    @Synchronized
    fun delete(id: Long) {
        items.removeAll { it.id == id }
        save()
    }

    /** Clears history. Pinned items are kept unless [includePinned]. */
    @Synchronized
    fun clear(includePinned: Boolean = false) {
        if (includePinned) items.clear() else items.removeAll { !it.pinned }
        save()
    }

    companion object {
        private const val KEY = "clipboard_history"
    }
}

/** Heuristics that keep passwords, card numbers and one-time codes out of clipboard history. */
object SensitiveText {
    fun looksSensitive(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return false
        // One-time codes: 4-8 digits
        if (t.length in 4..8 && t.all { it.isDigit() }) return true
        // Card numbers: 13-19 digits (spaces/dashes allowed) passing the Luhn check
        val digits = t.filter { it.isDigit() }
        if (digits.length in 13..19 && t.all { it.isDigit() || it == ' ' || it == '-' } && luhn(digits)) return true
        // Password-like: no spaces, 8-64 chars, mixes lower, upper, digit and a symbol
        if (t.length in 8..64 && t.none { it.isWhitespace() }) {
            val lower = t.any { it.isLowerCase() }
            val upper = t.any { it.isUpperCase() }
            val digit = t.any { it.isDigit() }
            val symbol = t.any { !it.isLetterOrDigit() }
            val isUrlOrEmail = t.contains("://") || (t.contains('@') && t.contains('.'))
            if (!isUrlOrEmail && lower && upper && digit && symbol) return true
        }
        return false
    }

    fun luhn(number: String): Boolean {
        var sum = 0
        var alt = false
        for (i in number.length - 1 downTo 0) {
            var n = number[i] - '0'
            if (alt) {
                n *= 2
                if (n > 9) n -= 9
            }
            sum += n
            alt = !alt
        }
        return sum % 10 == 0
    }
}

/** Recently used and favourite emoji, plus the list of toolbar items. Not sensitive, plain prefs. */
class EmojiStore(private val settings: Settings) {
    fun recents(): List<String> = settings.csv("emoji_recents", "")
    fun favorites(): List<String> = settings.csv("emoji_favorites", "")

    fun addRecent(e: String) {
        if (settings.incognito) return
        settings.pushRecent("emoji_recents", e, 32)
        val counts = freqMap()
        counts[e] = (counts[e] ?: 0) + 1
        // keep the table small: drop the least used when it grows
        val kept = counts.entries.sortedByDescending { it.value }.take(80)
        settings.putStr("emoji_freq", kept.joinToString(",") { it.key + ":" + it.value })
    }

    private fun freqMap(): LinkedHashMap<String, Int> {
        val m = LinkedHashMap<String, Int>()
        for (part in settings.csv("emoji_freq", "")) {
            val i = part.lastIndexOf(':')
            if (i <= 0) continue
            val n = part.substring(i + 1).toIntOrNull() ?: continue
            m[part.substring(0, i)] = n
        }
        return m
    }

    /** Most used emoji, highest count first. */
    fun frequent(limit: Int = 32): List<String> =
        freqMap().entries.sortedByDescending { it.value }.take(limit).map { it.key }

    /** 0 = default yellow, 1..5 = light to dark. */
    var skinTone: Int
        get() = settings.int("emoji_skin", 0).coerceIn(0, 5)
        set(v) = settings.putInt("emoji_skin", v.coerceIn(0, 5))

    fun toggleFavorite(e: String): Boolean {
        val list = favorites().toMutableList()
        val added = if (list.contains(e)) {
            list.remove(e)
            false
        } else {
            list.add(0, e)
            true
        }
        settings.putStr("emoji_favorites", list.joinToString(","))
        return added
    }

    fun clearRecents() {
        settings.remove("emoji_recents")
        settings.remove("emoji_freq")
    }
}
