package com.pov.browser

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class HistoryEntry(
    val url: String,
    val title: String,
    val timestamp: Long,
    val visits: Int = 1,
)

data class Bookmark(val url: String, val title: String)

class BrowserStore(context: Context) {
    private val prefs = context.getSharedPreferences("pov_browser", Context.MODE_PRIVATE)

    fun loadTabs(): Pair<List<Pair<String, String>>, Int> {
        val tabs = parseArray(KEY_TABS) { obj ->
            val url = obj.optString("url")
            if (url.isEmpty()) null else url to obj.optString("title")
        }
        val active = prefs.getInt(KEY_ACTIVE_TAB, 0)
            .coerceIn(0, (tabs.size - 1).coerceAtLeast(0))
        return tabs to active
    }

    fun saveTabs(tabs: List<BrowserTab>, activeIndex: Int) {
        writeTabs(tabs.map { it.url to it.title }, activeIndex)
    }

    fun migrateLegacyHome(homeUrl: String): Pair<List<Pair<String, String>>, Int> {
        val (tabs, activeIndex) = loadTabs()
        if (prefs.getBoolean(KEY_LEGACY_HOME_MIGRATED, false)) return tabs to activeIndex
        var changed = false
        val migrated = tabs.map { (url, title) ->
            if (isLegacyHome(url)) {
                changed = true
                homeUrl to ""
            } else {
                url to title
            }
        }
        prefs.edit().putBoolean(KEY_LEGACY_HOME_MIGRATED, true).apply()
        if (changed) writeTabs(migrated, activeIndex)
        return migrated to activeIndex
    }

    private fun writeTabs(tabs: List<Pair<String, String>>, activeIndex: Int) {
        val array = JSONArray()
        for ((url, title) in tabs) {
            array.put(JSONObject().put("url", url).put("title", title))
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

    fun loadTabGridMode(): Boolean = prefs.getBoolean(KEY_TAB_GRID, false)

    fun saveTabGridMode(grid: Boolean) {
        prefs.edit().putBoolean(KEY_TAB_GRID, grid).apply()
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

    fun saveHistory(entries: List<HistoryEntry>) {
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

    fun loadBookmarks(): List<Bookmark> = parseArray(KEY_BOOKMARKS) { obj ->
        val url = obj.optString("url")
        if (url.isEmpty()) null else Bookmark(url, obj.optString("title"))
    }

    fun saveBookmarks(entries: List<Bookmark>) {
        val array = JSONArray()
        for (entry in entries) {
            array.put(JSONObject().put("url", entry.url).put("title", entry.title))
        }
        prefs.edit().putString(KEY_BOOKMARKS, array.toString()).apply()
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
        const val KEY_TABS = "tabs"
        const val KEY_ACTIVE_TAB = "active_tab"
        const val KEY_HISTORY = "history"
        const val KEY_BOOKMARKS = "bookmarks"
        const val KEY_LEGACY_HOME_MIGRATED = "legacy_home_migrated"
        const val KEY_TAB_GRID = "tab_grid_mode"
    }
}
