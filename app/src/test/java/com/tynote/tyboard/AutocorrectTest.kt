package com.tynote.tyboard

import com.tynote.tyboard.engine.SuggestionEngine
import com.tynote.tyboard.engine.WordDictionary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File

/** Exercises the real English assets, so these tests fail if the data or the correction rules regress. */
class AutocorrectTest {
    companion object {
        lateinit var dict: WordDictionary
        lateinit var engine: SuggestionEngine

        @BeforeClass
        @JvmStatic
        fun load() {
            dict = WordDictionary.parse(File("src/main/assets/dict_en.txt").readText())
            engine = SuggestionEngine(dict, SuggestionEngine.parseBigrams(File("src/main/assets/bigrams_en.txt").readText()))
        }
    }

    private fun fresh(): SuggestionEngine = SuggestionEngine(dict, SuggestionEngine.parseBigrams(File("src/main/assets/bigrams_en.txt").readText()))

    // ---- correct words are never touched --------------------------------------------------------------
    @Test
    fun hiNeverBecomesBye() {
        assertNull(engine.autocorrection("hi", null))
        assertNull(engine.autocorrection("hi", "oh"))
        assertNull(engine.autocorrection("Hi", null))
        assertNull(engine.autocorrection("hi", "said", "he"))
    }

    @Test
    fun commonCorrectWordsAreKept() {
        val words = listOf(
            "hi", "bye", "hello", "ok", "okay", "yes", "no", "the", "and", "you", "was", "are", "can", "see", "why", "how", "who",
            "thanks", "please", "sorry", "tomorrow", "because", "definitely", "receive", "weird", "friend", "which", "their", "lol",
            "gonna", "wanna", "don't", "can't", "it's", "cat", "dog", "sun", "run", "fun", "go", "me", "my", "we", "he", "she"
        )
        for (w in words) assertNull("'$w' must not be changed", engine.autocorrection(w, "I"))
    }

    @Test
    fun everyTopThousandWordIsPreserved() {
        for (w in dict.words.take(1000)) {
            if (w.length < 2) continue
            assertNull("'$w' must not be changed", engine.autocorrection(w, "the", "of"))
        }
    }

    @Test
    fun shortWordsAreProtected() {
        for (w in listOf("xq", "zz", "qx", "ab")) assertNull(engine.autocorrection(w, null))
    }

    @Test
    fun namesAbbreviationsAndCodesAreKept() {
        assertNull(engine.autocorrection("Zaman", null))
        assertNull(engine.autocorrection("Tynote", "at"))
        assertNull(engine.autocorrection("NASA", "at"))
        assertNull(engine.autocorrection("iPhone", "my"))
        assertNull(engine.autocorrection("abc123", null))
        assertNull(engine.autocorrection("user_name", null))
    }

    // ---- real typos are fixed ---------------------------------------------------------------------------
    @Test
    fun commonTyposAreFixed() {
        val cases = mapOf(
            "teh" to "the", "recieve" to "receive", "becuase" to "because", "thier" to "their",
            "freind" to "friend", "tomorow" to "tomorrow", "definately" to "definitely", "adn" to "and"
        )
        // "wich" is deliberately absent: "with" and "which" are equally close, so the engine must not guess.
        val bad = cases.filter { (typo, fix) -> engine.autocorrection(typo, null) != fix }
            .map { (typo, fix) -> "$typo->$fix got ${engine.autocorrection(typo, null)}" }
        assertTrue("typos not fixed: $bad", bad.isEmpty())
    }

    @Test
    fun contractionsGetTheirApostrophe() {
        assertEquals("don't", engine.autocorrection("dont", null))
        assertEquals("I'm", engine.autocorrection("im", null))
    }

    @Test
    fun capitalisationIsPreserved() {
        assertEquals("The", engine.autocorrection("Teh", null))
        assertEquals("I", engine.autocorrection("i", null))
        assertEquals("I'll", engine.autocorrection("i'll", null))
    }

    // ---- user preferences -------------------------------------------------------------------------------
    @Test
    fun userDictionaryWordsAreNeverChanged() {
        val e = fresh()
        assertEquals("the", e.autocorrection("teh", null))
        e.userWords = mapOf("teh" to 5)
        assertNull(e.autocorrection("teh", null))
    }

    @Test
    fun restoredWordsAreKept() {
        val e = fresh()
        e.kept = setOf("recieve")
        assertNull(e.autocorrection("recieve", null))
    }

    @Test
    fun acceptedCorrectionsAreRemembered() {
        val e = fresh()
        e.preferred = mapOf("teh" to "ten")
        assertEquals("ten", e.autocorrection("teh", null))
    }

    // ---- suggestion bar ---------------------------------------------------------------------------------
    @Test
    fun barAlwaysHasTypedWordFirstAndUpToThree() {
        for (t in listOf("th", "he", "hel", "teh", "xyzq", "a", "wor")) {
            val s = engine.suggest(t, null)
            assertEquals(t, s[0])
            assertTrue("$t -> $s", s.size in 1..3)
        }
        assertEquals(3, engine.suggest("wor", null).size)
        assertEquals(3, engine.suggest("hel", null).size)
    }

    @Test
    fun typoSuggestionsContainTheFix() {
        assertTrue(engine.suggest("teh", null).contains("the"))
        assertTrue(engine.suggest("recieve", null).contains("receive"))
    }

    @Test
    fun nextWordsAreAlwaysThree() {
        for (p in listOf("i", "thank", "how", "good", "see", "qqqq", null)) {
            assertEquals("$p", 3, engine.nextWords(p, null).size)
        }
        assertEquals("you", engine.nextWords("thank", null)[0])
    }

    @Test
    fun trigramsOutrankBigrams() {
        val e = SuggestionEngine(WordDictionary(listOf("how", "are", "you", "things", "is")), SuggestionEngine.parseBigrams("are: things\nhow are: you"))
        assertEquals("you", e.nextWords("are", "how")[0])
        assertEquals("things", e.nextWords("are", null)[0])
    }

    @Test
    fun sessionLearningImprovesPredictions() {
        val e = fresh()
        repeat(3) { e.learnPair("meeting", "tomorrow", "see") }
        assertEquals("tomorrow", e.nextWords("meeting", null)[0])
        e.forgetSession()
        assertTrue(e.nextWords("meeting", null)[0] != "tomorrow")
    }

    // ---- speed ----------------------------------------------------------------------------------------------
    @Test
    fun suggestionLatencyIsLow() {
        val words = listOf("teh", "recieve", "wierd", "hello", "the", "tomorow", "freind", "wor", "xyzq", "becuase")
        repeat(3) { for (w in words) { engine.suggest(w, "I"); engine.autocorrection(w, "I") } } // warm-up
        val start = System.nanoTime()
        val rounds = 20
        repeat(rounds) { for (w in words) { engine.suggest(w, "I"); engine.autocorrection(w, "I") } }
        val avgMs = (System.nanoTime() - start) / 1e6 / (rounds * words.size)
        println("average suggest+autocorrect: $avgMs ms")
        assertTrue("too slow: $avgMs ms", avgMs < 15.0)
    }

    @Test
    fun dictionaryIsLargeAndClean() {
        assertTrue(dict.words.size > 100_000)
        assertTrue(dict.pool.size in 40_000..60_000)
        assertNotNull(dict.rankOf("hello").takeIf { it >= 0 })
        for (typo in listOf("teh", "recieve", "adn", "thier")) assertEquals("$typo must not be a dictionary word", -1, dict.rankOf(typo))
    }
}
