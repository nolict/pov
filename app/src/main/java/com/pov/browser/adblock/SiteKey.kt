package com.pov.browser.adblock

import java.net.IDN
import java.util.Locale

/**
 * Registrable-domain (eTLD+1) matching backed by the bundled Public Suffix List.
 *
 * IP literals and single-label hosts such as `localhost` are matched exactly.
 * Scheme and port are ignored for site keys; they are only used when building
 * a WebView `allowedOriginRules` entry for document-start script injection.
 */
object SiteKey {
    private val psl: PublicSuffixList by lazy { PublicSuffixList.embedded() }

    /** Forces the Public Suffix List to be parsed now (call off the UI thread). */
    fun preload() {
        psl
    }

    /** Returns the lowercased, ASCII host for an `http(s)` URL, or null. */
    fun hostFromUrl(url: String?): String? {
        val raw = url?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val schemeEnd = raw.indexOf("://")
        if (schemeEnd <= 0) return null
        val scheme = raw.substring(0, schemeEnd).lowercase(Locale.ROOT)
        if (scheme != "http" && scheme != "https") return null
        var authority = raw.substring(schemeEnd + 3)
        val cut = authority.indexOfFirst { it == '/' || it == '?' || it == '#' }
        if (cut >= 0) authority = authority.substring(0, cut)
        val at = authority.lastIndexOf('@')
        if (at >= 0) authority = authority.substring(at + 1)
        if (authority.isEmpty() || authority.any { it.isWhitespace() || it.isISOControl() }) return null
        if (authority.startsWith("[")) {
            val close = authority.indexOf(']')
            if (close <= 1) return null
            val host = authority.substring(1, close).lowercase(Locale.ROOT)
            return host.ifEmpty { null }
        }
        val colon = authority.indexOf(':')
        var host = if (colon >= 0) authority.substring(0, colon) else authority
        host = host.trimEnd('.')
        if (host.isEmpty()) return null
        return asciiLower(host)
    }

    /** Returns the site key (eTLD+1 for domains, exact for IP/localhost), or null. */
    fun fromUrl(url: String?): String? {
        val host = hostFromUrl(url) ?: return null
        if (isIpLiteral(host) || !host.contains('.')) return host
        return psl.registrableDomain(host)
    }

    /**
     * Builds a `SCHEME://HOST[:PORT]` rule accepted by
     * `WebViewCompat.addDocumentStartJavaScript`'s allowedOriginRules.
     */
    fun originRule(url: String?): String? {
        val raw = url?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val schemeEnd = raw.indexOf("://")
        if (schemeEnd <= 0) return null
        val scheme = raw.substring(0, schemeEnd).lowercase(Locale.ROOT)
        if (scheme != "http" && scheme != "https") return null
        var authority = raw.substring(schemeEnd + 3)
        val cut = authority.indexOfFirst { it == '/' || it == '?' || it == '#' }
        if (cut >= 0) authority = authority.substring(0, cut)
        val at = authority.lastIndexOf('@')
        if (at >= 0) authority = authority.substring(at + 1)
        if (authority.isEmpty() || authority.any { it.isWhitespace() || it.isISOControl() }) return null

        val host: String
        val portPart: String
        if (authority.startsWith("[")) {
            val close = authority.indexOf(']')
            if (close <= 1) return null
            host = "[" + authority.substring(1, close).lowercase(Locale.ROOT) + "]"
            val rest = authority.substring(close + 1)
            portPart = when {
                rest.isEmpty() -> ""
                rest.startsWith(":") && rest.length > 1 && rest.substring(1).all(Char::isDigit) -> rest
                else -> return null
            }
        } else {
            val colon = authority.indexOf(':')
            val rawHost: String
            if (colon >= 0) {
                rawHost = authority.substring(0, colon)
                val rawPort = authority.substring(colon + 1)
                if (rawPort.isEmpty() || !rawPort.all(Char::isDigit)) return null
                portPart = ":$rawPort"
            } else {
                rawHost = authority
                portPart = ""
            }
            val trimmed = rawHost.trimEnd('.')
            if (trimmed.isEmpty()) return null
            host = asciiLower(trimmed)
        }
        return "$scheme://$host$portPart"
    }

    internal fun registrableDomain(host: String): String {
        val normalized = asciiLower(host.trimEnd('.'))
        if (normalized.isEmpty() || isIpLiteral(normalized) || !normalized.contains('.')) {
            return normalized
        }
        return psl.registrableDomain(normalized)
    }

    internal fun isPublicSuffix(host: String): Boolean {
        val normalized = asciiLower(host.trimEnd('.'))
        if (normalized.isEmpty() || isIpLiteral(normalized) || normalized == "localhost") return false
        val probe = "x.$normalized"
        return psl.registrableDomain(probe) == probe
    }

    internal fun isIpLiteral(host: String): Boolean {
        if (host.contains(':')) return true
        val parts = host.split('.')
        if (parts.size != 4) return false
        return parts.all { part ->
            part.isNotEmpty() && part.length <= 3 && part.all(Char::isDigit) &&
                part.toIntOrNull()?.let { it in 0..255 } == true
        }
    }

    private fun asciiLower(value: String): String {
        val ascii = value.all { it.code < 128 }
        if (ascii) return value.lowercase(Locale.ROOT)
        return try {
            IDN.toASCII(value, IDN.ALLOW_UNASSIGNED).lowercase(Locale.ROOT)
        } catch (_: Exception) {
            value.lowercase(Locale.ROOT)
        }
    }
}

internal class PublicSuffixList(
    private val exact: Set<String>,
    private val wildcard: Set<String>,
    private val exceptions: Set<String>,
    private val wildcardAll: Boolean,
) {
    fun registrableDomain(host: String): String {
        val labels = host.split('.')
        if (labels.size <= 1) return host

        // Exception rules take priority; the longest matching suffix is the
        // registrable domain itself (e.g. !city.kawasaki.jp -> city.kawasaki.jp).
        for (start in 0 until labels.size) {
            val suffix = labels.subList(start, labels.size).joinToString(".")
            if (exceptions.contains(suffix)) return suffix
        }

        var bestSuffixLength = 0
        for (start in 0 until labels.size) {
            val suffix = labels.subList(start, labels.size).joinToString(".")
            val suffixLength = labels.size - start
            if (exact.contains(suffix)) {
                if (suffixLength > bestSuffixLength) bestSuffixLength = suffixLength
            }
            if (start > 0 && wildcard.contains(suffix)) {
                val wildcardLength = suffixLength + 1
                if (wildcardLength > bestSuffixLength) bestSuffixLength = wildcardLength
            }
        }
        if (wildcardAll && bestSuffixLength < 1) bestSuffixLength = 1
        if (bestSuffixLength == 0) bestSuffixLength = 1
        if (labels.size <= bestSuffixLength) return host
        val start = labels.size - bestSuffixLength - 1
        return labels.subList(start, labels.size).joinToString(".")
    }

    companion object {
        private const val RESOURCE_NAME = "/public_suffix_list.dat"

        fun embedded(): PublicSuffixList {
            val stream = PublicSuffixList::class.java.getResourceAsStream(RESOURCE_NAME)
                ?: PublicSuffixList::class.java.classLoader?.getResourceAsStream(
                    RESOURCE_NAME.removePrefix("/"),
                )
            if (stream == null) {
                return PublicSuffixList(emptySet(), emptySet(), emptySet(), wildcardAll = true)
            }
            return stream.bufferedReader(Charsets.UTF_8).use { reader ->
                parse(generateSequence { reader.readLine() })
            }
        }

        fun parse(lines: Sequence<String>): PublicSuffixList {
            val exact = HashSet<String>()
            val wildcard = HashSet<String>()
            val exceptions = HashSet<String>()
            var wildcardAll = false
            for (rawLine in lines) {
                val line = rawLine.trim()
                if (line.isEmpty() || line.startsWith("//")) continue
                val rule = line.substringBefore(' ').substringBefore('\t').trim()
                if (rule.isEmpty()) continue
                when {
                    rule == "*" -> wildcardAll = true
                    rule.startsWith("!") -> {
                        val suffix = rule.substring(1).trim()
                        if (suffix.isNotEmpty()) exceptions.add(toAscii(suffix))
                    }
                    rule.startsWith("*.") -> {
                        val suffix = rule.substring(2).trim()
                        if (suffix.isNotEmpty()) wildcard.add(toAscii(suffix))
                    }
                    else -> exact.add(toAscii(rule))
                }
            }
            return PublicSuffixList(exact, wildcard, exceptions, wildcardAll)
        }

        private fun toAscii(value: String): String {
            return try {
                IDN.toASCII(value, IDN.ALLOW_UNASSIGNED).lowercase(Locale.ROOT)
            } catch (_: Exception) {
                value.lowercase(Locale.ROOT)
            }
        }
    }
}
