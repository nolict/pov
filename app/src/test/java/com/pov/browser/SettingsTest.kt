package com.pov.browser

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsTest {
    // Answers like the Rust core: addresses stay, words become a Google search.
    private val core = { text: String ->
        if (text.startsWith("https://")) text else if ('.' in text) "https://$text" else SearchEngine.GOOGLE.searchUrl(text)
    }

    @Test
    fun wordsGoToTheChosenEngineAndAddressesStay() {
        assertEquals("https://duckduckgo.com/?q=a+b", SearchEngine.DUCKDUCKGO.address(" a b ", core))
        assertEquals("https://example.com", SearchEngine.DUCKDUCKGO.address("example.com", core))
        val typedResults = "https://www.google.com/search?q=x"
        assertEquals(typedResults, SearchEngine.BRAVE.address(typedResults, core))
    }

    @Test
    fun recognizesTheResultsOfEveryEngine() {
        for (engine in SearchEngine.entries) {
            assertEquals(engine.name, "a b&c", SearchEngine.queryOf(engine.searchUrl("a b&c")))
        }
        assertNull(SearchEngine.queryOf("https://duckduckgo.com/about?q=x"))
    }

    @Test
    fun everyBundledComponentIsListed() {
        val licenses = listOf("adblock", "reader").flatMap { parseLicenses(File("src/main/assets/$it/NOTICE.md").readText()) }
        assertEquals(11, licenses.size)
        assertTrue(licenses.all { it.component.isNotEmpty() && it.source.startsWith("https://") && it.license.isNotEmpty() })
    }
}
