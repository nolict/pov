package com.pov.browser.extensions

import android.net.Uri
import android.util.Log
import android.webkit.JavascriptInterface
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.io.FileInputStream

data class ExtensionContextMenu(
    val extensionId: String,
    val id: String,
    val title: String,
    val parentId: String?,
    val documentUrlPatterns: List<String>,
    val contexts: List<String>,
)

data class ExtensionTab(val id: Long, val url: String, val title: String, val active: Boolean)

data class ExtensionScriptingRequest(
    val extensionId: String,
    val method: String,
    val tabId: Long,
    val code: String?,
    val css: String?,
)

/** Serves extension files at https://pov-extension.invalid/<id>/... to pages and popup WebViews. */
internal fun serveExtensionAsset(manager: ExtensionManager, rawUrl: String): WebResourceResponse? {
    val uri = Uri.parse(rawUrl)
    if (uri.host != "pov-extension.invalid") return null
    val parts = uri.path.orEmpty().trimStart('/').split('/', limit = 2)
    if (parts.size < 2) return notFound()
    val id = parts[0]
    val path = parts[1]
    val file = manager.extensionFile(id, path) ?: return notFound()
    val extension = file.extension.lowercase()
    val mime = when (extension) {
        "html", "htm" -> "text/html"
        "js", "mjs" -> "application/javascript"
        "css" -> "text/css"
        "json" -> "application/json"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "gif" -> "image/gif"
        "svg" -> "image/svg+xml"
        "woff", "woff2" -> "font/woff2"
        "wasm" -> "application/wasm"
        else -> "application/octet-stream"
    }
    val encoding = if (
        mime.startsWith("text/") || mime.contains("javascript") || mime.endsWith("json") || mime.endsWith("svg+xml")
    ) {
        "utf-8"
    } else {
        null
    }
    return WebResourceResponse(
        mime,
        encoding,
        200,
        "OK",
        mapOf("Access-Control-Allow-Origin" to "*", "Cache-Control" to "no-store"),
        FileInputStream(file),
    )
}

private fun notFound(): WebResourceResponse = WebResourceResponse(
    "text/plain",
    "utf-8",
    404,
    "Not Found",
    mapOf("Access-Control-Allow-Origin" to "*"),
    ByteArrayInputStream(ByteArray(0)),
)

/** Bridge exposed to extension content scripts in a page tab. */
class ExtensionBridge(
    private val manager: ExtensionManager,
    private val token: String,
    private val deliver: (String, String) -> Unit,
) {
    @JavascriptInterface
    fun storageAll(token: String, id: String): String =
        if (token == this.token) manager.storageAll(id) else "{}"

    @JavascriptInterface
    fun storageSet(token: String, id: String, valuesJson: String) {
        if (token == this.token) manager.storageSet(id, valuesJson)
    }

    @JavascriptInterface
    fun storageRemove(token: String, id: String, keysJson: String) {
        if (token == this.token) manager.storageRemove(id, keysJson)
    }

    @JavascriptInterface
    fun i18nMessages(token: String, id: String): String =
        if (token == this.token) manager.i18nMessages(id) else "{}"

    @JavascriptInterface
    fun sendMessage(token: String, id: String, requestId: String, messageJson: String) {
        if (token == this.token) manager.sendRuntimeMessage(id, requestId, messageJson, this.token, deliver)
    }

    @JavascriptInterface
    fun tabReply(token: String, id: String, requestId: String, encoded: String) {
        if (token == this.token) manager.deliverTabReply(requestId, encoded)
    }

    @JavascriptInterface
    fun log(token: String, id: String, message: String) {
        if (token == this.token) Log.w("PovExtensions", "$id: ${message.take(500)}")
    }
}

/** Bridge for hidden background hosts and popup/options pages. */
class ExtensionHostBridge(
    private val manager: ExtensionManager,
    private val extensionId: String,
    private val token: String,
    private val deliver: (String, String) -> Unit = { _, _ -> },
    private val tabDeliver: (String, String) -> Unit = { _, _ -> },
) {
    @JavascriptInterface
    fun storageAll(token: String, id: String): String =
        if (token == this.token) manager.storageAll(id) else "{}"

    @JavascriptInterface
    fun storageSet(token: String, id: String, valuesJson: String) {
        if (token == this.token) manager.storageSet(id, valuesJson)
    }

    @JavascriptInterface
    fun storageRemove(token: String, id: String, keysJson: String) {
        if (token == this.token) manager.storageRemove(id, keysJson)
    }

    @JavascriptInterface
    fun i18nMessages(token: String, id: String): String =
        if (token == this.token) manager.i18nMessages(id) else "{}"

    @JavascriptInterface
    fun sendMessage(token: String, id: String, requestId: String, messageJson: String) {
        if (token == this.token) manager.sendRuntimeMessage(id, requestId, messageJson, this.token, deliver)
    }

    @JavascriptInterface
    fun backgroundReady(token: String, id: String) = manager.backgroundReady(id, token)

    @JavascriptInterface
    fun sendReply(token: String, id: String, requestId: String, responseJson: String) {
        if (token == this.token) manager.deliverRuntimeReply(requestId, responseJson)
    }

    @JavascriptInterface
    fun tabsSendMessage(token: String, id: String, requestId: String, tabId: Long, messageJson: String) {
        if (token == this.token) manager.sendTabMessage(id, requestId, tabId, messageJson, tabDeliver)
    }

    @JavascriptInterface
    fun contextMenuCreate(token: String, id: String, propsJson: String) {
        if (token == this.token) manager.createContextMenu(id, propsJson)
    }

    @JavascriptInterface
    fun contextMenuRemove(token: String, id: String, itemId: String) {
        if (token == this.token) manager.removeContextMenu(id, itemId)
    }

    @JavascriptInterface
    fun contextMenuRemoveAll(token: String, id: String) {
        if (token == this.token) manager.clearContextMenus(id)
    }

    @JavascriptInterface
    fun download(token: String, id: String, url: String, filename: String): Long =
        if (token == this.token) manager.extensionDownload(url, filename) else -1L

    @JavascriptInterface
    fun tabsQuery(token: String, id: String, queryJson: String): String =
        if (token == this.token) manager.tabsQuery(queryJson) else "[]"

    @JavascriptInterface
    fun tabsCreate(token: String, id: String, url: String): String =
        if (token == this.token) manager.tabsCreate(url) else "{}"

    @JavascriptInterface
    fun openActionPopup(token: String, id: String) {
        if (token == this.token) manager.requestActionPopup(id)
    }

    @JavascriptInterface
    fun openOptionsPage(token: String, id: String) {
        if (token == this.token) manager.requestOptionsPage(id)
    }

    @JavascriptInterface
    fun openSidePanel(token: String, id: String, path: String) {
        if (token == this.token) manager.requestSidePanel(id, path)
    }

    @JavascriptInterface
    fun scripting(token: String, id: String, requestJson: String) {
        if (token == this.token) manager.scripting(id, requestJson)
    }

    @JavascriptInterface
    fun log(token: String, id: String, message: String) {
        if (token == this.token) Log.w("PovExtensions", "$id: ${message.take(500)}")
    }
}
