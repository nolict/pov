package com.pov.browser.external

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalLinkPolicyTest {
    @Test
    fun recognisesAppLinks() {
        for (url in listOf("intent://x#Intent;end", "market://details?id=a", "MARKET://a", "tel:123", "shopeeid://home")) {
            assertTrue(url, ExternalLinkPolicy.isExternal(url))
        }
        for (url in listOf("https://a.test", "http://a.test", "about:blank", "data:text/html,x", "javascript:1", "file:///a", "content://a", "")) {
            assertFalse(url, ExternalLinkPolicy.isExternal(url))
        }
    }

    @Test
    fun onlyAllowedAppsOpenAndOnlyAfterATap() {
        fun decide(allowed: Boolean, tapped: Boolean) = ExternalLinkPolicy.decide(allowed, installed = true, tapped = tapped)
        assertEquals(ExternalLinkDecision.OPEN, decide(allowed = true, tapped = true))
        assertEquals(ExternalLinkDecision.ASK, decide(allowed = true, tapped = false))
        assertEquals(ExternalLinkDecision.ASK, decide(allowed = false, tapped = true))
        assertEquals(ExternalLinkDecision.DROP, decide(allowed = false, tapped = false))
    }

    @Test
    fun missingAppIsIgnored() {
        assertEquals(ExternalLinkDecision.DROP, ExternalLinkPolicy.decide(allowed = true, installed = false, tapped = true))
    }
}
