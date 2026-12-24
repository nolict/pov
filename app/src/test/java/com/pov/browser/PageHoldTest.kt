package com.pov.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PageHoldTest {
    @Test
    fun tabsFromOnePageKeepTheOrderTheyWereOpenedIn() {
        // 7 and 8 were opened from 1; 9 from another tab.
        val openers = mapOf(7L to 1L, 8L to 1L, 9L to 2L)
        assertEquals(1, childIndex(listOf(1, 2), openers, 1))
        assertEquals(3, childIndex(listOf(1, 7, 8, 2), openers, 1))
        assertEquals(1, childIndex(listOf(1, 9, 2), openers, 1))
        assertEquals(2, childIndex(listOf(1, 2), openers, 5))
    }

    @Test
    fun decodesDataImages() {
        val (type, bytes) = decodeDataImage("data:image/png;base64,+/8%3D")!!
        assertEquals("image/png", type)
        assertEquals(listOf(0xFB.toByte(), 0xFF.toByte()), bytes.toList())
        assertEquals("<svg a='1+1'/>", String(decodeDataImage("data:image/svg+xml;utf8,%3Csvg a='1+1'/%3E")!!.second))
        assertNull(decodeDataImage("data:text/html,hi"))
        assertNull(decodeDataImage("data:image/png;base64"))
    }

    @Test
    fun onlyLinksThatWorkOutsideThePageCanBeHeld() {
        assertEquals("mailto:a@b.c", holdableLink("mailto:a@b.c"))
        assertNull(holdableLink("JavaScript:void(0)"))
        assertNull(holdableLink(""))
        assertNull(holdableImage("blob:https://example.com/1"))
    }
}
