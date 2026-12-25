package com.pov.browser.extensions

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.mutableStateListOf
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Installs Chrome extensions into app storage and answers the scripts to run for a page.
 * One instance per process, so every profile and panel sees the same list.
 */
class ExtensionManager private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("pov_extensions", Context.MODE_PRIVATE)
    private val storagePrefs = appContext.getSharedPreferences("pov_extension_storage", Context.MODE_PRIVATE)
    private val root = File(appContext.filesDir, "extensions")
    private val loadedContents = ConcurrentHashMap<String, Map<String, String>>()
    private val pendingReplies = ConcurrentHashMap<String, (String, String) -> Unit>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val backgroundHosts = mutableMapOf<String, BackgroundHost>()

    /** Installed extensions in install order. Compose observes this list. */
    val extensions = mutableStateListOf<InstalledExtension>()

    /** Menu items registered by extension background scripts. Compose observes this list. */
    val contextMenus = mutableStateListOf<ExtensionContextMenu>()

    /** Filled by the active browser controller; read from background and popup bridges. */
    @Volatile
    var tabsProvider: (() -> List<ExtensionTab>)? = null

    @Volatile
    var openTab: ((String) -> Unit)? = null

    @Volatile
    var downloadRequest: ((String, String?) -> Unit)? = null

    @Volatile
    var popupRequest: ((String) -> Unit)? = null

    @Volatile
    var optionsRequest: ((String) -> Unit)? = null

    @Volatile
    var sidePanelRequest: ((String, String?) -> Unit)? = null

    @Volatile
    var scriptingRequest: ((ExtensionScriptingRequest) -> Unit)? = null

    private class BackgroundHost(val webView: WebView, val token: String)

    init {
        load()
    }

    suspend fun installFromUri(uri: Uri): Result<InstalledExtension> = runCatching {
        val bytes = withContext(Dispatchers.IO) {
            val stream = appContext.contentResolver.openInputStream(uri)
                ?: throw IOException("The file could not be opened")
            stream.use { Cws.readLimited(it, Crx.MAX_PACKAGE_BYTES) }
        }
        installBytes(bytes, cwsId = null, sourceUrl = uri.toString())
    }

    suspend fun installFromUrl(input: String): Result<InstalledExtension> = runCatching {
        val id = ExtensionPatterns.cwsId(input)
            ?: throw IllegalArgumentException("Not a Chrome Web Store link or extension id")
        val bytes = withContext(Dispatchers.IO) { Cws.download(id) }
        installBytes(bytes, cwsId = id, sourceUrl = "https://chromewebstore.google.com/detail/$id")
    }

    fun setEnabled(id: String, enabled: Boolean) {
        val index = extensions.indexOfFirst { it.id == id }
        if (index < 0) return
        extensions[index] = extensions[index].copy(enabled = enabled)
        persist()
        ensureBackgrounds()
    }

    fun remove(id: String) {
        val index = extensions.indexOfFirst { it.id == id }
        if (index >= 0) extensions.removeAt(index)
        loadedContents.remove(id)
        File(root, id).deleteRecursively()
        storagePrefs.edit().remove(id).apply()
        persist()
        ensureBackgrounds()
    }

    /** The JavaScript for [url] in the given page phase (document start, or the rest). */
    fun scriptFor(url: String, start: Boolean, token: String): String? {
        val installed = extensions.toList()
        if (installed.isEmpty()) return null
        val out = StringBuilder()
        for (extension in installed) {
            if (!extension.enabled) continue
            val parts = extension.scripts.filter { script ->
                ExtensionPatterns.matchesScript(script, url) &&
                    if (start) script.runAt == "document_start" else script.runAt != "document_start"
            }
            if (parts.isEmpty()) continue
            val files = contents(extension.id)
            val js = StringBuilder()
            val css = StringBuilder()
            for (part in parts) {
                for (path in part.js) {
                    val text = files[path] ?: continue
                    if (text.isNotBlank()) js.append(";\n").append(text)
                }
                for (path in part.css) {
                    val text = files[path] ?: continue
                    if (text.isNotBlank()) css.append(text).append('\n')
                }
            }
            if (js.isBlank() && css.isBlank()) continue
            out.append(ExtensionScripts.wrap(extension.id, token, js.toString(), css.toString()))
            out.append('\n')
        }
        return out.takeIf { it.isNotEmpty() }?.toString()
    }

    // ---- Extension storage bridge ----

    fun storageAll(id: String): String {
        if (extensions.none { it.id == id }) return "{}"
        return storagePrefs.getString(id, null) ?: "{}"
    }

    fun storageSet(id: String, valuesJson: String) {
        if (extensions.none { it.id == id } || valuesJson.length > MAX_STORAGE_BYTES) return
        runCatching {
            val current = JSONObject(storageAll(id))
            val incoming = JSONObject(valuesJson)
            val keys = incoming.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                current.put(key, incoming.get(key))
            }
            storagePrefs.edit().putString(id, current.toString()).apply()
        }
    }

    fun storageRemove(id: String, keysJson: String) {
        if (extensions.none { it.id == id }) return
        runCatching {
            val current = JSONObject(storageAll(id))
            val keys = JSONArray(keysJson)
            for (i in 0 until keys.length()) current.remove(keys.optString(i))
            storagePrefs.edit().putString(id, current.toString()).apply()
        }
    }

    // ---- Background scripts, context menus, tabs and downloads ----

    fun ensureBackgrounds() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post(::ensureBackgrounds)
            return
        }
        val wanted = extensions.filter { it.enabled && it.backgroundScripts.isNotEmpty() }.associateBy { it.id }
        for (id in backgroundHosts.keys.toList()) {
            if (id !in wanted) stopBackground(id)
        }
        for (extension in wanted.values) {
            if (extension.id !in backgroundHosts) startBackground(extension)
        }
    }

    private fun startBackground(extension: InstalledExtension) {
        val token = UUID.randomUUID().toString().replace("-", "")
        val webView = WebView(appContext)
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.allowFileAccess = false
        webView.settings.allowContentAccess = false
        webView.addJavascriptInterface(
            ExtensionHostBridge(this, extension.id, token) { requestId, responseJson ->
                webView.post {
                    webView.evaluateJavascript(
                        "window.__povDeliverReply&&window.__povDeliverReply(${JSONObject.quote(requestId)},${JSONObject.quote(responseJson)})",
                        null,
                    )
                }
            },
            ExtensionScripts.HOST_BRIDGE,
        )
        backgroundHosts[extension.id] = BackgroundHost(webView, token)
        webView.webViewClient = object : WebViewClient() {
            private var injected = false
            override fun onPageFinished(view: WebView, url: String?) {
                if (injected) return
                injected = true
                val files = contents(extension.id)
                val code = extension.backgroundScripts.mapNotNull { files[it] }.joinToString(";\n")
                if (code.isBlank()) return
                view.evaluateJavascript(ExtensionScripts.background(extension.id, token, code), null)
            }
        }
        webView.loadDataWithBaseURL(
            ExtensionScripts.baseUrl(extension.id),
            "<!doctype html><html><head></head><body></body></html>",
            "text/html",
            "utf-8",
            null,
        )
    }

    private fun stopBackground(id: String) {
        clearContextMenus(id)
        val host = backgroundHosts.remove(id) ?: return
        host.webView.removeJavascriptInterface(ExtensionScripts.HOST_BRIDGE)
        host.webView.stopLoading()
        host.webView.destroy()
    }

    fun createContextMenu(extensionId: String, propsJson: String) {
        val obj = runCatching { JSONObject(propsJson) }.getOrNull() ?: return
        val item = ExtensionContextMenu(
            extensionId = extensionId,
            id = obj.optString("id"),
            title = obj.optString("title"),
            parentId = if (obj.isNull("parentId")) null else obj.optString("parentId").takeIf { it.isNotEmpty() },
            documentUrlPatterns = jsonStrings(obj.optJSONArray("documentUrlPatterns")),
            contexts = jsonStrings(obj.optJSONArray("contexts")),
        )
        if (item.id.isEmpty()) return
        mainHandler.post {
            val index = contextMenus.indexOfFirst { it.extensionId == extensionId && it.id == item.id }
            if (index >= 0) contextMenus[index] = item else contextMenus.add(item)
        }
    }

    fun removeContextMenu(extensionId: String, itemId: String) {
        mainHandler.post {
            contextMenus.removeAll { it.extensionId == extensionId && (it.id == itemId || it.parentId == itemId) }
        }
    }

    fun clearContextMenus(extensionId: String) {
        mainHandler.post { contextMenus.removeAll { it.extensionId == extensionId } }
    }

    /** Leaf menu items that apply to [url]; parents only group their children. */
    fun menuItemsFor(url: String): List<ExtensionContextMenu> {
        val active = extensions.filter { it.enabled }.map { it.id }.toSet()
        val all = contextMenus.toList().filter { it.extensionId in active }
        val parentIds = all.mapNotNull { it.parentId }.toSet()
        return all.filter { item ->
            item.id !in parentIds &&
                (item.documentUrlPatterns.isEmpty() || item.documentUrlPatterns.any { ExtensionPatterns.matches(it, url) }) &&
                (item.contexts.isEmpty() || item.contexts.any { it == "all" || it == "page" })
        }
    }

    fun runContextMenu(extensionId: String, itemId: String, pageUrl: String) {
        mainHandler.post {
            val host = backgroundHosts[extensionId] ?: return@post
            host.webView.evaluateJavascript(
                "window.__povExtensionContextMenu&&window.__povExtensionContextMenu(" +
                    "${JSONObject.quote(itemId)},${JSONObject.quote(pageUrl)})",
                null,
            )
        }
    }

    fun sendMessage(
        extensionId: String,
        requestId: String,
        messageJson: String,
        originToken: String,
        deliver: (String, String) -> Unit,
    ) {
        pendingReplies[requestId] = deliver
        mainHandler.post {
            val host = backgroundHosts[extensionId]
            if (host == null || host.token == originToken) {
                pendingReplies.remove(requestId)
                deliver(requestId, "null")
                return@post
            }
            host.webView.evaluateJavascript(
                "window.__povExtensionMessageDispatch&&window.__povExtensionMessageDispatch(" +
                    "${JSONObject.quote(requestId)},${JSONObject.quote(messageJson)})",
                null,
            )
        }
    }

    fun deliverReply(requestId: String, responseJson: String) {
        val deliver = pendingReplies.remove(requestId) ?: return
        deliver(requestId, responseJson)
    }

    fun requestActionPopup(extensionId: String) {
        val handler = popupRequest
        mainHandler.post { handler?.invoke(extensionId) }
    }

    fun requestOptionsPage(extensionId: String) {
        val handler = optionsRequest
        mainHandler.post { handler?.invoke(extensionId) }
    }

    fun requestSidePanel(extensionId: String, path: String?) {
        val handler = sidePanelRequest
        mainHandler.post { handler?.invoke(extensionId, path?.takeIf { it.isNotBlank() }) }
    }

    /** Runs a `chrome.scripting` call in a browser tab. Only the tabId target is supported. */
    fun scripting(extensionId: String, requestJson: String) {
        val obj = runCatching { JSONObject(requestJson) }.getOrNull() ?: return
        val method = obj.optString("method")
        val tabId = obj.optJSONObject("target")?.optLong("tabId", -1L) ?: -1L
        if (tabId <= 0) return
        val files = jsonStrings(obj.optJSONArray("files"))
        val code = if (method == "executeScript") {
            if (files.isNotEmpty()) {
                files.mapNotNull { path ->
                    val file = extensionFile(extensionId, path) ?: return@mapNotNull null
                    if (file.length() > MAX_SCRIPT_BYTES) return@mapNotNull null
                    runCatching { file.readText() }.getOrNull()
                }.joinToString("\n;\n")
            } else {
                val func = if (obj.isNull("func")) null else obj.optString("func")
                if (func.isNullOrBlank()) "" else {
                    val args = obj.optJSONArray("args") ?: JSONArray()
                    "(" + func + ").apply(null, " + args.toString() + ")"
                }
            }
        } else {
            null
        }
        val css = if (method == "insertCSS") obj.optString("css").takeIf { it.isNotEmpty() } else null
        val request = ExtensionScriptingRequest(extensionId, method, tabId, code, css)
        val handler = scriptingRequest
        mainHandler.post { handler?.invoke(request) }
    }

    fun extensionDownload(url: String, filename: String): Long {
        if (!url.startsWith("https://") && !url.startsWith("http://")) return -1L
        val id = System.currentTimeMillis()
        val handler = downloadRequest
        mainHandler.post { handler?.invoke(url, filename.takeIf { it.isNotBlank() }) }
        return id
    }

    fun tabsQuery(queryJson: String): String {
        val query = runCatching { JSONObject(queryJson) }.getOrNull()
        val tabs = tabsProvider?.invoke().orEmpty()
        val activeOnly = query?.optBoolean("active", false) == true
        val out = JSONArray()
        for (tab in tabs) {
            if (activeOnly && !tab.active) continue
            out.put(
                JSONObject()
                    .put("id", tab.id)
                    .put("url", tab.url)
                    .put("title", tab.title)
                    .put("active", tab.active)
                    .put("windowId", 1),
            )
        }
        return out.toString()
    }

    fun tabsCreate(url: String): String {
        val handler = openTab
        mainHandler.post { handler?.invoke(url) }
        return JSONObject().put("id", -1).put("url", url).put("active", true).toString()
    }

    /** A file inside an installed extension, for popups serving their own resources. */
    fun extensionFile(id: String, relative: String): File? =
        ExtensionPackage.safePath(File(root, id), relative)

    private fun jsonStrings(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        val out = mutableListOf<String>()
        for (i in 0 until array.length()) {
            val value = array.optString(i)
            if (value.isNotEmpty()) out.add(value)
        }
        return out
    }

    // ---- Install and persistence ----

    private suspend fun installBytes(bytes: ByteArray, cwsId: String?, sourceUrl: String?): InstalledExtension {
        val extension = withContext(Dispatchers.IO) { doInstall(bytes, cwsId, sourceUrl) }
        val index = extensions.indexOfFirst { it.id == extension.id }
        if (index >= 0) extensions[index] = extension else extensions.add(extension)
        persist()
        ensureBackgrounds()
        return extension
    }

    private fun doInstall(bytes: ByteArray, cwsId: String?, sourceUrl: String?): InstalledExtension {
        require(bytes.size <= Crx.MAX_PACKAGE_BYTES) { "The extension is too large" }
        val zip = Crx.toZip(bytes)
        root.mkdirs()
        val temp = File(root, ".install-${System.nanoTime()}")
        try {
            ExtensionPackage.extract(zip, temp)
            val id = cwsId ?: ExtensionPatterns.generateId(bytes)
            val extension = ExtensionPackage.parse(temp, id, sourceUrl, System.currentTimeMillis())
            val dest = File(root, id)
            if (dest.exists()) dest.deleteRecursively()
            if (!temp.renameTo(dest)) {
                temp.copyRecursively(dest, overwrite = true)
                temp.deleteRecursively()
            }
            loadedContents.remove(id)
            return extension
        } finally {
            if (temp.exists()) temp.deleteRecursively()
        }
    }

    private fun contents(id: String): Map<String, String> = loadedContents.getOrPut(id) {
        val extension = extensions.firstOrNull { it.id == id } ?: return@getOrPut emptyMap()
        val dir = File(root, id)
        val map = mutableMapOf<String, String>()
        val paths = buildSet {
            for (script in extension.scripts) {
                addAll(script.js)
                addAll(script.css)
            }
            addAll(extension.backgroundScripts)
        }
        for (path in paths) {
            val file = ExtensionPackage.safePath(dir, path) ?: continue
            if (file.length() > MAX_SCRIPT_BYTES) continue
            runCatching { map[path] = file.readText() }
        }
        map
    }

    private fun persist() {
        val array = JSONArray()
        for (extension in extensions) array.put(toJson(extension))
        prefs.edit().putString(KEY_LIST, array.toString()).apply()
    }

    private fun load() {
        val raw = prefs.getString(KEY_LIST, null) ?: return
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val extension = runCatching { fromJson(obj) }.getOrNull() ?: continue
            val dir = File(root, extension.id)
            if (!dir.isDirectory) continue
            // Re-read the manifest so fields added in newer versions (background, popup, options) appear.
            val refreshed = runCatching {
                ExtensionPackage.parse(dir, extension.id, extension.sourceUrl, extension.installedAt)
            }.getOrNull()
            extensions.add(refreshed?.copy(enabled = extension.enabled) ?: extension)
        }
    }

    private fun toJson(extension: InstalledExtension): JSONObject {
        val scripts = JSONArray()
        for (script in extension.scripts) {
            scripts.put(
                JSONObject()
                    .put("matches", JSONArray(script.matches))
                    .put("excludeMatches", JSONArray(script.excludeMatches))
                    .put("js", JSONArray(script.js))
                    .put("css", JSONArray(script.css))
                    .put("runAt", script.runAt)
                    .put("allFrames", script.allFrames),
            )
        }
        return JSONObject()
            .put("id", extension.id)
            .put("name", extension.name)
            .put("version", extension.version)
            .put("description", extension.description)
            .put("enabled", extension.enabled)
            .put("scripts", scripts)
            .put("permissions", JSONArray(extension.permissions))
            .put("hasBackground", extension.hasBackground)
            .put("sourceUrl", extension.sourceUrl ?: JSONObject.NULL)
            .put("installedAt", extension.installedAt)
            .put("backgroundScripts", JSONArray(extension.backgroundScripts))
            .put("popupPath", extension.popupPath ?: JSONObject.NULL)
            .put("optionsPath", extension.optionsPath ?: JSONObject.NULL)
            .put("sidePanelPath", extension.sidePanelPath ?: JSONObject.NULL)
    }

    private fun fromJson(obj: JSONObject): InstalledExtension {
        val scripts = mutableListOf<ExtensionContentScript>()
        val rawScripts = obj.optJSONArray("scripts") ?: JSONArray()
        for (i in 0 until rawScripts.length()) {
            val item = rawScripts.optJSONObject(i) ?: continue
            scripts.add(
                ExtensionContentScript(
                    matches = stringList(item.optJSONArray("matches")),
                    excludeMatches = stringList(item.optJSONArray("excludeMatches")),
                    js = stringList(item.optJSONArray("js")),
                    css = stringList(item.optJSONArray("css")),
                    runAt = item.optString("runAt", "document_idle"),
                    allFrames = item.optBoolean("allFrames", false),
                ),
            )
        }
        return InstalledExtension(
            id = obj.getString("id"),
            name = obj.optString("name"),
            version = obj.optString("version"),
            description = obj.optString("description"),
            enabled = obj.optBoolean("enabled", true),
            scripts = scripts,
            permissions = stringList(obj.optJSONArray("permissions")),
            hasBackground = obj.optBoolean("hasBackground", false),
            sourceUrl = if (obj.isNull("sourceUrl")) null else obj.optString("sourceUrl"),
            installedAt = obj.optLong("installedAt"),
            backgroundScripts = stringList(obj.optJSONArray("backgroundScripts")),
            popupPath = if (obj.isNull("popupPath")) null else obj.optString("popupPath"),
            optionsPath = if (obj.isNull("optionsPath")) null else obj.optString("optionsPath"),
            sidePanelPath = if (obj.isNull("sidePanelPath")) null else obj.optString("sidePanelPath"),
        )
    }

    private fun stringList(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        val out = mutableListOf<String>()
        for (i in 0 until array.length()) {
            val value = array.optString(i)
            if (value.isNotEmpty()) out.add(value)
        }
        return out
    }

    companion object {
        private const val KEY_LIST = "installed"
        private const val MAX_STORAGE_BYTES = 256 * 1024
        private const val MAX_SCRIPT_BYTES = 2L * 1024 * 1024

        @Volatile
        private var instance: ExtensionManager? = null

        fun getInstance(context: Context): ExtensionManager =
            instance ?: synchronized(this) {
                instance ?: ExtensionManager(context.applicationContext).also { instance = it }
            }
    }
}

/** Bridge exposed to extension scripts; every call must carry the token of the tab. */
class ExtensionBridge(
    private val manager: ExtensionManager,
    private val token: String,
    private val deliver: (String, String) -> Unit,
) {
    @android.webkit.JavascriptInterface
    fun storageAll(token: String, id: String): String =
        if (token == this.token) manager.storageAll(id) else "{}"

    @android.webkit.JavascriptInterface
    fun storageSet(token: String, id: String, valuesJson: String) {
        if (token == this.token) manager.storageSet(id, valuesJson)
    }

    @android.webkit.JavascriptInterface
    fun storageRemove(token: String, id: String, keysJson: String) {
        if (token == this.token) manager.storageRemove(id, keysJson)
    }

    @android.webkit.JavascriptInterface
    fun sendMessage(token: String, id: String, requestId: String, messageJson: String) {
        if (token == this.token) manager.sendMessage(id, requestId, messageJson, this.token, deliver)
    }

    @android.webkit.JavascriptInterface
    fun log(token: String, id: String, message: String) {
        if (token == this.token) Log.w("PovExtensions", "$id: ${message.take(500)}")
    }
}
