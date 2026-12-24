package com.pov.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageMediaTest {
    @Test
    fun blackBarsAreLeftOut() {
        val wide = centeredVideo(video = 16f / 9, screen = 20f / 9)
        assertEquals(0.8f, wide.width, 0.001f)
        assertEquals(0.1f, wide.left, 0.001f)
        assertEquals(1f, wide.height, 0.001f)
        val upright = centeredVideo(video = 1f, screen = 0.5f)
        assertEquals(0.5f, upright.height, 0.001f)
        assertEquals(0.25f, upright.top, 0.001f)
    }

    @Test
    fun onlyAVideoThatIsOnTheScreenFitsTheSmallWindow() {
        assertTrue(VideoPlace(0f, 0.1f, 1f, 0.3f).shown)
        assertFalse(VideoPlace(0f, -0.2f, 1f, 0.3f).shown)
        assertFalse(VideoPlace(0f, 0.9f, 1f, 0.3f).shown)
        assertFalse(VideoPlace(0f, 0.1f, 0.1f, 0.1f).shown)
    }
}
