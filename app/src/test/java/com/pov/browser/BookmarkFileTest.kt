package com.pov.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class BookmarkFileTest {
    @Test
    fun whatIsExportedCanBeImported() {
        val bookmarks = listOf(
            Bookmark("https://example.com/?a=1&b=\"2\"", "Tom & \"Jerry\" <3 &amp;", 1_766_600_000_000),
            Bookmark("http://example.org/", "日本語"),
        )
        assertEquals(bookmarks, parseBookmarks(bookmarksHtml(bookmarks)))
    }

    @Test
    fun readsTheFilesOfOtherBrowsers() {
        val icon = "data:image/png;base64," + "A".repeat(200_000)
        val html = """
            <DL><p><DT><H3 ADD_DATE="1">Folder</H3><DL><p>
            <DT><A HREF="https://a.example/x>y" ADD_DATE="1700000000" ICON="$icon">It&#39;s &#x41;</A>
            <dt><a add_date='x' href='https://b.example/'><b>Bold</b></a>
            <DT><A HREF="https://a.example/x>y">Again</A>
            <DT><A HREF="https://c.example/" ADD_DATE="99999999999999999"></A>
            <DT><A HREF="javascript:alert(1)">Script</A>
            <DT><A HREF="place:sort=8">Recent</A>
        """
        assertEquals(
            listOf(
                Bookmark("https://a.example/x>y", "It's A", 1_700_000_000_000),
                Bookmark("https://b.example/", "Bold"),
                Bookmark("https://c.example/", "https://c.example/"),
            ),
            parseBookmarks(html),
        )
        assertEquals(emptyList<Bookmark>(), parseBookmarks("not a bookmark file <a"))
    }
}
