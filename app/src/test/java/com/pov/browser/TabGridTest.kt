package com.pov.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class TabGridTest {
    @Test
    fun scrollsOnlyNearTheEdgesAndNeverFasterThanFull() {
        assertEquals(0f, edgeScroll(500f, bottom = 1000f, zone = 100f), 0f)
        assertEquals(-0.5f, edgeScroll(50f, bottom = 1000f, zone = 100f), 0f)
        assertEquals(0.5f, edgeScroll(950f, bottom = 1000f, zone = 100f), 0f)
        assertEquals(-1f, edgeScroll(-300f, bottom = 1000f, zone = 100f), 0f)
        assertEquals(1f, edgeScroll(1400f, bottom = 1000f, zone = 100f), 0f)
    }
}
