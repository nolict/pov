package com.pov.browser.adblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdblockPolicyTest {
    @Test
    fun globalToggleDefaultsToEnabled() {
        val policy = AdblockPolicy()
        assertTrue(policy.globalEnabled)
        assertTrue(policy.isFilteringEnabledFor("https://example.com/"))
    }

    @Test
    fun siteExceptionDisablesNetworkAndCosmeticForRegistrableDomain() {
        val policy = AdblockPolicy().withSiteEnabled("example.com", false)
        assertTrue(policy.isSiteExcepted("example.com"))
        assertFalse(policy.isFilteringEnabledFor("https://www.example.com/article"))
        assertFalse(policy.isFilteringEnabledFor("http://example.com:8080/"))
        assertTrue(policy.isFilteringEnabledFor("https://other.com/"))
    }

    @Test
    fun exceptionsSurviveGlobalOffButAreIgnored() {
        val policy = AdblockPolicy(globalEnabled = false, siteExceptions = setOf("example.com"))
        assertFalse(policy.isFilteringEnabledFor("https://example.com/"))
        assertFalse(policy.isFilteringEnabledFor("https://other.com/"))
        val enabled = policy.withGlobalEnabled(true)
        assertFalse(enabled.isFilteringEnabledFor("https://example.com/"))
        assertTrue(enabled.isFilteringEnabledFor("https://other.com/"))
        assertTrue("example.com" in enabled.siteExceptions)
    }

    @Test
    fun reenablingSiteRemovesExceptionAndDeleteCleansUp() {
        val policy = AdblockPolicy()
            .withSiteEnabled("example.com", false)
            .withSiteEnabled("other.com", false)
        assertEquals(setOf("example.com", "other.com"), policy.siteExceptions)
        val reenabled = policy.withSiteEnabled("example.com", true)
        assertEquals(setOf("other.com"), reenabled.siteExceptions)
        val cleaned = reenabled.withoutException("other.com")
        assertTrue(cleaned.siteExceptions.isEmpty())
    }

    @Test
    fun nonWebUrlsAreNeverFiltered() {
        val policy = AdblockPolicy()
        assertFalse(policy.isFilteringEnabledFor("pov://home"))
        assertFalse(policy.isFilteringEnabledFor("about:blank"))
        assertFalse(policy.isFilteringEnabledFor(null))
        assertFalse(policy.isSiteExcepted(null))
    }
}
