package com.pov.browser

import android.webkit.WebView
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.pov.browser.adblock.AdblockManager
import com.pov.browser.adblock.SiteKey

internal val documentStartSupported: Boolean
    get() = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)

/** Registers the scriptlets of the adblock lists in the WebView of a tab, once per origin. */
class PageScriptlets(private val adblock: AdblockManager, private val viewOf: (Long) -> WebView?) {
    private val tabs = mutableMapOf<Long, TabScriptlets>()

    /** Scriptlets registered per origin, so they also run under a strict page CSP. */
    private class TabScriptlets(val revision: Int) {
        /** A null handler marks an origin without scriptlets. */
        val handlers = LinkedHashMap<String, ScriptHandler?>()
    }

    fun register(
        tabId: Long,
        webView: WebView,
        url: String,
        onReady: () -> Unit = {},
    ) {
        val origin = SiteKey.originRule(url)
        val known = tabs[tabId]?.takeIf { it.revision == adblock.engineRevision }
        // Before the engine is ready the lookup waits for it. Otherwise a tab restored while the
        // filters compile, as after an app update, runs its page without scriptlets.
        val pointless = !adblock.isReady() && !adblock.isFilteringEnabledFor(url)
        if (origin == null || !documentStartSupported || pointless ||
            known?.handlers?.containsKey(origin) == true
        ) {
            onReady()
            return
        }
        adblock.getScriptlets(url) { script ->
            if (viewOf(tabId) === webView) add(tabId, webView, origin, script)
            onReady()
        }
    }

    private fun add(tabId: Long, webView: WebView, origin: String, script: String) {
        val current = tabs[tabId]
        val scriptlets = if (current?.revision == adblock.engineRevision) {
            current
        } else {
            current?.handlers?.values?.forEach { it?.remove() }
            TabScriptlets(adblock.engineRevision).also { tabs[tabId] = it }
        }
        if (scriptlets.handlers.containsKey(origin)) return
        scriptlets.handlers[origin] = if (script.isEmpty()) {
            null
        } else {
            runCatching {
                WebViewCompat.addDocumentStartJavaScript(webView, script, setOf(origin))
            }.getOrNull()
        }
        if (scriptlets.handlers.size > MAX_SCRIPTLET_ORIGINS) {
            val oldest = scriptlets.handlers.keys.first()
            scriptlets.handlers.remove(oldest)?.remove()
        }
    }

    fun forget(tabId: Long) {
        tabs.remove(tabId)
    }

    private companion object {
        const val MAX_SCRIPTLET_ORIGINS = 40
    }
}
