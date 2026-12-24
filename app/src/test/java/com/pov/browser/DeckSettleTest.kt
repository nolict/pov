package com.pov.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeckSettleTest {
    @Test
    fun slowReleaseSnapsToNearestCard() {
        assertEquals(3, deckSettle(3.4f, 0f, 10).target)
        assertEquals(4, deckSettle(3.6f, 0f, 10).target)
    }

    @Test
    fun flickReachesNextCardAndStrongFlingSkipsCards() {
        assertEquals(4, deckSettle(3.1f, 1f, 10).target)
        assertEquals(2, deckSettle(2.9f, -1f, 10).target)
        assertTrue(deckSettle(3.1f, 15f, 10).target >= 6)
    }

    @Test
    fun staysInsideTheDeck() {
        assertEquals(9, deckSettle(8.5f, 40f, 10).target)
        assertEquals(0, deckSettle(-0.2f, -40f, 10).target)
        assertEquals(0, deckSettle(0f, 5f, 0).target)
    }

    @Test
    fun springKeepsReleaseSpeed() {
        val settle = deckSettle(3f, 15f, 10)
        val omega = kotlin.math.sqrt(settle.stiffness)
        assertEquals(0f, omega * (omega * (settle.target - 3f) - 2 * 15f), 1f)
    }
}
