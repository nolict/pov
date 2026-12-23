package com.pov.browser.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HttpRulesTest {
    private val old = "Mon, 01 Dec 2025 10:00:00 GMT"
    private val now = "Tue, 02 Dec 2025 10:00:00 GMT"

    @Test fun contentRange() {
        assertEquals(ContentRange(5, 9, 100), HttpRules.parseContentRange("bytes 5-9/100"))
        assertNull(HttpRules.parseContentRange("bytes 5-9/*"))
        assertNull(HttpRules.parseContentRange(null))
    }

    @Test fun onlyStrongValidators() {
        assertEquals("\"a\"", HttpRules.strongValidator("\"a\"", null, null))
        assertNull(HttpRules.strongValidator("W/\"a\"", old, now))
        assertEquals(old, HttpRules.strongValidator(null, old, now))
        assertNull(HttpRules.strongValidator(null, now, now))
        assertNull(HttpRules.strongValidator(null, null, now))
    }

    @Test fun retryAfter() {
        assertEquals(3000L, HttpRules.retryAfterMs("3"))
        assertEquals(120_000L, HttpRules.retryAfterMs("9000"))
        assertNull(HttpRules.retryAfterMs("soon"))
    }

    @Test fun refererHidesPathFromOtherSites() {
        assertEquals("https://a.test/x?y=1", HttpRules.referer("https://a.test/x?y=1#z", "https://a.test/f"))
        assertEquals("https://a.test/", HttpRules.referer("https://a.test/x?y=1", "https://b.test/f"))
        assertNull(HttpRules.referer("https://a.test/x", "http://a.test/f"))
        assertNull(HttpRules.referer("pov://home", "https://a.test/f"))
    }
}
