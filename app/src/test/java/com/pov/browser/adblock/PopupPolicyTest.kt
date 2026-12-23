package com.pov.browser.adblock

import org.junit.Assert.assertEquals
import org.junit.Test

class PopupPolicyTest {
    private val page = "https://short.example/abc"

    private fun decide(url: String, link: String? = null, filtered: Boolean = false) =
        PopupPolicy.decide(url, page, link, filtered)

    @Test
    fun tappedLinkOpens() {
        assertEquals(PopupDecision.OPEN, decide("https://other.test/", link = "https://other.test"))
    }

    @Test
    fun sameSiteWindowOpens() {
        assertEquals(PopupDecision.OPEN, decide("https://www.short.example/help"))
    }

    @Test
    fun scriptPopupToAnotherSiteAsks() {
        assertEquals(PopupDecision.ASK, decide("https://random-ad.test/x"))
        assertEquals(PopupDecision.ASK, decide("https://random-ad.test/x", link = "https://short.example/next"))
    }

    @Test
    fun filteredPopupIsBlockedEvenFromALink() {
        assertEquals(PopupDecision.BLOCK, decide("https://ads.test/", link = "https://ads.test/", filtered = true))
    }
}
