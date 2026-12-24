package com.pov.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SuggestionsTest {
    private val now = 1_000L * 86_400_000L

    private fun visit(url: String, title: String, visits: Int = 1, daysAgo: Int = 0) =
        HistoryEntry(url, title, now - daysAgo * 86_400_000L, visits)

    private val index = SuggestionIndex(
        listOf(
            visit("https://www.google.com/", "Google", 9),
            visit("https://translate.google.com/", "Google Translate", 3),
            visit("https://www.google.com/search?q=speedtest&sca=1", "speedtest - Google Search", 2),
            visit("https://www.google.com/search?q=Speedtest&sca=2", "speedtest - Google Search", 1, daysAgo = 1),
            visit("https://github.com/rust-lang/rust", "rust-lang/rust: Empowering everyone", 5),
            visit("https://news.example.org/golang", "Go news", 40, daysAgo = 200),
        ),
        listOf(Bookmark("https://gitlab.com/", "GitLab")),
        now,
    )

    private fun rows(typed: String, google: List<String> = emptyList(), tabs: Map<String, Long> = emptyMap()) =
        index.match(typed, if ('.' in typed) "https://$typed" else SearchEngine.GOOGLE.searchUrl(typed), index.completionFor(typed), google, tabs)

    @Test
    fun completesTheSiteVisitedMost() {
        assertEquals("google.com", index.completionFor("goo")?.detail)
        assertEquals("https://www.google.com/", index.completionFor("goo")?.url)
        assertEquals("www.google.com", index.completionFor("www.g")?.detail)
        // The site is known, though its first page was never opened.
        assertEquals("https://github.com/", index.completionFor("gith")?.url)
        assertNull(index.completionFor("google translate"))
        assertNull(index.completionFor("github.com/r"))
        assertNull(index.completionFor("zzz"))
    }

    @Test
    fun firstRowIsWhatGoOpens() {
        assertEquals("https://www.google.com/", rows("goo").first().url)
        assertEquals(Suggestion(SuggestionKind.SEARCH, "speed", SearchEngine.GOOGLE.searchUrl("speed")), rows("speed").first())
        assertEquals(SuggestionKind.PAGE, rows("unknown.dev").first().kind)
    }

    @Test
    fun mixesHistoryAndGoogleWithoutDuplicates() {
        val google = listOf("google", "google translate", "google maps") + List(10) { "google $it" }
        val rows = rows("google", google)
        assertEquals(8, rows.size)
        assertEquals("google", rows[1].text)
        assertEquals(1, rows.count { it.kind == SuggestionKind.SEARCH && it.text == "google" })
        assertTrue(rows.any { it.detail == "translate.google.com" })
        assertTrue(rows.any { it.text == "google maps" })
    }

    @Test
    fun sameSearchIsOneRowAndGoesCompletely() {
        val past = rows("speed").filter { it.historyUrls.isNotEmpty() }
        assertEquals(listOf("speedtest"), past.map { it.text })
        assertEquals(2, past.single().historyUrls.size)
    }

    @Test
    fun everyWordHasToMatch() {
        assertTrue(rows("rust github").any { it.detail == "github.com/rust-lang/rust" })
        assertFalse(rows("rust gitlab").any { it.kind == SuggestionKind.PAGE })
    }

    @Test
    fun openPagesPointToTheirTab() {
        val rows = rows("translate", tabs = mapOf("translate.google.com" to 7L))
        assertEquals(7L, rows.first { it.detail == "translate.google.com" && it.historyUrls.isNotEmpty() && it.tabId != null }.tabId)
    }

    @Test
    fun startShowsSitesAndLatestSearchesButNotTheCurrentPage() {
        val rows = index.start("https://www.google.com", emptyMap())
        assertTrue(rows.size <= 6)
        assertFalse(rows.any { it.detail == "google.com" })
        assertEquals(listOf("google.com", "github.com/rust-lang/rust"), index.start("", emptyMap()).take(2).map { it.detail })
        assertEquals("speedtest", rows.last().text)
    }

    @Test
    fun readsSearchWords() {
        assertEquals("a b&c", SearchEngine.queryOf("https://www.google.co.id/search?hl=id&q=a+b%26c#top"))
        assertEquals("a b&c", SearchEngine.queryOf(SearchEngine.GOOGLE.searchUrl("a b&c")))
        assertNull(SearchEngine.queryOf("https://www.google.com/maps?q=x"))
        assertNull(SearchEngine.queryOf("https://evil.com/https://www.google.com/search?q=x"))
    }

    @Test
    fun addressesStayPrivate() {
        assertTrue(maySuggest("cuaca bandung"))
        assertFalse(maySuggest("https://bank.example/reset?token=1"))
        assertFalse(maySuggest("bank.example/reset"))
        assertFalse(maySuggest(" "))
        assertFalse(maySuggest("x".repeat(101)))
    }
}
