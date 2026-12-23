package com.pov.browser.adblock

enum class PopupDecision { OPEN, ASK, BLOCK }

/** Decides what happens to a window a page opened during a user gesture. */
object PopupPolicy {
    /**
     * [linkUrl] is the link under the user's finger, or null when they tapped something else.
     * Popunders open unrelated sites from a tap on ordinary content, so those need consent.
     */
    fun decide(url: String, openerUrl: String?, linkUrl: String?, matchesFilter: Boolean): PopupDecision =
        when {
            matchesFilter -> PopupDecision.BLOCK
            linkUrl != null && linkUrl.trimEnd('/') == url.trimEnd('/') -> PopupDecision.OPEN
            SiteKey.fromUrl(url) != null && SiteKey.fromUrl(url) == SiteKey.fromUrl(openerUrl) ->
                PopupDecision.OPEN
            else -> PopupDecision.ASK
        }
}
