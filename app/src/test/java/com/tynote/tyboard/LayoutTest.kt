package com.tynote.tyboard

import com.tynote.tyboard.ime.Layouts
import com.tynote.tyboard.ime.Page
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutTest {
    @Test
    fun everyLayoutBuildsEveryPage() {
        for (def in Layouts.builtin) for (page in Page.values()) {
            for (numberRow in listOf(true, false)) {
                val rows = Layouts.rows(def, page, numberRow, null, true)
                assertTrue("${def.id}/$page has rows", rows.isNotEmpty())
                assertTrue(rows.all { it.isNotEmpty() })
            }
        }
    }

    @Test
    fun numpadHasFourRowsOfFourKeys() {
        val rows = Layouts.rows(Layouts.english, Page.NUMPAD, true, null, false)
        assertEquals(4, rows.size)
        assertTrue(rows.all { it.size == 4 })
        val digits = rows.flatten().filter { it.label.length == 1 && it.label[0].isDigit() }.map { it.label }.toSet()
        assertEquals(10, digits.size)
    }

    @Test
    fun layoutLettersAreUniqueAndLettersOnly() {
        for (def in Layouts.builtin) {
            val all = def.letterRows.joinToString("")
            assertTrue(def.id, all.all { it.isLetter() })
            assertEquals(def.id, all.length, all.toSet().size)
        }
    }
}
