package com.pov.browser

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.webkit.WebView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pov.browser.extensions.ExtensionBridge
import com.pov.browser.extensions.ExtensionManager
import com.pov.browser.extensions.ExtensionScriptingRequest
import com.pov.browser.extensions.ExtensionScripts
import com.pov.browser.extensions.ExtensionTab
import com.pov.browser.extensions.PovExtension
import com.pov.browser.extensions.PovExtensionFormat
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Connects the installed extensions with the pages of one browser; not [enabled] where nothing is kept. */
class PageExtensions(
    private val activity: Activity,
    private val extensions: ExtensionManager,
    private val enabled: Boolean,
    private val tabs: () -> List<ExtensionTab>,
    private val views: Map<Long, WebView>,
    private val openTab: (String) -> Unit,
    private val download: (String, String?) -> Unit,
) {
    /** The popup, options or side panel page of an extension shown over the browser. */
    var page by mutableStateOf<ExtensionPage?>(null)
        private set
    private val tokens = mutableMapOf<Long, String>()
    private val extendedUrls = mutableMapOf<Long, String>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val extensionTabsProvider: () -> List<ExtensionTab> = { tabs() }
    private val extensionOpenTab: (String) -> Unit = { url ->
        when {
            isWebUrl(url) || url == HOME_PAGE -> openTab(url)
            else -> runCatching {
                activity.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }
    private val extensionDownloadHandler: (String, String?) -> Unit = { url, name ->
        download(url, name)
    }
    private val extensionPopupHandler: (String) -> Unit = { id ->
        extensions.extension(id)?.takeIf { it.popup != null }?.let(::openPopup)
    }
    private val extensionOptionsHandler: (String) -> Unit = { id ->
        extensions.extension(id)?.takeIf { it.options != null }?.let(::openOptions)
    }
    private val extensionSidePanelHandler: (String, String?) -> Unit = { id, path ->
        val extension = extensions.extension(id)
        val target = path?.takeIf { it.startsWith("http") || extensions.extensionFile(id, path) != null }
            ?: extension?.sidePanel
        if (extension != null && target != null) {
            page = ExtensionPage(extension.id, extension.name, target)
        }
    }
    private val extensionScriptingHandler: (ExtensionScriptingRequest) -> Unit = { runScripting(it) }
    private val extensionTabMessageHandler: (Long, String, String, String) -> Unit = { tabId, extensionId, requestId, messageJson ->
        deliverTabMessage(tabId, extensionId, requestId, messageJson)
    }

    fun start() {
        if (!enabled) return
        extensions.tabsProvider = extensionTabsProvider
        extensions.openTab = extensionOpenTab
        extensions.downloadRequest = extensionDownloadHandler
        extensions.popupRequest = extensionPopupHandler
        extensions.optionsRequest = extensionOptionsHandler
        extensions.sidePanelRequest = extensionSidePanelHandler
        extensions.scriptingRequest = extensionScriptingHandler
        extensions.tabMessageRequest = extensionTabMessageHandler
        extensions.ensureBackgrounds()
        scope.launch {
            extensions.refreshStore()
            extensions.checkUpdates()
        }
    }

    /** Gives the pages of a tab their way to the extensions. */
    fun install(tabId: Long, webView: WebView) {
        if (!enabled) return
        val token = UUID.randomUUID().toString().replace("-", "")
        tokens[tabId] = token
        webView.addJavascriptInterface(
            ExtensionBridge(extensions, token) { requestId, responseJson ->
                webView.post {
                    webView.evaluateJavascript(
                        "window.__povDeliverReply&&window.__povDeliverReply(${JSONObject.quote(requestId)},${JSONObject.quote(responseJson)})",
                        null,
                    )
                }
            },
            ExtensionScripts.BRIDGE,
        )
    }

    fun reload() {
        if (!enabled) return
        extendedUrls.clear()
        for (webView in views.values) webView.reload()
    }

    fun openPopup(extension: PovExtension) {
        val path = extension.popup ?: return
        page = ExtensionPage(extension.id, extension.name, path)
    }

    fun openOptions(extension: PovExtension) {
        val path = extension.options ?: return
        page = ExtensionPage(extension.id, extension.name, path)
    }

    fun openSidePanel(extension: PovExtension) {
        val path = extension.sidePanel ?: return
        page = ExtensionPage(extension.id, extension.name, path)
    }

    fun openAction(extension: PovExtension) {
        if (extension.popup != null) openPopup(extension) else openSidePanel(extension)
    }

    fun closePage() {
        page = null
    }

    fun inject(tabId: Long, webView: WebView, url: String) {
        if (!enabled || !isWebUrl(url)) return
        if (extendedUrls[tabId] == url) return
        val token = tokens[tabId] ?: return
        val matching = extensions.contentScriptsFor(url)
        if (matching.isEmpty()) return
        extendedUrls[tabId] = url
        for (extension in matching) {
            val blocks = extension.contentScripts.filter { script ->
                script.matches.any { PovExtensionFormat.matches(it, url) } &&
                    script.excludeMatches.none { PovExtensionFormat.matches(it, url) }
            }
            if (blocks.isEmpty()) continue
            val jsPaths = blocks.flatMap { it.js }.distinct()
            val cssPaths = blocks.flatMap { it.css }.distinct()
            val files = extensions.contents(extension.id, jsPaths + cssPaths)
            val js = jsPaths.mapNotNull { files[it] }.joinToString("\n;\n")
            val css = cssPaths.mapNotNull { files[it] }.joinToString("\n")
            if (js.isBlank() && css.isBlank()) continue
            webView.evaluateJavascript(ExtensionScripts.wrap(extension.id, token, js, css), null)
        }
    }

    private fun runScripting(request: ExtensionScriptingRequest) {
        val view = views[request.tabId] ?: return
        val token = tokens[request.tabId] ?: return
        when (request.method) {
            "executeScript" -> {
                val code = request.code?.takeIf { it.isNotBlank() } ?: return
                view.evaluateJavascript(ExtensionScripts.wrap(request.extensionId, token, code, ""), null)
            }
            "insertCSS" -> {
                val css = request.css ?: return
                val styleId = JSONObject.quote("pov-ext-css-" + request.extensionId)
                view.evaluateJavascript(
                    "(function(){var s=document.getElementById($styleId);" +
                        "if(!s){s=document.createElement('style');s.id=$styleId;(document.head||document.documentElement).appendChild(s);}" +
                        "s.textContent=${JSONObject.quote(css)};})();",
                    null,
                )
            }
            "removeCSS" -> {
                val styleId = JSONObject.quote("pov-ext-css-" + request.extensionId)
                view.evaluateJavascript("(function(){var s=document.getElementById($styleId);if(s)s.remove();})();", null)
            }
        }
    }

    private fun deliverTabMessage(tabId: Long, extensionId: String, requestId: String, messageJson: String) {
        val view = views[tabId]
        val token = tokens[tabId]
        if (view == null || token == null) {
            extensions.deliverTabReply(requestId, "__NO_LISTENER__")
            return
        }
        val js = "(function(){if(window.__povExtensionTabMessage){" +
            "window.__povExtensionTabMessage(${JSONObject.quote(requestId)},${JSONObject.quote(messageJson)});" +
            "}else{try{PovExtensionBridge.tabReply(${JSONObject.quote(token)},${JSONObject.quote(extensionId)}," +
            "${JSONObject.quote(requestId)},'__NO_LISTENER__');}catch(e){}}})();"
        view.evaluateJavascript(js, null)
    }

    fun dispose() {
        scope.cancel()
        if (!enabled) return
        if (extensions.tabsProvider === extensionTabsProvider) extensions.tabsProvider = null
        if (extensions.openTab === extensionOpenTab) extensions.openTab = null
        if (extensions.downloadRequest === extensionDownloadHandler) extensions.downloadRequest = null
        if (extensions.popupRequest === extensionPopupHandler) extensions.popupRequest = null
        if (extensions.optionsRequest === extensionOptionsHandler) extensions.optionsRequest = null
        if (extensions.sidePanelRequest === extensionSidePanelHandler) extensions.sidePanelRequest = null
        if (extensions.scriptingRequest === extensionScriptingHandler) extensions.scriptingRequest = null
        if (extensions.tabMessageRequest === extensionTabMessageHandler) extensions.tabMessageRequest = null
    }
}
