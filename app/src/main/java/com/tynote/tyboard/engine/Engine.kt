package com.tynote.tyboard.engine

import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/** Frequency-ordered word list. Pure Kotlin so it can be unit-tested on the JVM. */
class WordDictionary(rawWords: List<String>, poolSizeHint: Int = -1) {
    val words: List<String>
    private val rank = HashMap<String, Int>()
    private val sorted: Array<String>

    /** The most frequent words: the only ones proposed as corrections. Later words are only recognised as valid. */
    val pool: List<String>
    private val byFirst = HashMap<Char, ArrayList<String>>()
    private val bySuffix = HashMap<String, ArrayList<String>>()

    init {
        val seen = LinkedHashSet<String>()
        for (w in rawWords) {
            val lw = w.trim().lowercase()
            if (lw.isEmpty() || lw.any { it.isDigit() }) continue
            seen.add(lw)
        }
        words = seen.toList()
        for ((i, w) in words.withIndex()) rank[w] = i
        sorted = words.sorted().toTypedArray()
        pool = if (poolSizeHint in 1 until words.size) words.subList(0, poolSizeHint) else words
        for (w in pool) {
            byFirst.getOrPut(w[0]) { ArrayList() }.add(w)
            if (w.length > 1) bySuffix.getOrPut(w.substring(1)) { ArrayList() }.add(w)
        }
    }

    /** Pool words starting with [c], most frequent first. */
    fun startingWith(c: Char): List<String> = byFirst[c] ?: emptyList()

    /** Pool words equal to [tail] with any single first letter (catches a wrong first key). */
    fun withTail(tail: String): List<String> = bySuffix[tail] ?: emptyList()

    fun contains(word: String): Boolean = rank.containsKey(word.lowercase())

    /** Frequency rank (0 = most common) or -1 if unknown. */
    fun rankOf(word: String): Int = rank[word.lowercase()] ?: -1

    /** Words starting with [prefix], most frequent first. */
    fun completions(prefix: String, limit: Int): List<String> {
        val p = prefix.lowercase()
        if (p.isEmpty()) return emptyList()
        var lo = 0
        var hi = sorted.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (sorted[mid] < p) lo = mid + 1 else hi = mid
        }
        val out = ArrayList<String>()
        var i = lo
        while (i < sorted.size && sorted[i].startsWith(p)) {
            out.add(sorted[i])
            i++
        }
        out.sortBy { rank[it] ?: Int.MAX_VALUE }
        return if (out.size > limit) out.subList(0, limit) else out
    }

    companion object {
        fun parse(text: String): WordDictionary {
            var body = text
            var pool = -1
            if (body.startsWith("#pool=")) {
                val nl = body.indexOf('\n')
                pool = body.substring(6, if (nl < 0) body.length else nl).trim().toIntOrNull() ?: -1
                body = if (nl < 0) "" else body.substring(nl + 1)
            }
            return WordDictionary(body.split(Regex("\\s+")), pool)
        }
    }
}

/** Keyboard-aware edit distance: adjacent-key substitutions and accent changes are cheap. */
object EditDistance {
    private val positions: Map<Char, Pair<Float, Float>> = run {
        val rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        val offsets = listOf(0f, 0.25f, 0.75f)
        val m = HashMap<Char, Pair<Float, Float>>()
        for ((r, row) in rows.withIndex()) for ((i, c) in row.withIndex()) m[c] = Pair(i + offsets[r], r.toFloat())
        m
    }

    private fun fold(c: Char): Char {
        if (c.code < 128) return c
        val n = Normalizer.normalize(c.toString(), Normalizer.Form.NFD)
        return if (n.isNotEmpty()) n[0] else c
    }

    private fun adjacent(a: Char, b: Char): Boolean {
        val pa = positions[a] ?: return false
        val pb = positions[b] ?: return false
        return hypot(pa.first - pb.first, pa.second - pb.second) < 1.6f
    }

    private fun subCost(a: Char, b: Char): Float = when {
        a == b -> 0f
        fold(a) == fold(b) -> 0.3f
        adjacent(fold(a), fold(b)) -> 0.7f
        else -> 1f
    }

    /** Optimal-string-alignment distance. Returns a value > [maxCost] once the bound is exceeded. */
    fun distance(a: String, b: String, maxCost: Float): Float {
        if (abs(a.length - b.length) > maxCost + 0.01f) return maxCost + 1f
        val n = a.length
        val m = b.length
        var prev2 = FloatArray(m + 1)
        var prev = FloatArray(m + 1) { it.toFloat() }
        var cur = FloatArray(m + 1)
        for (i in 1..n) {
            cur[0] = i.toFloat()
            var rowMin = cur[0]
            for (j in 1..m) {
                var v = min(
                    min(prev[j] + 1f, cur[j - 1] + 1f),
                    prev[j - 1] + subCost(a[i - 1], b[j - 1])
                )
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                    v = min(v, prev2[j - 2] + 0.8f)
                }
                cur[j] = v
                if (v < rowMin) rowMin = v
            }
            if (rowMin > maxCost) return maxCost + 1f
            val t = prev2
            prev2 = prev
            prev = cur
            cur = t
        }
        return prev[m]
    }
}

/** What the keyboard should do with a finished word. */
data class Correction(val word: String, val cost: Float)

/**
 * Offline word suggestions, conservative auto-correction and next-word prediction.
 *
 * Design rules (they exist because aggressive correction is worse than none):
 *  - a word that is in the dictionary, the user's dictionary or was explicitly kept by the user is never changed;
 *  - names (capitalised mid-sentence), ALL-CAPS, anything with digits or symbols is never changed;
 *  - words of one or two letters are never changed; three-letter words only for a clear transposition / adjacent-key slip;
 *  - a correction needs a clear winner: if two candidates are about equally good the word is left alone;
 *  - if the typed text is the start of real words (the user is mid-word) only a one-edit fix is allowed.
 */
class SuggestionEngine(
    val dict: WordDictionary,
    private val bigrams: Map<String, List<String>> = emptyMap(),
    /** Dictionaries smaller than this are too incomplete to judge spelling, so auto-correction is off. */
    private val minWordsForAutocorrect: Int = 20000
) {
    /** Words the user taught the keyboard (lower-case word -> count). */
    @Volatile
    var userWords: Map<String, Int> = emptyMap()

    /** Corrections the user accepted before: typed (lower-case) -> chosen word. */
    @Volatile
    var preferred: Map<String, String> = emptyMap()

    /** Typed words the user restored after an automatic correction: never correct these again. */
    @Volatile
    var kept: Set<String> = emptySet()

    // Session-only memory of word sequences. Never written to disk.
    private val learnedPairs = HashMap<String, HashMap<String, Int>>()
    private val learnedTriples = HashMap<String, HashMap<String, Int>>()

    val autocorrectAvailable: Boolean get() = dict.words.size >= minWordsForAutocorrect

    /** "dont" -> "don't", "im" -> "i'm": contractions typed without the apostrophe that are not words themselves. */
    private val apostropheFix: Map<String, String> by lazy {
        val m = HashMap<String, String>()
        for (w in dict.pool) if (w.contains('\'')) {
            val bare = w.replace("'", "")
            if (bare.length >= 2 && !dict.contains(bare)) m.putIfAbsent(bare, w)
        }
        m
    }

    fun isKnown(word: String): Boolean {
        val w = word.lowercase()
        return dict.contains(w) || userWords.containsKey(w) || kept.contains(w)
    }

    private fun freqScore(word: String): Double {
        val r = dict.rankOf(word)
        if (r >= 0) return -ln(r + 2.0)
        val c = userWords[word.lowercase()] ?: return -12.0
        return -3.0 + min(c, 20) * 0.15
    }

    private fun contextBonus(prev: String?, prev2: String?, candidate: String): Double {
        val c = candidate.lowercase()
        var bonus = 0.0
        if (prev != null) {
            val p = prev.lowercase()
            val i = bigrams[p]?.indexOf(c) ?: -1
            if (i >= 0) bonus += 1.6 - min(i, 5) * 0.2
            learnedPairs[p]?.get(c)?.let { bonus += min(it, 5) * 0.4 }
            if (prev2 != null) {
                val key = prev2.lowercase() + " " + p
                val j = bigrams[key]?.indexOf(c) ?: -1
                if (j >= 0) bonus += 1.2 - min(j, 4) * 0.2
                learnedTriples[key]?.get(c)?.let { bonus += min(it, 4) * 0.5 }
            }
        }
        return bonus
    }

    private class Scored(val word: String, val score: Double, val cost: Float)

    private fun transpositions(lower: String): List<String> {
        val out = ArrayList<String>()
        for (i in 0 until lower.length - 1) {
            if (lower[i] == lower[i + 1]) continue
            val c = lower.toCharArray()
            val t = c[i]; c[i] = c[i + 1]; c[i + 1] = t
            out.add(String(c))
        }
        return out
    }

    private fun maxCost(len: Int): Float = when {
        len <= 3 -> 1.0f
        len <= 5 -> 1.5f
        len <= 7 -> 1.9f
        else -> 2.1f
    }

    /** Candidate corrections for [lower], best first. Only dictionary pool words and confirmed user words are proposed. */
    private fun corrections(lower: String, prev: String?, prev2: String?): List<Scored> {
        val limit = maxCost(lower.length)
        val seen = HashSet<String>()
        val out = ArrayList<Scored>()
        fun consider(w: String) {
            if (w == lower || !seen.add(w)) return
            if (abs(w.length - lower.length) > 2) return
            val d = EditDistance.distance(lower, w, limit)
            if (d > limit) return
            // a different first letter is only plausible for an adjacent key or a transposition
            var penalty = 0.0
            if (w[0] != lower[0] && d > 0.9f) penalty = 1.0
            out.add(Scored(w, freqScore(w) - d * 2.4 - penalty + contextBonus(prev, prev2, w), d))
        }
        for (w in dict.startingWith(lower[0])) consider(w)
        if (lower.length > 1) {
            for (w in dict.withTail(lower.substring(1))) consider(w)
            for (t in transpositions(lower)) if (dict.contains(t)) consider(t)
        }
        for ((w, c) in userWords) if (c >= 2 && w.isNotEmpty() && w[0] == lower[0]) consider(w)
        return out.sortedByDescending { it.score }
    }

    private fun applyCase(typed: String, word: String): String = when {
        typed.length > 1 && typed.all { it.isUpperCase() || !it.isLetter() } && typed.any { it.isLetter() } -> word.uppercase()
        typed.isNotEmpty() && typed[0].isUpperCase() -> word.replaceFirstChar { it.uppercase() }
        else -> word
    }

    /**
     * Up to [limit] suggestions for the word being typed, typed text first. Always returns at least the typed text,
     * so the bar is never empty even when the dictionary is still loading or nothing matches.
     */
    fun suggest(typed: String, prev: String?, prev2: String? = null, limit: Int = 3): List<String> {
        if (typed.isEmpty()) return emptyList()
        val lower = typed.lowercase()
        val scored = LinkedHashMap<String, Double>()

        for (w in dict.completions(lower, 60)) {
            if (w == lower) continue
            scored[w] = freqScore(w) + contextBonus(prev, prev2, w) - (w.length - lower.length) * 0.04
        }
        for ((w, c) in userWords) {
            if (c >= 2 && w.startsWith(lower) && w != lower) scored[w] = max(scored[w] ?: -99.0, freqScore(w) + 0.6)
        }
        if (!isKnown(lower) && lower.length >= 2) {
            for (c in corrections(lower, prev, prev2).take(8)) {
                scored[c.word] = max(scored[c.word] ?: -99.0, c.score - 0.2)
            }
        }
        preferred[lower]?.let { scored[it] = 50.0 }

        val result = ArrayList<String>(limit)
        result.add(typed)
        for (r in scored.entries.sortedByDescending { it.value }) {
            if (result.size >= limit) break
            val w = applyCase(typed, r.key)
            if (!result.contains(w)) result.add(w)
        }
        return result
    }

    /** The word that should replace [typed] when the user presses space, or null to keep it. */
    fun autocorrection(typed: String, prev: String?, prev2: String? = null): String? = decide(typed, prev, prev2)?.word

    fun decide(typed: String, prev: String?, prev2: String? = null): Correction? {
        if (typed.isEmpty()) return null
        val lower = typed.lowercase()

        // "i" and its contractions are always capitalised; that is a capitalisation fix, not a spelling change.
        if (lower == "i" && typed != "I") return Correction("I", 0f)
        if (lower.startsWith("i'") && typed[0] == 'i' && dict.contains(lower)) return Correction("I" + typed.substring(1), 0f)

        if (!autocorrectAvailable) return null
        if (!kept.contains(lower) && !userWords.containsKey(lower)) {
            apostropheFix[lower]?.let { fixed ->
                val out = if (fixed.startsWith("i'")) "I" + fixed.substring(1) else applyCase(typed, fixed)
                return Correction(out, 1f)
            }
        }
        if (lower.length < 3) return null
        if (typed.any { it.isDigit() } || lower.any { !it.isLetter() && it != '\'' }) return null
        if (typed.drop(1).any { it.isUpperCase() }) return null                        // ALLCAPS, camelCase, abbreviations
        if (typed[0].isUpperCase() && prev != null) return null                        // probably a name mid-sentence
        if (isKnown(lower)) return null

        // A correction the user accepted before wins.
        preferred[lower]?.let { if (it != lower) return Correction(applyCase(typed, it), 0f) }

        val cands = corrections(lower, prev, prev2)
        val best = cands.firstOrNull() ?: return null
        val second = cands.getOrNull(1)

        val len = lower.length
        val isPrefixOfRealWord = len >= 4 && dict.completions(lower, 1).isNotEmpty()
        if (typed[0].isUpperCase() && best.cost > 0.85f) return null                   // unknown capitalised word: likely a name
        if (isPrefixOfRealWord && best.cost > 1.05f) return null                       // mid-word: don't rewrite it
        if (len == 3) {
            if (best.cost > 0.85f) return null
            if (dict.rankOf(best.word) !in 0..5000) return null
        }
        if (len == 4 && best.cost > 1.05f) return null
        if (len in 5..6 && best.cost > 1.5f) return null
        if (best.word[0] != lower[0] && best.cost > 0.85f) return null
        if (dict.rankOf(best.word) > 30000 && best.cost > 0.85f) return null

        // Need a clear winner.
        if (second != null) {
            val margin = best.score - second.score
            if (margin < 0.9 && second.cost <= best.cost + 0.2f) return null
        }
        return Correction(applyCase(typed, best.word), best.cost)
    }

    /** Up to [limit] likely next words; always full so the bar is never blank. */
    fun nextWords(prev1: String?, prev2: String?, limit: Int = 3): List<String> {
        val out = LinkedHashSet<String>()
        val p1 = prev1?.lowercase()
        val p2 = prev2?.lowercase()
        if (p1 != null) {
            if (p2 != null) {
                val key = "$p2 $p1"
                learnedTriples[key]?.entries?.sortedByDescending { it.value }?.forEach { out.add(it.key) }
                bigrams[key]?.let { out.addAll(it) }
            }
            learnedPairs[p1]?.entries?.sortedByDescending { it.value }?.forEach { out.add(it.key) }
            bigrams[p1]?.let { out.addAll(it) }
        }
        for (w in listOf("I", "the", "to", "and", "a", "you")) {
            if (out.size >= limit) break
            out.add(w)
        }
        return out.take(limit)
    }

    fun learnPair(prev: String, next: String, prev2: String? = null) {
        val p = prev.lowercase()
        val n = next.lowercase()
        if (p.isEmpty() || n.length < 2) return
        if (learnedPairs.size > 2000) learnedPairs.clear()
        if (learnedTriples.size > 3000) learnedTriples.clear()
        val m = learnedPairs.getOrPut(p) { HashMap() }
        m[n] = (m[n] ?: 0) + 1
        if (prev2 != null) {
            val t = learnedTriples.getOrPut(prev2.lowercase() + " " + p) { HashMap() }
            t[n] = (t[n] ?: 0) + 1
        }
    }

    fun forgetSession() {
        learnedPairs.clear()
        learnedTriples.clear()
    }

    companion object {
        /** Parses lines of the form "word: next1 next2 next3" or "word1 word2: next1 next2". */
        fun parseBigrams(text: String): Map<String, List<String>> {
            val map = LinkedHashMap<String, MutableList<String>>()
            for (line in text.lines()) {
                val i = line.indexOf(':')
                if (i <= 0) continue
                val key = line.substring(0, i).trim().lowercase()
                val vals = line.substring(i + 1).trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
                if (vals.isEmpty()) continue
                val list = map.getOrPut(key) { ArrayList() }
                for (v in vals) if (!list.contains(v)) list.add(v)
            }
            return map
        }
    }
}

data class Pt(val x: Float, val y: Float)

/** Offline swipe-typing decoder: matches a finger trace against the ideal path of each dictionary word. */
class SwipeDecoder(private val dict: WordDictionary) {

    private fun length(p: List<Pt>): Float {
        var l = 0f
        for (i in 1 until p.size) l += hypot(p[i].x - p[i - 1].x, p[i].y - p[i - 1].y)
        return l
    }

    private fun resample(p: List<Pt>, n: Int): List<Pt> {
        val total = length(p)
        if (p.size < 2 || total <= 0f) return List(n) { p.first() }
        val step = total / (n - 1)
        val out = ArrayList<Pt>(n)
        out.add(p[0])
        var walked = 0f
        var prev = p[0]
        var i = 1
        while (i < p.size && out.size < n) {
            val cur = p[i]
            val seg = hypot(cur.x - prev.x, cur.y - prev.y)
            if (seg > 0f && walked + seg >= step) {
                val t = (step - walked) / seg
                val np = Pt(prev.x + (cur.x - prev.x) * t, prev.y + (cur.y - prev.y) * t)
                out.add(np)
                prev = np
                walked = 0f
            } else {
                walked += seg
                prev = cur
                i++
            }
        }
        while (out.size < n) out.add(p.last())
        return out
    }

    /**
     * @param trace finger path in view pixels
     * @param centers centre of each letter key in the same coordinate system
     * @param keyWidth width of a letter key in pixels
     */
    fun decode(trace: List<Pt>, centers: Map<Char, Pt>, keyWidth: Float, extraWords: Collection<String> = emptyList(), max: Int = 4): List<String> {
        if (trace.size < 3 || centers.isEmpty()) return emptyList()
        val traceLen = length(trace)
        if (traceLen < keyWidth * 1.3f) return emptyList()
        val n = 28
        val user = resample(trace, n)
        val first = trace.first()
        val last = trace.last()
        val maxEnd = keyWidth * 1.7f

        val results = ArrayList<Pair<String, Float>>()
        val candidates = LinkedHashSet<String>(dict.pool)
        candidates.addAll(extraWords)
        for (w in candidates) {
            if (w.length < 2 || w.length > 16) continue
            val fc = centers[w.first()] ?: continue
            val lc = centers[w.last()] ?: continue
            if (hypot(fc.x - first.x, fc.y - first.y) > maxEnd) continue
            if (hypot(lc.x - last.x, lc.y - last.y) > maxEnd) continue
            val pts = ArrayList<Pt>(w.length)
            var ok = true
            for (c in w) {
                val k = centers[c]
                if (k == null) {
                    ok = false
                    break
                }
                if (pts.isEmpty() || pts.last() != k) pts.add(k)
            }
            if (!ok || pts.size < 2) continue
            val wl = length(pts)
            if (wl < 1f) continue
            val ratio = traceLen / wl
            if (ratio < 0.45f || ratio > 2.2f) continue
            val wp = resample(pts, n)
            var sum = 0f
            for (i in 0 until n) sum += hypot(user[i].x - wp[i].x, user[i].y - wp[i].y)
            val mean = sum / n / keyWidth
            val r = dict.rankOf(w)
            val freqPenalty = if (r >= 0) 0.1f * ln(r + 2f) else 0.9f
            val cost = mean + freqPenalty + abs(ln(ratio)) * 0.5f
            results.add(w to cost)
        }
        results.sortBy { it.second }
        return results.take(max).map { it.first }
    }
}
