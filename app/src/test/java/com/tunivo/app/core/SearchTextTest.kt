package com.tunivo.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchTextTest {
    @Test fun stripsDiacriticsAndCase() {
        assertEquals("beyonce", SearchText.normalize("  Beyoncé "))
        assertEquals("sigur ros", SearchText.normalize("Sigur   RÓS"))
    }

    @Test fun tokensAreDistinctAndBounded() {
        assertEquals(listOf("a", "b"), SearchText.tokens("a b a"))
        assertEquals(6, SearchText.tokens("1 2 3 4 5 6 7 8 9").size)
        assertTrue(SearchText.tokens("   ").isEmpty())
    }

    @Test fun keyContainsEveryField() {
        val key = SearchText.keyOf("Café", "Zoë", null, "Pop", "01-cafe.mp3")
        listOf("cafe", "zoe", "pop", "01-cafe.mp3").forEach { assertTrue(it in key) }
    }
}
