package com.pov.browser.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HttpRulesTest {
    private val old = "Mon, 01 Dec 2025 10:00:00 GMT"
    private val now = "Tue, 02 Dec 2025 10:00:00 GMT"

    private fun name(url: String, disposition: String? = null, type: String? = null) =
        HttpRules.fileName(url, disposition, type) { mapOf("application/zip" to "zip", "application/pdf" to "pdf")[it] }

    @Test fun fileNameKeepsEveryDot() {
        val file = "tatadot-v0.3.0-x86_64-unknown-linux-gnu.tar.gz"
        assertEquals(file, name("https://cdn.example/60749923?sp=r", "attachment; filename=$file", "application/octet-stream"))
        assertEquals(file, name("https://example.com/v0.3.0/$file?x=1#y", null, "application/octet-stream"))
    }

    @Test fun fileNameFromTheHeader() {
        assertEquals("a; b.zip", name("https://e.com/x", "attachment; filename=\"a; b.zip\"; size=1"))
        assertEquals("a\"b.zip", name("https://e.com/x", "attachment; filename=\"a\\\"b.zip\""))
        assertEquals("né w+.zip", name("https://e.com/x", "attachment; filename=\"new.zip\"; filename*=UTF-8''n%C3%A9%20w+.zip"))
        assertEquals("100%.zip", name("https://e.com/x", "attachment; filename=100%.zip"))
        assertEquals("x.zip", name("https://e.com/x.zip", "attachment"))
    }

    @Test fun fileNameGetsAMissingExtension() {
        assertEquals("tool-v0.3.0.zip", name("https://e.com/tool-v0.3.0", null, "application/zip; charset=binary"))
        assertEquals("get.pdf", name("https://e.com/get.php?id=1", null, "application/pdf"))
        assertEquals("LICENSE", name("https://e.com/LICENSE", null, "application/octet-stream"))
        assertEquals("download.pdf", name("https://e.com", null, "application/pdf"))
    }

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
