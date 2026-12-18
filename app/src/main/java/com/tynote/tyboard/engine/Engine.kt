package com.tynote.tyboard.engine

import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/** Frequency-ordered word list. Pure Kotlin so it can be unit-tested on the JVM. */
class WordDictionary(rawWords: List<String>) {
    val words: List<String>
    private val rank = HashMap<String, Int>()
    private val sorted: Array<String>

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
    }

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
        fun parse(text: String): WordDictionary = WordDictionary(text.split(Regex("\\s+")))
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

/** Offline word suggestions, auto-correction and next-word prediction. */
class SuggestionEngine(
    val dict: WordDictionary,
    private val bigrams: Map<String, List<String>> = emptyMap()
) {
    /** Words the user taught the keyboard (lower-case word -> count). */
    @Volatile
    var userWords: Map<String, Int> = emptyMap()

    // Session-only memory of word pairs. Never written to disk.
    private val learnedPairs = HashMap<String, HashMap<String, Int>>()

    fun isKnown(word: String): Boolean {
        val w = word.lowercase()
        return dict.contains(w) || userWords.containsKey(w)
    }

    private fun freqScore(word: String): Double {
        val r = dict.rankOf(word)
        if (r >= 0) return -ln(r + 2.0)
        val c = userWords[word.lowercase()] ?: return -9.0
        return 0.5 + min(c, 20) * 0.08
    }

    private fun contextBonus(prev: String?, candidate: String): Double {
        if (prev == null) return 0.0
        val p = prev.lowercase()
        val list = bigrams[p]
        var bonus = 0.0
        if (list != null) {
            val i = list.indexOf(candidate.lowercase())
            if (i >= 0) bonus += 1.5 - i * 0.2
        }
        val l = learnedPairs[p]?.get(candidate.lowercase())
        if (l != null) bonus += min(l, 5) * 0.5
        return bonus
    }

    private class Scored(val word: String, val score: Double, val cost: Float)

    private fun corrections(lower: String, prev: String?, limitCost: Float): List<Scored> {
        val out = ArrayList<Scored>()
        val seen = HashSet<String>()
        fun consider(w: String) {
            if (w == lower || !seen.add(w)) return
            if (abs(w.length - lower.length) > 2) return
            val d = EditDistance.distance(lower, w, limitCost)
            if (d <= limitCost) out.add(Scored(w, freqScore(w) - d * 2.2 + contextBonus(prev, w), d))
        }
        for (w in dict.words) consider(w)
        for ((w, c) in userWords) if (c >= 2) consider(w)
        return out.sortedByDescending { it.score }
    }

    private fun applyCase(typed: String, word: String): String = when {
        typed.length > 1 && typed.all { it.isUpperCase() || !it.isLetter() } && typed.any { it.isLetter() } -> word.uppercase()
        typed.isNotEmpty() && typed[0].isUpperCase() -> word.replaceFirstChar { it.uppercase() }
        else -> word
    }

    /**
     * Up to [max] suggestions for the word being typed. The typed text itself is listed first when it is
     * not a known word, so the user can always keep exactly what they typed.
     */
    fun suggest(typed: String, prev: String?, limit: Int = 3): List<String> {
        if (typed.isEmpty()) return emptyList()
        val lower = typed.lowercase()
        val scored = LinkedHashMap<String, Double>()

        for (w in dict.completions(lower, 40)) {
            scored[w] = freqScore(w) + contextBonus(prev, w) - (w.length - lower.length) * 0.05
        }
        for ((w, c) in userWords) {
            if (c >= 2 && w.startsWith(lower)) scored[w] = max(scored[w] ?: -99.0, freqScore(w) + 0.5)
        }
        val known = isKnown(lower)
        if (!known && lower.length >= 2) {
            val limit = if (lower.length <= 3) 1.1f else 2.1f
            for (c in corrections(lower, prev, limit).take(6)) {
                val s = c.score - 0.3
                scored[c.word] = max(scored[c.word] ?: -99.0, s)
            }
        }
        val ranked = scored.entries.sortedByDescending { it.value }.map { applyCase(typed, it.key) }.toMutableList()
        ranked.remove(typed)
        val result = ArrayList<String>()
        if (!known) result.add(typed)
        for (r in ranked) {
            if (result.size >= limit) break
            if (!result.contains(r)) result.add(r)
        }
        return result
    }

    /** The word that should replace [typed] on space, or null to keep it. */
    fun autocorrection(typed: String, prev: String?): String? {
        val lower = typed.lowercase()
        if (lower.length < 2) return null
        if (lower.any { !it.isLetter() && it != '\'' }) return null
        if (isKnown(lower)) return null
        val limit = if (lower.length <= 3) 1.1f else 2.1f
        val best = corrections(lower, prev, limit).firstOrNull() ?: return null
        if (best.word.length < 2) return null
        if (lower.length <= 3 && dict.rankOf(best.word) > 600) return null
        if (best.cost > 1.8f && lower.length < 5) return null
        return applyCase(typed, best.word)
    }

    fun nextWords(prev1: String?, prev2: String?, limit: Int = 3): List<String> {
        val out = LinkedHashSet<String>()
        val p1 = prev1?.lowercase()
        val p2 = prev2?.lowercase()
        if (p1 != null) {
            learnedPairs[p1]?.entries?.sortedByDescending { it.value }?.forEach { out.add(it.key) }
            if (p2 != null) bigrams["$p2 $p1"]?.let { out.addAll(it) }
            bigrams[p1]?.let { out.addAll(it) }
        }
        if (out.size < limit) {
            for (w in listOf("I", "the", "to", "and", "a")) out.add(w)
        }
        return out.take(limit)
    }

    fun learnPair(prev: String, next: String) {
        val p = prev.lowercase()
        val n = next.lowercase()
        if (p.length < 1 || n.length < 2) return
        if (learnedPairs.size > 2000) learnedPairs.clear()
        val m = learnedPairs.getOrPut(p) { HashMap() }
        m[n] = (m[n] ?: 0) + 1
    }

    fun forgetSession() {
        learnedPairs.clear()
    }

    companion object {
        /** Parses lines of the form "word: next1 next2 next3". */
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
        val candidates = LinkedHashSet<String>(dict.words)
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
