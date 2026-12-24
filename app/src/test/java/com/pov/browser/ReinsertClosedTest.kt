package com.pov.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class ReinsertClosedTest {
    private val original = listOf("a", "b", "c", "d", "e")

    private fun closeThenUndo(vararg order: String) {
        val tabs = original.toMutableList()
        val closed = order.map { name -> IndexedValue(tabs.indexOf(name), name).also { tabs.remove(name) } }
        reinsertClosed(tabs, closed)
        assertEquals(original, tabs)
    }

    @Test
    fun restoresOrderAfterClosingOneByOne() {
        closeThenUndo("b")
        closeThenUndo("b", "c", "a")
        closeThenUndo("e", "a", "d")
    }

    @Test
    fun restoresOrderAfterClosingAll() {
        closeThenUndo("e", "d", "c", "b", "a")
        // "c" is pinned and stays.
        closeThenUndo("a", "e", "d", "b")
    }

    @Test
    fun toleratesTabsThatDisappeared() {
        val tabs = mutableListOf("a")
        reinsertClosed(tabs, listOf(IndexedValue(4, "e")))
        assertEquals(listOf("a", "e"), tabs)
    }
}
