package com.pov.browser

import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale

/** [suggest] is null when the engine offers no suggestions to other apps. The query goes at the end of both. */
enum class SearchEngine(val label: String, private val search: String, private val suggest: String?) {
    GOOGLE(
        "Google",
        "https://www.google.com/search?q=",
        "https://suggestqueries.google.com/complete/search?client=firefox&ie=UTF-8&oe=UTF-8&hl=%LANG%&q=",
    ),
    BING("Bing", "https://www.bing.com/search?q=", "https://www.bing.com/osjson.aspx?query="),
    DUCKDUCKGO("DuckDuckGo", "https://duckduckgo.com/?q=", "https://duckduckgo.com/ac/?type=list&q="),
    BRAVE("Brave Search", "https://search.brave.com/search?q=", "https://search.brave.com/api/suggest?q="),
    ECOSIA("Ecosia", "https://www.ecosia.org/search?q=", "https://ac.ecosia.org/autocomplete?type=list&q="),
    STARTPAGE("Startpage", "https://www.startpage.com/sp/search?query=", null),
    ;

    private val resultPage = shortAddress(search).substringBefore('?') + "?"
    private val parameter = search.substringAfter('?')

    fun searchUrl(query: String): String = search + URLEncoder.encode(query, "UTF-8")

    fun suggestUrl(typed: String): String? = suggest?.let {
        it.replace("%LANG%", URLEncoder.encode(Locale.getDefault().toLanguageTag(), "UTF-8")) + URLEncoder.encode(typed, "UTF-8")
    }

    /**
     * The address that [input] opens. [resolve] is the Rust core, which knows addresses from words
     * but answers words with a Google search.
     */
    fun address(input: String, resolve: (String) -> String): String {
        val text = input.trim()
        val url = resolve(text)
        return if (url == text || !url.startsWith(GOOGLE.search)) url else searchUrl(text)
    }

    /** The words searched for when [address], without scheme, is a page of results. */
    private fun queryIn(address: String): String? {
        val isResults = address.startsWith(resultPage) || (this == GOOGLE && REGIONAL_GOOGLE.containsMatchIn(address))
        if (!isResults) return null
        val raw = address.substringAfter('?').split('&').firstOrNull { it.startsWith(parameter) } ?: return null
        return runCatching { URLDecoder.decode(raw.removePrefix(parameter), "UTF-8") }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
    }

    companion object {
        private val REGIONAL_GOOGLE = Regex("""^google\.[a-z.]{2,6}/search\?""")

        /** The words searched for when [url] is a page of results of any known engine. */
        fun queryOf(url: String): String? {
            val address = shortAddress(url)
            return entries.firstNotNullOfOrNull { it.queryIn(address) }
        }
    }
}
