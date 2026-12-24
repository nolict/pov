package com.pov.browser

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryTest {
    @Test
    fun daysFollowTheLocalMidnightAndKeepTheOrder() {
        fun visit(url: String, at: String) = HistoryEntry(url, url, Instant.parse(at).toEpochMilli())
        // Midnight in Jakarta is 17:00 UTC.
        val days = historyByDay(
            listOf(visit("c", "2026-12-24T18:00:00Z"), visit("b", "2026-12-24T17:00:00Z"), visit("a", "2026-12-24T16:59:59Z")),
            ZoneId.of("Asia/Jakarta"),
        )
        assertEquals(listOf(LocalDate.of(2026, 12, 25), LocalDate.of(2026, 12, 24)), days.keys.toList())
        assertEquals(listOf("c", "b"), days.values.first().map { it.url })
    }

    @Test
    fun filesWithoutAPictureShowTheirType() {
        assertEquals("GZ", fileLabel("tool-v0.3.0.tar.gz"))
        assertEquals(null, fileLabel("LICENSE"))
        assertEquals(null, fileLabel("notes.something"))
    }

    @Test
    fun addressKeepsThePathWithoutTheUsualParts() {
        assertEquals("example.com", shortUrl("https://www.example.com/"))
        assertEquals("example.com/a?u=http://b", shortUrl("https://example.com/a?u=http://b"))
    }
}
