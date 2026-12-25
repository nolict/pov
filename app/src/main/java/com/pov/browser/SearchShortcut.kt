package com.pov.browser

import java.net.URI
import java.net.URLEncoder
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Searches a site itself: "yt cats" opens [template] with "cats" in place of `%s`. */
data class SearchShortcut(val prefix: String, val name: String, val template: String) {
    // Not a plus for a space: that is only right behind the question mark.
    fun searchUrl(query: String): String = template.replace(QUERY, URLEncoder.encode(query, "UTF-8").replace("+", "%20"))

    companion object {
        const val QUERY = "%s"
        val BUILT_IN = listOf(SearchShortcut("yt", "YouTube", "https://www.youtube.com/results?search_query=%s"))
    }
}

/** The shortcut that [input] starts with and the words behind it; the prefix alone is an ordinary search. */
internal fun List<SearchShortcut>.match(input: String): Pair<SearchShortcut, String>? {
    val words = input.trim().split(Regex("\\s+"), limit = 2)
    if (words.size < 2) return null
    return firstOrNull { it.prefix.equals(words[0], ignoreCase = true) }?.let { it to words[1] }
}

/** [typed] as a template, or null when it is no web address with a place for the words behind the host. */
internal fun searchTemplate(typed: String): String? {
    val text = typed.trim()
    val url = if ("://" in text) text else "https://$text"
    if (!url.startsWith("https://", ignoreCase = true) && !url.startsWith("http://", ignoreCase = true)) return null
    val host = runCatching { URI(url.replace(SearchShortcut.QUERY, "x")).host }.getOrNull().orEmpty()
    val behindHost = url.substringAfter("://").dropWhile { it !in "/?#" }
    return url.takeIf { '.' in host && SearchShortcut.QUERY in behindHost && SearchShortcut.QUERY !in it.removeSuffix(behindHost) }
}

internal fun List<SearchShortcut>.toJson(): String = JSONArray(
    map { JSONObject().put("prefix", it.prefix).put("name", it.name).put("template", it.template) },
).toString()

/** Null, as before the first change, means the built-in ones; an empty list stays empty. */
internal fun parseShortcuts(json: String?): List<SearchShortcut> {
    if (json == null) return SearchShortcut.BUILT_IN
    return try {
        val array = JSONArray(json)
        List(array.length()) { array.getJSONObject(it) }.map {
            SearchShortcut(it.getString("prefix"), it.getString("name"), it.getString("template"))
        }
    } catch (_: JSONException) {
        SearchShortcut.BUILT_IN
    }
}
