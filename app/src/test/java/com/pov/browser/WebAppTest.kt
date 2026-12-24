package com.pov.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebAppTest {
    private val page = "https://example.com/app/home?x=1"
    private val manifest = "https://cdn.example.net/m/site.webmanifest"

    @Test
    fun scopeIsOneSiteAndPath() {
        assertTrue(inScope("https://example.com/app/a?b=|#c", "https://example.com/app/"))
        assertFalse(inScope("https://example.com/other", "https://example.com/app/"))
        assertFalse(inScope("https://example.com.evil.net/app/", "https://example.com/app/"))
        assertFalse(inScope("https://example.com@evil.net/app/", "https://example.com/app/"))
        assertFalse(inScope("http://example.com/app/", "https://example.com/app/"))
        assertTrue(inScope("https://example.com", "https://example.com/"))
        assertFalse(inScope("pov://home", "https://example.com/"))
    }

    @Test
    fun addressesOfOtherSitesAreIgnored() {
        val own = "https://example.com/app/site.webmanifest"
        assertEquals("https://example.com/app/start?pwa" to "https://example.com/app/", appAddresses(page, own, "start?pwa", null))
        assertEquals("https://example.com/app/s" to "https://example.com/", appAddresses(page, own, "/app/s", "/"))
        // A scope without the start address would show the bar at once.
        assertEquals("https://example.com/app/s" to "https://example.com/app/", appAddresses(page, own, "s", "/other/"))
        assertEquals(page to "https://example.com/app/", appAddresses(page, manifest, "https://evil.net/", "https://evil.net/"))
        assertEquals("https://example.com" to "https://example.com/", appAddresses("https://example.com", own, null, null))
    }

    @Test
    fun picksAnIconThatIsSharpButNotHuge() {
        fun best(vararg icons: ManifestIcon) = bestIcon(icons.toList())?.url
        val small = ManifestIcon("48", 48, false)
        val medium = ManifestIcon("192", 192, false)
        val large = ManifestIcon("512", 512, false)
        assertEquals("192", best(small, large, medium))
        assertEquals("mask", best(medium, ManifestIcon("mask", 512, true)))
        assertEquals("48", best(small))
        assertEquals(null, best())
    }
}
