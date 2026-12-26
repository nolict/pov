package com.pov.browser.extensions

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ExtensionTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun manifest(change: JSONObject.() -> Unit = {}): String = JSONObject(
        """{"apiVersion":1,"id":"shot","name":"Shot","version":"1.0.0","matches":["https://*.example.com/*"],
            "permissions":["capture","menu"],"content":{"js":"main.js"},"menu":[{"id":"a","title":"Shoot"}]}""",
    ).apply(change).toString()

    private fun refused(change: JSONObject.() -> Unit) {
        assertThrows(InvalidExtension::class.java) { ExtensionManifest.parse(manifest(change)) }
    }

    @Test
    fun readsManifest() {
        val read = ExtensionManifest.parse(manifest())
        assertEquals(setOf(ExtensionPermission.CAPTURE, ExtensionPermission.MENU), read.permissions)
        assertEquals(listOf("main.js"), read.files)
        assertEquals(setOf(MenuPlace.PAGE), read.menu.single().places)
        assertFalse(read.everySite)
        assertNull(read.icon)
        assertEquals(listOf("icon.png", "main.js"), ExtensionManifest.parse(manifest { put("icon", "icon.png") }).files)
    }

    @Test
    fun refusesWhatItCannotTrust() {
        refused { put("apiVersion", 2) }
        refused { remove("apiVersion") }
        refused { put("id", "../other") }
        refused { put("id", "ends-") }
        refused { put("version", "latest") }
        refused { put("permissions", listOf("menu", "root")) }
        refused { put("content", JSONObject().put("js", "../../state.js")) }
        refused { put("content", JSONObject().put("js", "main.html")) }
        refused { put("icon", "../icon.png") }
        refused { put("settings", "settings.js") }
        refused { put("files", listOf("../../state.html")) }
        refused { put("files", listOf("data.bin")) }
        refused { put("icon", "icon.svg") }
        // Used but not asked for.
        refused { put("permissions", listOf("capture")) }
        refused { put("panel", "panel.html") }
        refused { put("background", JSONObject().put("js", "background.js")) }
        refused { put("matches", emptyList<String>()) }
        assertThrows(InvalidExtension::class.java) { ExtensionManifest.parse("<html>") }
    }

    @Test
    fun matchesOnlyTheSitesNamed() {
        val sites = MatchPattern.parse("https://*.example.com/docs/*")
        assertTrue(sites.matches("https://example.com/docs/a?b#c"))
        assertTrue(sites.matches("https://a.b.example.com/docs/"))
        assertFalse(sites.matches("https://example.com/other"))
        assertFalse(sites.matches("http://example.com/docs/"))
        assertFalse(sites.matches("https://badexample.com/docs/"))
        assertFalse(sites.matches("https://example.com.evil.net/docs/"))
        assertFalse(sites.matches("https://evil.net/https://example.com/docs/"))
        assertFalse(sites.matches("https://evil.net#https://example.com/docs/"))
        assertFalse(sites.matches("https://example.com@evil.net/docs/"))
        assertEquals(setOf("https://example.com", "https://*.example.com"), sites.originRules)

        val every = MatchPattern.parse("*://*/*")
        assertTrue(every.everySite)
        assertTrue(every.matches("http://localhost:8080/"))
        assertFalse(every.matches("file:///etc/hosts"))
        for (wrong in listOf("*", "ftp://a/*", "https://*", "https://a.*/*", "https://a b/*", "https://*a.com/*")) {
            assertThrows(wrong, InvalidExtension::class.java) { MatchPattern.parse(wrong) }
        }
    }

    @Test
    fun refusesThemesThatCannotBeRead() {
        val good = JSONObject().put("primary", "#3366ff").put("background", "#ffffff").put("surface", "#eeeeee").put("text", "#111111")
        assertEquals(good.toString(), ThemeColors.parse(good).toJson().toString())
        assertThrows(InvalidExtension::class.java) { ThemeColors.parse(JSONObject(good.toString()).put("text", "#dddddd")) }
        assertThrows(InvalidExtension::class.java) { ThemeColors.parse(JSONObject(good.toString()).put("primary", "red")) }
        assertThrows(InvalidExtension::class.java) { ExtensionTheme.parse(JSONObject()) }
    }

    @Test
    fun findsTheRepository() {
        assertEquals("artsbymat/pov-screenshot", repoOf(" artsbymat/pov-screenshot "))
        assertEquals("a/b.c", repoOf("https://github.com/a/b.c.git"))
        assertEquals("a/b", repoOf("https://github.com/a/b/releases/tag/1"))
        for (wrong in listOf("", "a", "a/..", "https://evil.net/a/b", "a b/c", "-a/b")) assertNull(wrong, repoOf(wrong))
    }

    @Test
    fun comparesVersionsByNumber() {
        assertTrue(isNewer("1.10", "1.9.9"))
        assertFalse(isNewer("1.0", "1.0.0"))
        assertFalse(isNewer("1.0.0", "2"))
    }

    @Test
    fun asksAgainOnlyForMore() {
        val old = ExtensionManifest.parse(manifest())
        assertFalse(asksMore(old, old))
        assertTrue(asksMore(ExtensionManifest.parse(manifest { put("permissions", listOf("capture", "menu", "storage")) }), old))
        assertTrue(asksMore(ExtensionManifest.parse(manifest { put("matches", listOf("*://*/*")) }), old))
        assertFalse(asksMore(old, ExtensionManifest.parse(manifest { put("matches", listOf("*://*/*")) })))
    }

    private fun source(files: Map<String, String>) = ExtensionSource({ "https://host/$it/" }) { url, _ -> files[url.substringAfterLast('/')]?.toByteArray() }

    @Test
    fun downloadsAllFilesOfARelease() {
        val found = source(mapOf("manifest.json" to manifest(), "main.js" to "1")).download("a/b")
        assertEquals("1", found.files.getValue("main.js").decodeToString())
        assertThrows(InvalidExtension::class.java) { source(mapOf("manifest.json" to manifest())).download("a/b") }
        assertThrows(NoRelease::class.java) { source(emptyMap()).download("a/b") }
    }

    @Test
    fun updatesKeepDataAndState() {
        val root = folder.newFolder()
        val store = ExtensionStore(root)
        store.install(source(mapOf("manifest.json" to manifest(), "main.js" to "old")).download("a/b"), enabled = false)
        store.save(store.load().single().copy(latest = "1.1.0"))
        store.saveData("shot", JSONObject().put("kept", 1))
        assertEquals("1.1.0", store.load().single().latest)

        store.install(source(mapOf("manifest.json" to manifest { put("version", "1.1.0") }, "main.js" to "new")).download("a/b"), enabled = false)
        val updated = store.load().single()
        assertEquals("1.1.0", updated.manifest.version)
        assertNull(updated.latest)
        assertFalse(updated.enabled)
        assertEquals("new", store.read("shot", "main.js"))
        assertEquals(1, store.data("shot").getInt("kept"))

        // Stopped after the old package was deleted.
        File(root, "shot/package").renameTo(File(root, "shot/package.new"))
        assertEquals("1.1.0", store.load().single().manifest.version)

        store.remove("shot")
        assertTrue(store.load().isEmpty())
        // Nothing that was still being saved brings it back.
        store.saveData("shot", JSONObject())
        assertFalse(File(root, "shot").exists())
    }

    @Test
    fun `files are listed once`() {
        val read = ExtensionManifest.parse(manifest { put("settings", "settings.html").put("files", listOf("settings.html", "more.js")) })
        assertEquals("settings.html", read.settings)
        assertEquals(listOf("main.js", "settings.html", "more.js"), read.files)
    }

    @Test
    fun `answers are read in their own character set`() {
        assertEquals(Charsets.ISO_8859_1, charsetOf("text/html; charset=\"iso-8859-1\""))
        assertEquals(Charsets.UTF_8, charsetOf("application/json"))
        assertEquals(Charsets.UTF_8, charsetOf("text/html; charset=nonsense"))
    }
}
