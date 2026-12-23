package com.pov.browser.adblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AdblockConfigTest {
    private val catalog = listOf(
        BuiltinListSpec("brave", "Brave", "https://a.test/list.txt", "adblock/lists/a.txt", trusted = true),
        BuiltinListSpec("abpindo", "ABPindo", "https://b.test/list.txt", "adblock/lists/b.txt", trusted = false),
    )

    @Test
    fun everyBuiltinListIsAlwaysEnabled() {
        assertEquals(listOf("brave", "abpindo"), AdblockListConfig().enabledIds(catalog))
    }

    @Test
    fun customListLifecycleAndFiltering() {
        val a = CustomListConfig("custom-a", "a.test", "https://a.test/list.txt")
        val b = CustomListConfig("custom-b", "b.test", "https://b.test/list.txt", enabled = false)
        var config = AdblockListConfig().withCustomAdded(a).withCustomAdded(b)
        assertEquals(listOf("custom-a"), config.enabledCustomIds())
        config = config.withCustomEnabled("custom-b", true)
        assertEquals(listOf("custom-a", "custom-b"), config.enabledCustomIds())
        config = config.withCustomRemoved("custom-a")
        assertEquals(listOf("custom-b"), config.enabledCustomIds())
        assertEquals(listOf("brave", "abpindo", "custom-b"), config.enabledIds(catalog))
    }

    @Test
    fun customListUrlValidationRequiresHttps() {
        assertEquals(
            CustomListUrlResult.Invalid(CustomListUrlError.EMPTY),
            CustomListValidator.validate("  ", emptySet()),
        )
        assertEquals(
            CustomListUrlResult.Invalid(CustomListUrlError.NOT_HTTPS),
            CustomListValidator.validate("http://example.com/list.txt", emptySet()),
        )
        assertEquals(
            CustomListUrlResult.Invalid(CustomListUrlError.NOT_HTTPS),
            CustomListValidator.validate("ftp://example.com/list.txt", emptySet()),
        )
        assertEquals(
            CustomListUrlResult.Invalid(CustomListUrlError.MALFORMED),
            CustomListValidator.validate("https:///missing-host", emptySet()),
        )
        assertEquals(
            CustomListUrlResult.Invalid(CustomListUrlError.MALFORMED),
            CustomListValidator.validate("https://user@example.com/a.txt", emptySet()),
        )
        val valid = CustomListValidator.validate("https://filters.example.com/list.txt", emptySet())
        assertTrue(valid is CustomListUrlResult.Valid)
        assertEquals("filters.example.com", (valid as CustomListUrlResult.Valid).title)
        assertEquals(
            CustomListUrlResult.Invalid(CustomListUrlError.DUPLICATE),
            CustomListValidator.validate(
                "https://filters.example.com/list.txt",
                setOf("https://filters.example.com/list.txt"),
            ),
        )
        val withPort = CustomListValidator.validate("https://filters.example.com:8443/list.txt", emptySet())
        assertEquals("filters.example.com:8443", (withPort as CustomListUrlResult.Valid).title)
    }
}
