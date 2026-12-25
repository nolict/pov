package com.pov.browser

import java.util.Locale
import kotlin.math.ln

/** [SITE] searches one site; see [SearchShortcut]. */
enum class SuggestionKind { PAGE, SEARCH, SITE, CLIPBOARD }

/** One row above the address bar. */
data class Suggestion(
    val kind: SuggestionKind,
    val text: String,
    val url: String,
    /** The address without its technical parts, or the name of the site to search; empty for searches. */
    val detail: String = "",
    /** The tab that already shows this page. */
    val tabId: Long? = null,
    /** History entries that go when the user removes this row; empty when it is not from the history. */
    val historyUrls: List<String> = emptyList(),
)

/** The history and bookmarks of one profile, prepared once so that every key press is cheap. */
class SuggestionIndex(
    history: List<HistoryEntry>,
    bookmarks: List<Bookmark>,
    now: Long,
    private val engine: SearchEngine = SearchEngine.GOOGLE,
) {
    private class Page(val url: String, val title: String, val weight: Double, val inHistory: Boolean) {
        val address = shortAddress(url)
        val host = address.substringBefore('/').substringBefore('?')
        val lowerAddress = address.lowercase(Locale.ROOT)
        val lowerTitle = title.lowercase(Locale.ROOT)
    }

    private class PastSearch(val query: String, val weight: Double, val lastUsed: Long, val urls: List<String>)

    private class Host(val name: String, val url: String, val title: String, val weight: Double, val rootUrls: List<String>)

    private val pages: List<Page>
    private val searches: List<PastSearch>
    private val hosts: List<Host>

    init {
        val (searched, visited) = history.partition { SearchEngine.queryOf(it.url) != null }
        searches = searched.groupBy { SearchEngine.queryOf(it.url).orEmpty().lowercase(Locale.ROOT) }.values.map { same ->
            val last = same.maxBy { it.timestamp }
            PastSearch(
                query = SearchEngine.queryOf(last.url).orEmpty(),
                weight = same.sumOf { weight(it, now) },
                lastUsed = last.timestamp,
                urls = same.map { it.url },
            )
        }
        val known = visited.mapTo(HashSet()) { it.url }
        pages = visited.map { Page(it.url, it.title, weight(it, now), inHistory = true) } +
            bookmarks.filter { it.url !in known }.map { Page(it.url, it.title, 1.0, inHistory = false) }
        val google = searched.map { Page(it.url, "", weight(it, now), inHistory = true) }
        hosts = (pages + google).groupBy { it.host.lowercase(Locale.ROOT) }.map { (name, same) ->
            val roots = same.filter { it.lowerAddress == name }
            Host(
                name = name,
                // Some sites answer only with "www.", so keep the address that worked.
                url = same.maxBy { it.weight }.url.let { url -> url.substringBefore("://") + "://" + url.substringAfter("://").split('/', '?', '#')[0] + "/" },
                title = roots.firstOrNull()?.title?.takeIf { it != roots.first().url }.orEmpty(),
                weight = same.sumOf { it.weight },
                rootUrls = roots.filter { it.inHistory }.map { it.url },
            )
        }.sortedByDescending { it.weight }
    }

    /** The visited site that [typed] is the beginning of. */
    fun completionFor(typed: String): Suggestion? {
        val start = typed.lowercase(Locale.ROOT)
        if (start.isEmpty() || start.any { it.isWhitespace() || it == '/' }) return null
        val prefix = if (start.startsWith("www.")) "www." else ""
        val host = hosts.firstOrNull { (prefix + it.name).startsWith(start) } ?: return null
        return Suggestion(
            SuggestionKind.PAGE,
            text = host.title.ifEmpty { host.name },
            url = host.url,
            detail = prefix + host.name,
            historyUrls = host.rootUrls,
        )
    }

    /** Before anything is typed: the sites visited most, then the latest searches. */
    fun start(currentUrl: String, openTabs: Map<String, Long>): List<Suggestion> {
        val sites = pages.filter { it.address != shortAddress(currentUrl) }
            .sortedByDescending { it.weight }
            .distinctBy { it.host }
        val recent = searches.sortedByDescending { it.lastUsed }.take(MAX_ROWS_START / 2)
        return sites.take(MAX_ROWS_START - recent.size).map { it.toSuggestion(openTabs) } + recent.map { it.toSuggestion() }
    }

    /**
     * Rows for [typed], the best first. The first row is always what the Go key opens: [completion] when there
     * is one, otherwise the typed text, for which [typedUrl] is the resolved address. With [site], that is
     * the only row.
     */
    fun match(
        typed: String,
        typedUrl: String,
        completion: Suggestion?,
        suggested: List<String>,
        openTabs: Map<String, Long>,
        site: Pair<SearchShortcut, String>? = null,
    ): List<Suggestion> {
        if (site != null) return listOf(Suggestion(SuggestionKind.SITE, site.second, typedUrl, site.first.name))
        val text = typed.trim()
        if (text.isEmpty()) return emptyList()
        val words = text.lowercase(Locale.ROOT).split(' ').filter { it.isNotEmpty() }
        val query = SearchEngine.queryOf(typedUrl)
        val own = if (query != null) {
            Suggestion(SuggestionKind.SEARCH, text, typedUrl)
        } else {
            Suggestion(SuggestionKind.PAGE, text, typedUrl, shortAddress(typedUrl))
        }
        val past = pages.mapNotNull { page -> score(page, words)?.let { it to page.toSuggestion(openTabs) } } +
            searches.mapNotNull { search -> score(search, words)?.let { it to search.toSuggestion() } }
        val best = completion?.copy(tabId = openTabs[shortAddress(completion.url)])
        val rows = listOfNotNull(best, own) +
            past.sortedByDescending { it.first }.map { it.second }.distinctBy(::rowKey)
                .filter { row -> rowKey(row) != completion?.let(::rowKey) && rowKey(row) != rowKey(own) }
                .take(MAX_FROM_HISTORY) +
            suggested.map { Suggestion(SuggestionKind.SEARCH, it, engine.searchUrl(it)) }
        return rows.distinctBy(::rowKey).take(MAX_ROWS)
    }

    private fun score(page: Page, words: List<String>): Double? {
        var quality = 0.0
        for (word in words) {
            quality += when {
                page.lowerAddress.startsWith(word) -> 4.0
                page.host.lowercase(Locale.ROOT).split('.').any { it.startsWith(word) } -> 3.0
                startsWord(page.lowerTitle, word) -> 2.0
                word.length > 1 && (word in page.lowerAddress || word in page.lowerTitle) -> 1.0
                else -> return null
            }
        }
        return quality / words.size * (1 + ln(1 + page.weight))
    }

    private fun score(search: PastSearch, words: List<String>): Double? {
        val lower = search.query.lowercase(Locale.ROOT)
        if (!words.all { startsWord(lower, it) }) return null
        return (if (lower.startsWith(words.first())) 3.0 else 2.0) * (1 + ln(1 + search.weight))
    }

    private fun startsWord(text: String, word: String): Boolean {
        var at = text.indexOf(word)
        while (at >= 0) {
            if (at == 0 || !text[at - 1].isLetterOrDigit()) return true
            at = text.indexOf(word, at + 1)
        }
        return false
    }

    private fun Page.toSuggestion(openTabs: Map<String, Long>) = Suggestion(
        SuggestionKind.PAGE,
        text = title.takeIf { it.isNotBlank() && it != url } ?: address,
        url = url,
        detail = address,
        tabId = openTabs[address],
        historyUrls = if (inHistory) listOf(url) else emptyList(),
    )

    private fun PastSearch.toSuggestion() =
        Suggestion(SuggestionKind.SEARCH, query, engine.searchUrl(query), historyUrls = urls)

    private fun rowKey(row: Suggestion): String =
        if (row.kind == SuggestionKind.SEARCH) "?" + row.text.lowercase(Locale.ROOT) else shortAddress(row.url)

    private companion object {
        const val MAX_ROWS = 8
        const val MAX_ROWS_START = 6
        const val MAX_FROM_HISTORY = 3

        /** Visits count less the longer ago the last one was. */
        fun weight(entry: HistoryEntry, now: Long): Double {
            val days = (now - entry.timestamp) / 86_400_000L
            val recency = when {
                days < 4 -> 1.0
                days < 14 -> 0.7
                days < 31 -> 0.5
                days < 90 -> 0.3
                else -> 0.1
            }
            return entry.visits * recency
        }
    }
}

/** [url] without scheme, "www.", fragment and closing slash: for reading, and to recognize the same page. */
internal fun shortAddress(url: String): String =
    url.substringAfter("://").removePrefix("www.").substringBefore('#').removeSuffix("/")

/** Addresses can hold private data, so only text that may be a search goes to the search engine. */
internal fun maySuggest(typed: String): Boolean = typed.isNotBlank() && typed.length <= 100 && '/' !in typed
