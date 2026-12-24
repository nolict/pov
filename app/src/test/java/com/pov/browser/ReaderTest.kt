package com.pov.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderTest {
    private val article = ReaderArticle(
        "https://example.com/a", "<script>x</script>", "A & B", "en\"><script>", false, "<p>Isi</p>", 5_500,
    )

    @Test
    fun textFromTheSiteCannotBecomeMarkup() {
        val html = readerHtml(article, ReaderPalette("#FFFFFF", "#000000", "#777777", "#0000FF"), "A & B <img src=x>")
        assertFalse(html.contains("<script"))
        assertFalse(html.contains("<img src=x>"))
        assertTrue(html.contains("<p>Isi</p>"))
        assertTrue(html.indexOf("Content-Security-Policy") < html.indexOf("<style"))
    }

    @Test
    fun readingTimeDependsOnTheScript() {
        assertEquals(5, readingMinutes(article.copy(language = "id-ID")))
        assertEquals(11, readingMinutes(article.copy(language = "ja")))
        assertEquals(1, readingMinutes(article.copy(textLength = 10)))
    }

    @Test
    fun findsTheLinkInCopiedText() {
        val resolve = { text: String -> if ('.' in text) "https://$text" else SearchEngine.GOOGLE.searchUrl(text) }
        assertEquals("https://a.com/x?y=1", linkIn(" https://a.com/x?y=1\n", resolve))
        assertEquals("http://a.com/b", linkIn("Lihat ini: (http://a.com/b).", resolve))
        assertEquals("https://example.com", linkIn("example.com", resolve))
        assertNull(linkIn("dua kata", resolve))
        assertNull(linkIn("kata", resolve))
        assertNull(linkIn("  ", resolve))
        assertNull(linkIn("javascript:alert(1)", resolve))
    }
}
