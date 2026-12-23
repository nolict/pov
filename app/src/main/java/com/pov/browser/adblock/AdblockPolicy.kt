package com.pov.browser.adblock

/** Pure state for the global adblock switch and per-site exceptions. */
data class AdblockPolicy(
    val globalEnabled: Boolean = true,
    val siteExceptions: Set<String> = emptySet(),
) {
    fun withGlobalEnabled(enabled: Boolean): AdblockPolicy = copy(globalEnabled = enabled)

    fun withSiteEnabled(site: String, enabled: Boolean): AdblockPolicy =
        copy(
            siteExceptions = if (enabled) {
                siteExceptions - site
            } else {
                siteExceptions + site
            },
        )

    fun withoutException(site: String): AdblockPolicy =
        copy(siteExceptions = siteExceptions - site)

    fun isSiteExcepted(site: String?): Boolean = site != null && site in siteExceptions

    /** True when network + cosmetic filtering should run for this page URL. */
    fun isFilteringEnabledFor(url: String?): Boolean {
        if (!globalEnabled) return false
        val site = SiteKey.fromUrl(url) ?: return false
        return site !in siteExceptions
    }
}
