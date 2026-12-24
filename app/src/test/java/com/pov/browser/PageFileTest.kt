package com.pov.browser

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageFileTest {
    @Test
    fun onlyTheAskedPageMayWrite() {
        val page = PageFile(File.createTempFile("page", null).apply { deleteOnExit() })
        var current: PageFile? = page
        val done = mutableListOf<String>()
        val bridge = PageFileBridge({ current }) { _, name, _, complete -> done += "$name $complete" }

        assertTrue(bridge.write(page.token, "aGVs"))
        assertTrue(bridge.write(page.token, "bG8="))
        assertFalse(bridge.write("other", "aGVs"))
        assertFalse(bridge.write(page.token, "not base64!"))
        bridge.close("other", "x", "", true)
        bridge.close(page.token, "a.txt", "text/plain", true)
        current = null
        assertFalse(bridge.write(page.token, "aGVs"))
        bridge.close(page.token, "late", "", true)

        assertArrayEquals("hello".toByteArray(), page.file.readBytes())
        assertEquals(listOf("a.txt true"), done)
    }
}
