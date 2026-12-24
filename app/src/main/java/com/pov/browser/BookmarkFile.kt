package com.pov.browser

/** The bookmark file that all browsers read and write (Netscape bookmark file). */
internal fun bookmarksHtml(bookmarks: List<Bookmark>): String = buildString {
    append("<!DOCTYPE NETSCAPE-Bookmark-file-1>\n")
    append("<META HTTP-EQUIV=\"Content-Type\" CONTENT=\"text/html; charset=UTF-8\">\n")
    append("<TITLE>Bookmarks</TITLE>\n<H1>Bookmarks</H1>\n<DL><p>\n")
    for (bookmark in bookmarks) {
        append("    <DT><A HREF=\"").append(escapeHtml(bookmark.url)).append('"')
        if (bookmark.added > 0) append(" ADD_DATE=\"").append(bookmark.added / 1000).append('"')
        append('>').append(escapeHtml(bookmark.title)).append("</A>\n")
    }
    append("</DL><p>\n")
}

/** The web pages in a bookmark file, each once and without the folders. */
internal fun parseBookmarks(html: String): List<Bookmark> = LINK.findAll(html).mapNotNull { link ->
    val attributes = ATTRIBUTE.findAll(link.groupValues[1]).associate {
        it.groupValues[1].lowercase() to it.groupValues[2].ifEmpty { it.groupValues[3] }
    }
    val url = unescapeHtml(attributes["href"].orEmpty()).trim()
    // Others are scripts, or places inside the other browser.
    if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) return@mapNotNull null
    val title = unescapeHtml(link.groupValues[2].replace(TAG, "")).trim()
    val seconds = attributes["add_date"]?.toLongOrNull()?.takeIf { it in 1..MAX_SECONDS } ?: 0
    Bookmark(url, title.ifEmpty { url }, seconds * 1000)
}.distinctBy { it.url }.toList()

private fun unescapeHtml(text: String): String = text.replace(ENTITY) { entity ->
    val name = entity.groupValues[1].lowercase()
    when (name) {
        "amp" -> "&"
        "lt" -> "<"
        "gt" -> ">"
        "quot" -> "\""
        "apos" -> "'"
        "nbsp" -> " "
        else -> {
            val code = if (name.startsWith("#x")) name.drop(2).toIntOrNull(16) else name.drop(1).toIntOrNull()
            if (code != null && Character.isValidCodePoint(code)) String(Character.toChars(code)) else entity.value
        }
    }
}

// Possessive, as an icon in an attribute can be very long.
private val LINK = Regex("""<a\s((?:"[^"]*+"|'[^']*+'|[^>"']++)*+)>(.*?)</a>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val ATTRIBUTE = Regex("""([\w-]+)\s*=\s*(?:"([^"]*+)"|'([^']*+)')""")
private val TAG = Regex("<[^>]*>")
private val ENTITY = Regex("&(amp|lt|gt|quot|apos|nbsp|#\\d{1,7}|#x[0-9a-f]{1,6});", RegexOption.IGNORE_CASE)

/** The end of the year 9999. */
private const val MAX_SECONDS = 253402300799L
