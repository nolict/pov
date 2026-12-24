package com.pov.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DominantColorTest {
    private val dark = 0xFF0F0F0F.toInt()
    private val red = 0xFFFF0000.toInt()

    @Test
    fun ignoresSmallElementsOnTheEdge() {
        assertEquals(dark, dominantColor(IntArray(20) { if (it < 5) red else dark }))
    }

    @Test
    fun rejectsGradientsAndEvenSplits() {
        assertNull(dominantColor(IntArray(20) { 0xFF000000.toInt() or it * 12 }))
        assertNull(dominantColor(IntArray(20) { if (it < 10) red else dark }))
        assertNull(dominantColor(IntArray(0)))
    }
}
