package com.pov.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchShortcutTest {
    private val youtube = SearchShortcut.BUILT_IN.single()

    @Test
    fun aPrefixWithWordsSearchesTheSite() {
        val (shortcut, query) = SearchShortcut.BUILT_IN.match(" YT  android browser ")!!
        assertEquals("android browser", query)
        assertEquals("https://www.youtube.com/results?search_query=android%20browser", shortcut.searchUrl(query))
        assertEquals("https://www.youtube.com/results?search_query=a%2Bb%26c%20%25s", youtube.searchUrl("a+b&c %s"))
    }

    @Test
    fun otherTextIsAnOrdinarySearch() {
        for (text in listOf("yt", "yt ", "ytx cats", "cats yt", "")) assertNull(text, SearchShortcut.BUILT_IN.match(text))
        assertNull(emptyList<SearchShortcut>().match("yt cats"))
    }

    @Test
    fun aTemplateNeedsAWebAddressWithAPlaceForTheWords() {
        assertEquals("https://example.com/find?q=%s", searchTemplate(" example.com/find?q=%s "))
        assertEquals("http://example.com/%s", searchTemplate("http://example.com/%s"))
        for (bad in listOf("", "example.com", "https://%s.example.com/", "https://%s.example.com/%s", "javascript:alert('%s')", "file:///%s", "https:///%s", "words %s")) {
            assertNull(bad, searchTemplate(bad))
        }
    }

    @Test
    fun theSiteSearchIsTheOnlyRow() {
        val history = listOf(HistoryEntry("https://example.com/yt-cat", "yt cat", 1))
        val index = SuggestionIndex(history, emptyList(), 1)
        val rows = index.match("yt cat", youtube.searchUrl("cat"), null, listOf("cat video"), emptyMap(), youtube to "cat")
        assertEquals(listOf(Suggestion(SuggestionKind.SITE, "cat", youtube.searchUrl("cat"), "YouTube")), rows)
    }
}
