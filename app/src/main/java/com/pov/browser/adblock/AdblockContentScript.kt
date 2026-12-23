package com.pov.browser.adblock

import android.content.Context
import android.webkit.JavascriptInterface
import com.pov.browser.core.PovCore
import org.json.JSONObject
import java.util.UUID

/** Document-start script shared by all frames, mirroring Brave's cosmetic filter handler. */
object AdblockContentScript {
    /** Random per process, so pages cannot detect or address them by name. */
    val bridgeName: String = "p" + UUID.randomUUID().toString().replace("-", "")
    private val markName: String = "m" + UUID.randomUUID().toString().replace("-", "")

    @Volatile private var cached: String? = null

    fun source(context: Context): String = cached ?: synchronized(this) {
        cached ?: buildString {
            append("(function(){\n")
            for (file in FILES) {
                append(context.assets.open(file).bufferedReader(Charsets.UTF_8).use { it.readText() })
                append('\n')
            }
            append("})();\n")
        }.let(::withTokens).also { cached = it }
    }

    fun withTokens(script: String): String =
        script.replace("__POV_BRIDGE__", bridgeName).replace("__POV_MARK__", markName)

    private val FILES = listOf(
        "adblock/js/procedural.js",
        "adblock/js/countdown.js",
        "adblock/js/content.js",
    )
}

/**
 * Read-only filter lookups for the content script of one tab. Methods run on WebView's
 * bridge thread. [pageUrl] supplies the tab's top-level URL, which decides site exceptions.
 */
class AdblockBridge(
    private val manager: AdblockManager,
    private val pageUrl: () -> String?,
) {
    @JavascriptInterface
    fun documentResources(url: String, isTop: Boolean): String {
        val top = if (isTop) url else pageUrl() ?: url
        if (!manager.isFilteringEnabledFor(top) || !manager.awaitReady()) return DISABLED
        return runCatching {
            val resources = PovCore.nativeDocumentResources(url, if (isTop) "" else top)
            JSONObject(AdblockContentScript.withTokens(resources))
                .put("enabled", true)
                .put("skipCountdown", manager.isSkipCountdownEnabled())
                .toString()
        }.getOrDefault(DISABLED)
    }

    @JavascriptInterface
    fun hiddenSelectors(queryJson: String): String =
        runCatching { PovCore.nativeHiddenSelectors(queryJson) }.getOrDefault("[]")

    /** True only for plain blocks; `$redirect` replacements are served by the interceptor. */
    @JavascriptInterface
    fun isBlocked(url: String, sourceUrl: String, type: String, method: String): Boolean =
        runCatching {
            PovCore.nativeCheckNetwork(url, sourceUrl, type, method)?.isEmpty() == true
        }.getOrDefault(false)

    private companion object {
        const val DISABLED = """{"enabled":false}"""
    }
}
