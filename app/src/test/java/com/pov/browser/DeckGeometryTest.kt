package com.pov.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeckGeometryTest {
    private fun geometry(width: Float, height: Float) =
        DeckGeometry.of(width, height, bandTop = 120f, bandBottom = height - 200f, statusHeight = 0f, density = 2.75f)

    @Test
    fun cardsStandSideBySideWithBothNeighboursInSight() {
        for (g in listOf(geometry(1080f, 2306f), geometry(2306f, 1000f))) {
            assertTrue(g.leading(0f) + g.cardWidth < g.leading(1f))
            assertTrue(g.leading(-1f) + g.cardWidth > 0f)
            assertTrue(g.leading(1f) < g.width)
            assertEquals(g.width / 2f, g.leading(0f) + g.cardWidth / 2f, 0.5f)
        }
    }
}
