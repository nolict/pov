package com.pov.browser.adblock

enum class BlockedSiteError { EMPTY, INVALID, DUPLICATE }

/** Parses a domain or URL from the custom block list into a registrable site key. */
object BlockedSiteInput {
    fun normalize(raw: String): String? {
        val input = raw.trim()
        if (input.isEmpty()) return null
        if (input.any { it.isWhitespace() || it.isISOControl() || it == '@' }) return null
        val url = when {
            input.startsWith("http://", ignoreCase = true) ||
                input.startsWith("https://", ignoreCase = true) -> input
            input.contains("://") -> return null
            input.startsWith("//") -> "https:$input"
            else -> "https://$input"
        }
        val host = SiteKey.hostFromUrl(url) ?: return null
        if (SiteKey.isIpLiteral(host)) return host
        if (host == "localhost") return host
        if (!host.contains('.')) return null
        val labels = host.split('.')
        if (labels.any { label ->
                label.isEmpty() || label.length > 63 ||
                    label.first() == '-' || label.last() == '-' ||
                    label.any { !it.isLetterOrDigit() && it != '-' }
            }
        ) return null
        if (SiteKey.isPublicSuffix(host)) return null
        return SiteKey.registrableDomain(host)
    }
}
