package com.pov.browser

import android.content.Context
import com.pov.browser.adblock.SiteKey
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import org.json.JSONArray
import org.json.JSONObject

data class HistoryEntry(
    val url: String,
    val title: String,
    val timestamp: Long,
    val visits: Int = 1,
)

/** [added] is 0 for bookmarks from before the date was kept. */
data class Bookmark(val url: String, val title: String, val added: Long = 0)

data class StoredTab(
    val url: String,
    val title: String,
    val pinned: Boolean = false,
)

/** What "clear browsing data" deletes. */
data class ClearChoice(
    val history: Boolean = true,
    val webData: Boolean = true,
    val tabs: Boolean = true,
    val bookmarks: Boolean = false,
    val downloads: Boolean = false,
    val allProfiles: Boolean = false,
) {
    val any: Boolean get() = history || webData || tabs || bookmarks || downloads
}

class BrowserStore(context: Context, profileId: String) {
    private val prefs = context.getSharedPreferences(Profiles.storeName(profileId), Context.MODE_PRIVATE)

    fun loadTabs(): Pair<List<StoredTab>, Int> {
        val tabs = parseArray(KEY_TABS) { obj ->
            val url = obj.optString("url")
            if (url.isEmpty()) {
                null
            } else {
                StoredTab(
                    url = url,
                    title = obj.optString("title"),
                    pinned = obj.optBoolean("pinned", false),
                )
            }
        }
        val active = prefs.getInt(KEY_ACTIVE_TAB, 0)
            .coerceIn(0, (tabs.size - 1).coerceAtLeast(0))
        return tabs to active
    }

    fun saveTabs(tabs: List<BrowserTab>, activeIndex: Int) {
        writeTabs(tabs.map { StoredTab(it.url, it.title, it.pinned) }, activeIndex)
    }

    fun migrateLegacyHome(homeUrl: String): Pair<List<StoredTab>, Int> {
        val (tabs, activeIndex) = loadTabs()
        if (prefs.getBoolean(KEY_LEGACY_HOME_MIGRATED, false)) return tabs to activeIndex
        var changed = false
        val migrated = tabs.map { tab ->
            if (isLegacyHome(tab.url)) {
                changed = true
                StoredTab(homeUrl, "", tab.pinned)
            } else {
                tab
            }
        }
        prefs.edit().putBoolean(KEY_LEGACY_HOME_MIGRATED, true).apply()
        if (changed) writeTabs(migrated, activeIndex)
        return migrated to activeIndex
    }

    private fun writeTabs(tabs: List<StoredTab>, activeIndex: Int) {
        val array = JSONArray()
        for (tab in tabs) {
            array.put(
                JSONObject()
                    .put("url", tab.url)
                    .put("title", tab.title)
                    .put("pinned", tab.pinned),
            )
        }
        prefs.edit()
            .putString(KEY_TABS, array.toString())
            .putInt(KEY_ACTIVE_TAB, activeIndex)
            .apply()
    }

    private fun isLegacyHome(url: String): Boolean {
        val normalized = url.trim().trimEnd('/').lowercase()
        return normalized == "https://duckduckgo.com" || normalized == "https://www.duckduckgo.com"
    }

    fun loadHistory(): List<HistoryEntry> = parseArray(KEY_HISTORY) { obj ->
        val url = obj.optString("url")
        if (url.isEmpty()) {
            null
        } else {
            HistoryEntry(
                url = url,
                title = obj.optString("title"),
                timestamp = obj.optLong("timestamp"),
                visits = obj.optInt("visits", 1).coerceAtLeast(1),
            )
        }
    }

    /** Off the main thread: a long history takes a while to write down, and this runs on every visit. */
    fun saveHistory(entries: List<HistoryEntry>) {
        val snapshot = entries.toList()
        writer.execute { writeHistory(snapshot) }
    }

    private fun writeHistory(entries: List<HistoryEntry>) {
        val array = JSONArray()
        for (entry in entries) {
            array.put(
                JSONObject()
                    .put("url", entry.url)
                    .put("title", entry.title)
                    .put("timestamp", entry.timestamp)
                    .put("visits", entry.visits),
            )
        }
        prefs.edit().putString(KEY_HISTORY, array.toString()).apply()
    }

    /** For a profile that is not open; the open one empties its own lists. */
    fun clear(choice: ClearChoice) {
        // In line with the history that is still being written.
        writer.execute {
            prefs.edit().apply {
                if (choice.history) remove(KEY_HISTORY)
                if (choice.tabs) remove(KEY_TABS).remove(KEY_ACTIVE_TAB)
                if (choice.bookmarks) remove(KEY_BOOKMARKS)
                if (choice.webData) remove(KEY_SITE_PERMISSIONS).putStringSet(KEY_DESKTOP_SITES, emptySet())
            }.apply()
        }
    }

    fun loadBookmarks(): List<Bookmark> = parseArray(KEY_BOOKMARKS) { obj ->
        val url = obj.optString("url")
        if (url.isEmpty()) null else Bookmark(url, obj.optString("title"), obj.optLong("added"))
    }

    fun saveBookmarks(entries: List<Bookmark>) {
        val array = JSONArray()
        for (entry in entries) {
            array.put(JSONObject().put("url", entry.url).put("title", entry.title).put("added", entry.added))
        }
        prefs.edit().putString(KEY_BOOKMARKS, array.toString()).apply()
    }

    fun loadDesktopSites(): Set<String> {
        prefs.getStringSet(KEY_DESKTOP_SITES, null)?.let { return it.toSet() }
        // Desktop mode used to belong to a tab.
        val sites = parseArray(KEY_TABS) { obj ->
            obj.optString("url").takeIf { obj.optBoolean("desktop_mode") }?.let(SiteKey::fromUrl)
        }.toSet()
        saveDesktopSites(sites)
        return sites
    }

    fun saveDesktopSites(sites: Set<String>) {
        prefs.edit().putStringSet(KEY_DESKTOP_SITES, sites).apply()
    }

    fun loadSitePermissions(): SiteChoices = parseArray(KEY_SITE_PERMISSIONS) { obj ->
        val choices = SitePermission.entries.filter { obj.has(it.key) }.associateWith { obj.getBoolean(it.key) }
        obj.getString("origin") to choices
    }.toMap()

    fun saveSitePermissions(sites: SiteChoices) {
        val array = JSONArray()
        for ((origin, choices) in sites) {
            val obj = JSONObject().put("origin", origin)
            for ((permission, allow) in choices) obj.put(permission.key, allow)
            array.put(obj)
        }
        prefs.edit().putString(KEY_SITE_PERMISSIONS, array.toString()).apply()
    }

    fun loadTranslateTarget(): String? = prefs.getString(KEY_TRANSLATE_TARGET, null)

    fun saveTranslateTarget(code: String) {
        prefs.edit().putString(KEY_TRANSLATE_TARGET, code).apply()
    }

    private fun <T> parseArray(key: String, transform: (JSONObject) -> T?): List<T> {
        val raw = prefs.getString(key, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    transform(obj)?.let(::add)
                }
            }
        }.getOrDefault(emptyList())
    }

    private companion object {
        val writer: ExecutorService = Executors.newSingleThreadExecutor()
        const val KEY_TABS = "tabs"
        const val KEY_ACTIVE_TAB = "active_tab"
        const val KEY_HISTORY = "history"
        const val KEY_BOOKMARKS = "bookmarks"
        const val KEY_DESKTOP_SITES = "desktop_sites"
        const val KEY_SITE_PERMISSIONS = "site_permissions"
        const val KEY_LEGACY_HOME_MIGRATED = "legacy_home_migrated"
        const val KEY_TRANSLATE_TARGET = "translate_target"
    }
}
