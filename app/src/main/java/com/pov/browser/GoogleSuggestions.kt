package com.pov.browser

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException

/** Search suggestions from Google, for all profiles. Requests carry no cookies and nothing about the device. */
class GoogleSuggestions(context: Context) {
    private val prefs = context.getSharedPreferences("pov_settings", Context.MODE_PRIVATE)

    var enabled by mutableStateOf(prefs.getBoolean(KEY_ENABLED, true))
        private set

    fun enable(value: Boolean) {
        enabled = value
        prefs.edit().putBoolean(KEY_ENABLED, value).apply()
    }

    /** Null when Google could not be asked. */
    suspend fun fetch(typed: String): List<String>? = withContext(Dispatchers.IO) {
        try {
            val query = URLEncoder.encode(typed, "UTF-8")
            val language = URLEncoder.encode(Locale.getDefault().toLanguageTag(), "UTF-8")
            val connection = URL("$ENDPOINT&hl=$language&q=$query").openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 3_000
                connection.readTimeout = 3_000
                // The default names the phone model.
                connection.setRequestProperty("User-Agent", "Mozilla/5.0")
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

    private companion object {
        const val KEY_ENABLED = "google_suggestions"
        const val ENDPOINT = "https://suggestqueries.google.com/complete/search?client=firefox&ie=UTF-8&oe=UTF-8"
    }
}
