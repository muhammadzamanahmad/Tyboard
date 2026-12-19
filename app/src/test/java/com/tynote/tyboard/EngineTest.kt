package com.tynote.tyboard

import com.tynote.tyboard.data.SensitiveText
import com.tynote.tyboard.engine.EditDistance
import com.tynote.tyboard.engine.Pt
import com.tynote.tyboard.engine.SuggestionEngine
import com.tynote.tyboard.engine.SwipeDecoder
import com.tynote.tyboard.engine.WordDictionary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineTest {
    private val dict = WordDictionary(
        listOf("the", "be", "to", "of", "and", "hello", "help", "world", "receive", "because", "don't", "going", "that", "this")
    )
    private val engine = SuggestionEngine(dict, SuggestionEngine.parseBigrams("how: are do to\nthank: you"), minWordsForAutocorrect = 0)

    @Test
    fun completionsAreFrequencyOrdered() {
        assertEquals(listOf("hello", "help"), dict.completions("hel", 5))
    }

    @Test
    fun editDistanceBasics() {
        assertEquals(0f, EditDistance.distance("the", "the", 2f), 0.001f)
        assertTrue(EditDistance.distance("teh", "the", 2f) < 1f)
        assertTrue(EditDistance.distance("cat", "elephant", 2f) > 2f)
    }

    @Test
    fun autocorrectFixesTypos() {
        assertEquals("the", engine.autocorrection("teh", null))
        assertEquals("receive", engine.autocorrection("recieve", null))
        assertEquals("Hello", engine.autocorrection("Hellp", null))
    }

    @Test
    fun autocorrectLeavesKnownWordsAlone() {
        assertNull(engine.autocorrection("hello", null))
    }

    @Test
    fun suggestKeepsTypedWordFirstWhenUnknown() {
        val s = engine.suggest("helo", null)
        assertEquals("helo", s[0])
        assertTrue(s.contains("hello"))
    }

    @Test
    fun nextWordUsesBigrams() {
        assertEquals("you", engine.nextWords("thank", null)[0])
        assertEquals("are", engine.nextWords("how", null)[0])
    }

    @Test
    fun userWordsAreKnown() {
        engine.userWords = mapOf("tynote" to 3)
        assertTrue(engine.isKnown("Tynote"))
        assertNull(engine.autocorrection("tynote", null))
    }

    @Test
    fun swipeDecodesSimpleWord() {
        // Build a QWERTY grid with 40px keys.
        val rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        val offsets = listOf(0f, 20f, 60f)
        val centers = HashMap<Char, Pt>()
        for ((r, row) in rows.withIndex()) for ((i, c) in row.withIndex()) {
            centers[c] = Pt(offsets[r] + i * 40f + 20f, r * 50f + 25f)
        }
        // Trace that follows h-e-l-l-o with a little noise.
        val trace = ArrayList<Pt>()
        val word = "helo"
        for (i in 0 until word.length - 1) {
            val a = centers[word[i]]!!
            val b = centers[word[i + 1]]!!
            for (s in 0..10) {
                trace.add(Pt(a.x + (b.x - a.x) * s / 10f + 2f, a.y + (b.y - a.y) * s / 10f - 2f))
            }
        }
        val decoder = SwipeDecoder(dict)
        val out = decoder.decode(trace, centers, 40f)
        assertTrue(out.isNotEmpty())
        assertEquals("hello", out[0])
    }

    @Test
    fun sensitiveTextIsDetected() {
        assertTrue(SensitiveText.looksSensitive("482913"))
        assertTrue(SensitiveText.looksSensitive("4111 1111 1111 1111"))
        assertTrue(SensitiveText.looksSensitive("Tr0ub4dor&3xyz"))
        assertFalse(SensitiveText.looksSensitive("See you at the meeting tomorrow"))
        assertFalse(SensitiveText.looksSensitive("https://example.com/path?q=1"))
        assertNotNull(engine)
    }
}
