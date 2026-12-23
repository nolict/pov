package com.pov.browser.adblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdblockConfigTest {
    private val catalog = listOf(
        BuiltinListSpec("brave", "Brave", "https://a.test/list.txt", "adblock/lists/a.txt", true, "Brave"),
        BuiltinListSpec("urlhaus", "URLhaus", "https://b.test/list.txt", "adblock/lists/b.txt", false, "Brave"),
    )

    @Test
    fun builtinDefaultsAndOverrides() {
        var config = AdblockListConfig()
        assertTrue(config.isBuiltinEnabled(catalog[0]))
        assertFalse(config.isBuiltinEnabled(catalog[1]))
        assertEquals(listOf("brave"), config.enabledBuiltinIds(catalog))

        config = config.withBuiltinEnabled(catalog[1], true).withBuiltinEnabled(catalog[0], false)
        assertEquals(listOf("urlhaus"), config.enabledBuiltinIds(catalog))
        config = config.withBuiltinEnabled(catalog[0], true)
        assertEquals(listOf("brave", "urlhaus"), config.enabledBuiltinIds(catalog))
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
        assertEquals(listOf("brave", "custom-b"), config.enabledIds(catalog))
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
