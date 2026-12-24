package com.pov.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class BackStepTest {
    private val site = BrowserTab(id = 1, url = "https://a.example")

    private fun step(tab: BrowserTab, vararg others: BrowserTab) = backStep(tab, listOf(tab, *others))

    @Test
    fun backRetracesPageThenHomeThenOpener() {
        val tab = BrowserTab(id = 2, url = "https://b.example", canGoBack = true, openerId = 1, fromHome = true)
        assertEquals(BackStep.PAGE, step(tab, site))
        assertEquals(BackStep.HOME, step(tab.copy(canGoBack = false), site))
        assertEquals(BackStep.OPENER, step(tab.copy(canGoBack = false, fromHome = false), site))
    }

    @Test
    fun backLeavesTheAppWithoutAnOpenOrigin() {
        assertEquals(BackStep.LEAVE, step(BrowserTab(id = 2, url = HOME_PAGE), site))
        assertEquals(BackStep.LEAVE, step(BrowserTab(id = 2, url = HOME_PAGE, openerId = 9), site))
    }
}
