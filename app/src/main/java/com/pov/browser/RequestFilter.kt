package com.pov.browser

import android.util.Base64
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import com.pov.browser.adblock.AdblockManager
import com.pov.browser.adblock.AdblockRequestClassifier
import com.pov.browser.adblock.SiteKey
import com.pov.browser.core.PovCore
import java.io.ByteArrayInputStream
import java.util.Locale

internal fun isWebUrl(url: String): Boolean =
    url.startsWith("http://") || url.startsWith("https://")

/** Main-frame 204 keeps the current page; subresource 403 stops the request before any network I/O. */
internal fun blockedSiteResponse(mainFrame: Boolean): WebResourceResponse = WebResourceResponse(
    "text/plain",
    "utf-8",
    if (mainFrame) 204 else 403,
    if (mainFrame) "No Content" else "Forbidden",
    mapOf("Cache-Control" to "no-store"),
    ByteArrayInputStream(ByteArray(0)),
)

/** Runs on background threads of the WebView. */
internal fun filterRequest(adblock: AdblockManager, request: WebResourceRequest, pageUrl: String?): WebResourceResponse? {
    val url = request.url?.toString() ?: return null
    if (!isWebUrl(url)) return null
    val headers = request.requestHeaders.orEmpty()
    fun header(name: String) =
        headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
    val referer = header("Referer") ?: header("Origin")
    val policyUrl = pageUrl ?: referer ?: url
    if (!adblock.isFilteringEnabledFor(policyUrl) || !adblock.awaitReady()) return null
    val method = (request.method ?: "GET").uppercase(Locale.ROOT)
    val decision = try {
        PovCore.nativeCheckNetwork(
            url,
            AdblockRequestClassifier.chooseSourceUrl(pageUrl, referer, url),
            AdblockRequestClassifier.classify(
                url,
                header("Accept"),
                header("Sec-Fetch-Dest"),
                method,
                isLinkPing = header("Ping-To") != null,
            ),
            method,
        )
    } catch (_: Throwable) {
        null
    } ?: return null
    return redirectResponse(decision, header("Origin")) ?: WebResourceResponse(
        "text/plain",
        "utf-8",
        403,
        "Forbidden",
        mapOf("Cache-Control" to "no-store"),
        ByteArrayInputStream(ByteArray(0)),
    )
}

/** Serves a `$redirect` replacement given as `data:<mime>;base64,<body>`. */
private fun redirectResponse(dataUrl: String, origin: String?): WebResourceResponse? {
    if (!dataUrl.startsWith("data:")) return null
    val body = runCatching {
        Base64.decode(dataUrl.substringAfter(";base64,"), Base64.DEFAULT)
    }.getOrNull() ?: return null
    val headers = buildMap {
        put("Cache-Control", "no-store")
        put("Cross-Origin-Resource-Policy", "cross-origin")
        put("Access-Control-Allow-Origin", origin ?: "*")
        if (origin != null) put("Access-Control-Allow-Credentials", "true")
    }
    val mime = dataUrl.removePrefix("data:").substringBefore(';')
    return WebResourceResponse(mime, "utf-8", 200, "OK", headers, ByteArrayInputStream(body))
}

/** Matches `$popup` and `$document` rules for a navigation to another site. */
internal fun isAdNavigation(url: String, sourceUrl: String): Boolean =
    SiteKey.fromUrl(url) != SiteKey.fromUrl(sourceUrl) &&
        runCatching { PovCore.nativeCheckNetwork(url, sourceUrl, "popup,document", "GET") }
            .getOrNull() != null


internal fun cleanUrl(url: String, sourceUrl: String?): String =
    runCatching { PovCore.nativeRewriteNavigation(url, sourceUrl.orEmpty()) }.getOrNull() ?: url
