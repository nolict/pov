package com.pov.browser.download

import java.net.URI
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class ContentRange(val start: Long, val end: Long, val total: Long)

object HttpRules {
    private val contentRange = Regex("""bytes\s+(\d+)-(\d+)/(\d+)""", RegexOption.IGNORE_CASE)

    private val extendedName = Regex("""(?:^|;)\s*filename\*\s*=\s*([^';]*)'[^']*'([^;]+)""", RegexOption.IGNORE_CASE)
    private val plainName = Regex("""(?:^|;)\s*filename\s*=\s*(?:"((?:\\.|[^"\\])*)"|([^;]+))""", RegexOption.IGNORE_CASE)
    private val extension = Regex("""\.(?=\w*[A-Za-z])\w{1,10}$""")
    private val script = Regex("""\.(php\d?|aspx?|jsp|cgi)$""", RegexOption.IGNORE_CASE)

    /**
     * The name the server gives, or else the last part of the address. Android's `URLUtil.guessFileName` cuts
     * names at their first dot when the type is not the one of the extension. [extensionOf] knows the usual
     * extension of a type.
     */
    fun fileName(url: String, disposition: String?, mimeType: String?, extensionOf: (String) -> String?): String {
        val given = disposition?.let { header ->
            extendedName.find(header)?.destructured?.let { (charset, value) -> decode(value.trim(), charset) }
                ?: plainName.find(header)?.let { match ->
                    val quoted = match.groups[1]?.value?.replace(Regex("""\\(.)"""), "$1")
                    decode(quoted ?: match.groupValues[2].trim())
                }
        }?.takeIf { it.isNotBlank() }
        val path = url.substringBefore('#').substringBefore('?').substringAfter("://").substringAfter('/', "")
        // The name of a script says nothing about the file it sends.
        val name = given ?: decode(path.trimEnd('/').substringAfterLast('/')).replace(script, "").ifBlank { "download" }
        if (extension.containsMatchIn(name)) return name
        val type = mimeType?.substringBefore(';')?.trim()?.lowercase()?.takeIf { it != "application/octet-stream" }
        return name + type?.let(extensionOf)?.let { ".$it" }.orEmpty()
    }

    private fun decode(value: String, charset: String = "UTF-8"): String =
        runCatching { URLDecoder.decode(value.replace("+", "%2B"), charset.ifBlank { "UTF-8" }) }.getOrDefault(value)

    fun parseContentRange(value: String?): ContentRange? {
        val (start, end, total) = contentRange.matchEntire(value?.trim().orEmpty())?.destructured ?: return null
        return ContentRange(
            start.toLongOrNull() ?: return null,
            end.toLongOrNull() ?: return null,
            total.toLongOrNull() ?: return null,
        )
    }

    /**
     * The value for `If-Range`, or null when the server gives nothing that proves two responses hold
     * the same bytes (RFC 9110 sections 13.1.5 and 8.8.2.2).
     */
    fun strongValidator(etag: String?, lastModified: String?, date: String?): String? {
        if (!etag.isNullOrBlank()) return etag.trim().takeIf { it.startsWith("\"") }
        val modified = parseDate(lastModified) ?: return null
        val served = parseDate(date) ?: return null
        return lastModified?.trim()?.takeIf { served.time - modified.time >= 60_000 }
    }

    fun parseDate(value: String?): Date? = value?.let {
        val format = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US)
        format.timeZone = TimeZone.getTimeZone("GMT")
        runCatching { format.parse(it.trim()) }.getOrNull()
    }

    /** `Retry-After` in milliseconds, capped so a server cannot park a download for hours. */
    fun retryAfterMs(value: String?, now: Long = System.currentTimeMillis()): Long? {
        val delay = value?.trim()?.toLongOrNull()?.takeIf { it < 86_400 }?.times(1000)
            ?: parseDate(value)?.let { it.time - now }
            ?: return null
        return delay.coerceIn(0, 120_000)
    }

    /** What browsers send by default: the full page address only to its own origin. */
    fun referer(pageUrl: String?, target: String): String? {
        val page = runCatching { URI(pageUrl.orEmpty()) }.getOrNull() ?: return null
        if (page.scheme != "http" && page.scheme != "https" || page.rawAuthority == null) return null
        val to = runCatching { URI(target) }.getOrNull() ?: return null
        val origin = "${page.scheme}://${page.rawAuthority.substringAfterLast('@')}"
        return when {
            page.scheme == "https" && to.scheme != "https" -> null
            page.scheme == to.scheme && page.rawAuthority == to.rawAuthority ->
                origin + page.rawPath.orEmpty().ifEmpty { "/" } + (page.rawQuery?.let { "?$it" } ?: "")
            else -> "$origin/"
        }
    }
}
