package com.pov.browser.external

enum class ExternalLinkDecision { OPEN, ASK, DROP }

/** Decides whether a web page may leave Pov for another app. */
object ExternalLinkPolicy {
    /** Schemes WebView handles, or refuses, by itself. */
    private val internalSchemes = setOf("http", "https", "about", "blob", "data", "javascript", "file", "content")

    fun isExternal(url: String): Boolean {
        val scheme = url.substringBefore(':', "").lowercase()
        return scheme.isNotEmpty() && scheme !in internalSchemes
    }

    /**
     * Even an allowed app needs a tap, so a page cannot throw the user out on its own.
     * [installed] is false when nothing on the phone can open the link.
     */
    fun decide(allowed: Boolean, installed: Boolean, tapped: Boolean): ExternalLinkDecision = when {
        !installed -> ExternalLinkDecision.DROP
        allowed && tapped -> ExternalLinkDecision.OPEN
        allowed || tapped -> ExternalLinkDecision.ASK
        else -> ExternalLinkDecision.DROP
    }
}
