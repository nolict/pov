package com.pov.browser.extensions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtensionCoreTest {
    @Test
    fun wildcardSchemeMatchesHttpAndHttps() {
        assertTrue(ExtensionPatterns.matches("*://*/*", "https://example.com/page"))
        assertTrue(ExtensionPatterns.matches("*://*/*", "http://example.com/"))
        assertFalse(ExtensionPatterns.matches("*://*/*", "ftp://example.com/"))
    }

    @Test
    fun subdomainWildcardMatchesApexToo() {
        assertTrue(ExtensionPatterns.matches("https://*.example.com/*", "https://example.com/a"))
        assertTrue(ExtensionPatterns.matches("https://*.example.com/*", "https://www.example.com/a"))
        assertFalse(ExtensionPatterns.matches("https://*.example.com/*", "https://badexample.com/a"))
        assertFalse(ExtensionPatterns.matches("https://*.example.com/*", "http://example.com/a"))
    }

    @Test
    fun pathAndQueryFollowMatchPatterns() {
        assertTrue(ExtensionPatterns.matches("https://site.test/app/*", "https://site.test/app/page?q=1"))
        assertFalse(ExtensionPatterns.matches("https://site.test/app/*", "https://site.test/other"))
        assertTrue(ExtensionPatterns.matches("https://site.test/app", "https://site.test/app?q=1"))
        assertTrue(ExtensionPatterns.matches("https://site.test/*", "https://site.test:8443/x"))
    }

    @Test
    fun exclusionBlocksMatchingPage() {
        val script = ExtensionContentScript(
            matches = listOf("*://*/*"),
            excludeMatches = listOf("https://private.test/*"),
            js = listOf("content.js"),
            css = emptyList(),
            runAt = "document_idle",
            allFrames = false,
        )
        assertTrue(ExtensionPatterns.matchesScript(script, "https://public.test/"))
        assertFalse(ExtensionPatterns.matchesScript(script, "https://private.test/x"))
    }

    @Test
    fun crx3SkipsHeaderAndKeepsZip() {
        val zip = byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 3, 4, 5)
        val header = ByteArray(12 + 6)
        "Cr24".toByteArray().copyInto(header, 0)
        writeUInt32(header, 4, 3)
        writeUInt32(header, 8, 6)
        val result = Crx.toZip(header + zip)
        assertEquals(zip.toList(), result.toList())
    }

    @Test
    fun crx2SkipsKeyAndSignature() {
        val zip = byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 3, 4)
        val header = ByteArray(16 + 4 + 2)
        "Cr24".toByteArray().copyInto(header, 0)
        writeUInt32(header, 4, 2)
        writeUInt32(header, 8, 4)
        writeUInt32(header, 12, 2)
        assertEquals(zip.toList(), Crx.toZip(header + zip).toList())
    }

    @Test
    fun plainZipPassesThrough() {
        val zip = byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 3, 4, 5)
        assertEquals(zip.toList(), Crx.toZip(zip).toList())
    }

    @Test(expected = IllegalArgumentException::class)
    fun brokenHeaderIsRejected() {
        Crx.toZip(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12))
    }

    @Test
    fun storeLinksYieldExtensionId() {
        val id = "idieikhccepnagohoobmbpocdbogegij"
        assertEquals(id, ExtensionPatterns.cwsId("https://chromewebstore.google.com/detail/$id?utm_source=item-share-cb"))
        assertEquals(id, ExtensionPatterns.cwsId("https://chromewebstore.google.com/detail/some-slug/$id"))
        assertEquals(id, ExtensionPatterns.cwsId(id))
        assertNull(ExtensionPatterns.cwsId("https://example.com/detail/$id"))
        assertNull(ExtensionPatterns.cwsId("not an id"))
    }

    @Test
    fun generatedIdIsChromeShapedAndStable() {
        val first = ExtensionPatterns.generateId("hello".toByteArray())
        val second = ExtensionPatterns.generateId("hello".toByteArray())
        assertEquals(first, second)
        assertEquals(32, first.length)
        assertTrue(first.all { it in 'a'..'p' })
    }

    private fun writeUInt32(bytes: ByteArray, offset: Int, value: Int) {
        bytes[offset] = (value and 0xff).toByte()
        bytes[offset + 1] = ((value shr 8) and 0xff).toByte()
        bytes[offset + 2] = ((value shr 16) and 0xff).toByte()
        bytes[offset + 3] = ((value shr 24) and 0xff).toByte()
    }
}
