package com.pov.browser

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException

/** The search engine and its suggestions, for all profiles. Requests carry no cookies and do not name the phone. */
class SearchSuggestions(context: Context) {
    private val prefs = context.getSharedPreferences("pov_settings", Context.MODE_PRIVATE)

    var engine by mutableStateOf(
        SearchEngine.entries.firstOrNull { it.name == prefs.getString(KEY_ENGINE, null) } ?: SearchEngine.GOOGLE,
    )
        private set
    var enabled by mutableStateOf(prefs.getBoolean(KEY_ENABLED, true))
        private set
    var shortcuts by mutableStateOf(parseShortcuts(prefs.getString(KEY_SHORTCUTS, null)))
        private set
    val available: Boolean get() = engine.suggestUrl("") != null

    fun pick(value: SearchEngine) {
        engine = value
        prefs.edit().putString(KEY_ENGINE, value.name).apply()
    }

    fun saveShortcuts(value: List<SearchShortcut>) {
        shortcuts = value
        prefs.edit().putString(KEY_SHORTCUTS, value.toJson()).apply()
    }

    fun enable(value: Boolean) {
        enabled = value
        prefs.edit().putBoolean(KEY_ENABLED, value).apply()
    }

    /** Null when the engine gave no answer. */
    suspend fun fetch(typed: String): List<String>? {
        val url = engine.suggestUrl(typed) ?: return null
        return withContext(Dispatchers.IO) {
            try {
                val connection = URL(url).openConnection() as HttpURLConnection
                try {
                    connection.connectTimeout = 3_000
                    connection.readTimeout = 3_000
                    // The default names the phone model, and Bing answers only browsers.
                    connection.setRequestProperty("User-Agent", USER_AGENT)
                    val list = JSONArray(connection.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8)).getJSONArray(1)
                    List(list.length()) { list.getString(it) }
                } finally {
                    connection.disconnect()
                }
            } catch (_: IOException) {
                null
            } catch (_: JSONException) {
                null
            }
        }
    }

    private companion object {
        const val KEY_ENABLED = "google_suggestions"
        const val KEY_ENGINE = "search_engine"
        const val KEY_SHORTCUTS = "search_shortcuts"
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/159.0.0.0 Mobile Safari/537.36"
    }
}
