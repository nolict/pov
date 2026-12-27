package com.pov.browser.adblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockedSiteTest {
    @Test
    fun normalizesDomainAndUrlToRegistrableSite() {
        assertEquals("shopee.co.id", BlockedSiteInput.normalize("shopee.co.id"))
        assertEquals("shopee.co.id", BlockedSiteInput.normalize("https://www.shopee.co.id/cart?x=1"))
        assertEquals("shopee.co.id", BlockedSiteInput.normalize("SHOPEE.CO.ID"))
        assertEquals("shopee.co.id", BlockedSiteInput.normalize("http://shopee.co.id:8080/"))
        assertEquals("example.com", BlockedSiteInput.normalize("sub.example.com"))
        assertEquals("localhost", BlockedSiteInput.normalize("http://localhost:3000/"))
        assertEquals("127.0.0.1", BlockedSiteInput.normalize("127.0.0.1"))
        assertEquals("xn--bcher-kva.example", BlockedSiteInput.normalize("https://bücher.example/"))
    }

    @Test
    fun rejectsInvalidAddressesAndPublicSuffixes() {
        assertNull(BlockedSiteInput.normalize(""))
        assertNull(BlockedSiteInput.normalize("shopee"))
        assertNull(BlockedSiteInput.normalize("https://co.id"))
        assertNull(BlockedSiteInput.normalize("https://com"))
        assertNull(BlockedSiteInput.normalize("ftp://shopee.co.id/"))
        assertNull(BlockedSiteInput.normalize("javascript:alert(1)"))
        assertNull(BlockedSiteInput.normalize("mailto:user@shopee.co.id"))
        assertNull(BlockedSiteInput.normalize("https://bad..example"))
        assertNull(BlockedSiteInput.normalize("https://-bad.example"))
    }

    @Test
    fun blocksRegistrableDomainAndSubdomainsIndependentlyOfAdblockSwitch() {
        val policy = AdblockPolicy(blockedSites = setOf("shopee.co.id"))
        assertTrue(policy.isSiteBlocked("https://shopee.co.id/"))
        assertTrue(policy.isSiteBlocked("https://www.shopee.co.id/cart"))
        assertTrue(policy.isSiteBlocked("http://shopee.co.id:8080/"))
        assertFalse(policy.isSiteBlocked("https://notshopee.co.id/"))
        assertFalse(policy.isSiteBlocked("https://shopee.co.id.evil.example/"))
        assertFalse(policy.isSiteBlocked("pov://home"))
        assertFalse(policy.isSiteBlocked(null))
        val adblockOff = policy.withGlobalEnabled(false).withSiteEnabled("shopee.co.id", false)
        assertTrue(adblockOff.isSiteBlocked("https://www.shopee.co.id/"))
        assertFalse(adblockOff.isFilteringEnabledFor("https://www.shopee.co.id/"))
    }

    @Test
    fun addsAndRemovesBlockedSites() {
        val blocked = AdblockPolicy().withBlockedSite("shopee.co.id")
        assertEquals(setOf("shopee.co.id"), blocked.blockedSites)
        assertTrue(blocked.isSiteBlocked("https://www.shopee.co.id/"))
        assertTrue(blocked.withoutBlockedSite("shopee.co.id").blockedSites.isEmpty())
    }
}
