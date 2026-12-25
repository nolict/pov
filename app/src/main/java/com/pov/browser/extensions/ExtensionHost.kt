package com.pov.browser.extensions

import android.util.Log
import android.webkit.JavascriptInterface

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

/** Bridge for hidden background hosts and popup pages. */
class ExtensionHostBridge(
    private val manager: ExtensionManager,
    private val extensionId: String,
    private val token: String,
    private val deliver: (String, String) -> Unit = { _, _ -> },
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
    fun sendMessage(token: String, id: String, requestId: String, messageJson: String) {
        if (token == this.token) manager.sendMessage(id, requestId, messageJson, this.token, deliver)
    }

    @JavascriptInterface
    fun sendReply(token: String, id: String, requestId: String, responseJson: String) {
        if (token == this.token) manager.deliverReply(requestId, responseJson)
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
    fun tabsQuery(token: String, id: String, queryJson: String): String =
        if (token == this.token) manager.tabsQuery(queryJson) else "[]"

    @JavascriptInterface
    fun tabsCreate(token: String, id: String, url: String): String =
        if (token == this.token) manager.tabsCreate(url) else "{}"

    @JavascriptInterface
    fun log(token: String, id: String, message: String) {
        if (token == this.token) Log.w("PovExtensions", "$id: ${message.take(500)}")
    }
}
