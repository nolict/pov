package com.pov.browser.adblock

/** Pure state for the global adblock switch and per-site exceptions. */
data class AdblockPolicy(
    val globalEnabled: Boolean = true,
    val siteExceptions: Set<String> = emptySet(),
    val blockedSites: Set<String> = emptySet(),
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

    fun withBlockedSite(site: String): AdblockPolicy =
        copy(blockedSites = blockedSites + site)

    fun withoutBlockedSite(site: String): AdblockPolicy =
        copy(blockedSites = blockedSites - site)

    /** Custom site blocks apply even when adblock is off or the site is excepted. */
    fun isSiteBlocked(url: String?): Boolean =
        SiteKey.fromUrl(url)?.let { it in blockedSites } == true

    /** True when network + cosmetic filtering should run for this page URL. */
    fun isFilteringEnabledFor(url: String?): Boolean {
        if (!globalEnabled) return false
        val site = SiteKey.fromUrl(url) ?: return false
        return site !in siteExceptions
    }
}
