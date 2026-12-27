package com.pov.browser.adblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteKeyTest {
    @Test
    fun resolvesRegistrableDomainUsingPublicSuffixList() {
        assertEquals("example.com", SiteKey.fromUrl("https://www.example.com/article?id=1"))
        assertEquals("example.co.uk", SiteKey.fromUrl("http://shop.example.co.uk:8080/a"))
        assertEquals("example.com", SiteKey.fromUrl("https://EXAMPLE.com./"))
        assertEquals("example.com", SiteKey.fromUrl("https://sub.example.com"))
    }

    @Test
    fun ignoresSchemeAndPortAndHandlesUserInfo() {
        assertEquals("example.com", SiteKey.fromUrl("http://example.com:80/"))
        assertEquals("example.com", SiteKey.fromUrl("https://user:pass@example.com:443/x"))
    }

    @Test
    fun handlesPublicSuffixListWildcardsAndExceptions() {
        // `*.ck` is a wildcard rule; `!www.ck` is an exception.
        assertEquals("foo.bar.ck", SiteKey.fromUrl("https://foo.bar.ck/"))
        assertEquals("www.ck", SiteKey.fromUrl("https://www.ck/"))
        assertEquals("b.c.ck", SiteKey.fromUrl("https://a.b.c.ck/"))
    }

    @Test
    fun ipsAndLocalhostAreExactSiteKeys() {
        assertEquals("127.0.0.1", SiteKey.fromUrl("http://127.0.0.1:8080/x"))
        assertEquals("192.168.1.10", SiteKey.fromUrl("https://192.168.1.10/"))
        assertEquals("localhost", SiteKey.fromUrl("http://localhost:3000/"))
        assertTrue(SiteKey.isIpLiteral("127.0.0.1"))
        assertFalse(SiteKey.isIpLiteral("example.com"))
    }

    @Test
    fun rejectsNonHttpSchemesAndInvalidInput() {
        assertNull(SiteKey.fromUrl("pov://home"))
        assertNull(SiteKey.fromUrl("file:///etc/hosts"))
        assertNull(SiteKey.fromUrl("javascript:alert(1)"))
        assertNull(SiteKey.fromUrl(""))
        assertNull(SiteKey.fromUrl(null))
        assertNull(SiteKey.fromUrl("https://exa mple.com/"))
    }

    @Test
    fun buildsOriginRulesForDocumentStartInjection() {
        assertEquals("https://example.com", SiteKey.originRule("https://example.com/path"))
        assertEquals("https://example.com:8443", SiteKey.originRule("https://example.com:8443/path"))
        assertEquals("http://127.0.0.1:8080", SiteKey.originRule("http://127.0.0.1:8080/"))
        assertNull(SiteKey.originRule("pov://home"))
        assertNull(SiteKey.originRule("https://example.com:abc/"))
    }

    @Test
    fun identifiesPublicSuffixes() {
        assertTrue(SiteKey.isPublicSuffix("co.id"))
        assertTrue(SiteKey.isPublicSuffix("com"))
        assertFalse(SiteKey.isPublicSuffix("shopee.co.id"))
        assertFalse(SiteKey.isPublicSuffix("example.com"))
    }

    @Test
    fun handlesIdnHostsAsAscii() {
        assertEquals("xn--bcher-kva.example", SiteKey.fromUrl("https://bücher.example/"))
    }

    @Test
    fun parsesCustomSuffixRules() {
        val psl = PublicSuffixList.parse(
            sequenceOf(
                "// comment",
                "com",
                "*.ck",
                "!www.ck",
            ),
        )
        assertEquals("example.com", psl.registrableDomain("a.example.com"))
        assertEquals("foo.bar.ck", psl.registrableDomain("foo.bar.ck"))
        assertEquals("www.ck", psl.registrableDomain("www.ck"))
    }
}
