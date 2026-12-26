package com.pov.browser.extensions

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Installs extension packages from the remote store, keeps them on disk, and runs their
 * background scripts in hidden WebViews. All extension-specific behaviour lives in the
 * packages; the APK only carries this generic engine.
 */
class ExtensionManager private constructor(private val appContext: Context) {
    private val root = File(appContext.filesDir, "extensions")
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences("pov_extensions", Context.MODE_PRIVATE)
    private val storagePrefs: SharedPreferences =
        appContext.getSharedPreferences("pov_extension_storage", Context.MODE_PRIVATE)
    private val loadedMessages = ConcurrentHashMap<String, String>()
    private val loadedContents = ConcurrentHashMap<String, MutableMap<String, String>>()
    private val pendingRuntimeReplies = ConcurrentHashMap<String, (String, String) -> Unit>()
    private val pendingTabReplies = ConcurrentHashMap<String, (String, String) -> Unit>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val backgroundHosts = mutableMapOf<String, BackgroundHost>()

    /** Installed extensions, sorted by name. Compose observes this list. */
    val installed = mutableStateListOf<PovExtension>()

    /** Store catalog. Compose observes these. */
    var store = mutableStateListOf<StoreEntry>()
    var storeLoading by mutableStateOf(false)
        private set
    var storeError by mutableStateOf<String?>(null)
        private set
    var storeFetchedAt by mutableStateOf(0L)
        private set
    val installing = mutableStateMapOf<String, Boolean>()

    /** Context menus registered by background scripts. */
    val contextMenus = mutableStateListOf<ExtensionContextMenu>()

    /** Filled by the active browser controller. */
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

    @Volatile
    var tabMessageRequest: ((Long, String, String, String) -> Unit)? = null

    private class BackgroundHost(val webView: WebView, val token: String) {
        var ready = false
        val queued = mutableListOf<Pair<String, String>>()
    }

    /** Called by the background page once its scripts finished executing. */
    fun backgroundReady(extensionId: String, token: String) {
        mainHandler.post {
            val host = backgroundHosts[extensionId] ?: return@post
            if (host.token != token || host.ready) return@post
            host.ready = true
            val pending = host.queued.toList()
            host.queued.clear()
            for ((requestId, messageJson) in pending) dispatchToBackground(host, requestId, messageJson)
        }
    }

    private fun dispatchToBackground(host: BackgroundHost, requestId: String, messageJson: String) {
        host.webView.evaluateJavascript(
            "window.__povExtensionMessageDispatch&&window.__povExtensionMessageDispatch(" +
                "${JSONObject.quote(requestId)},${JSONObject.quote(messageJson)})",
            null,
        )
    }

    init {
        load()
    }

    // ---- Installed state ----

    private fun load() {
        val dirs = root.listFiles()?.filter { it.isDirectory }.orEmpty()
        val list = mutableListOf<PovExtension>()
        for (dir in dirs) {
            val enabled = prefs.getBoolean("enabled_${dir.name}", true)
            PovExtensionFormat.parse(dir, enabled)?.let(list::add)
        }
        installed.clear()
        installed.addAll(list.sortedBy { it.name.lowercase() })
    }

    fun extension(id: String): PovExtension? = installed.firstOrNull { it.id == id }

    fun extensionFile(id: String, relative: String): File? =
        PovExtensionFormat.safePath(File(root, id), relative)

    fun contents(id: String, paths: List<String>): Map<String, String> {
        val dir = File(root, id)
        val cache = loadedContents.getOrPut(id) { ConcurrentHashMap() }
        val out = mutableMapOf<String, String>()
        for (path in paths) {
            val text = cache[path] ?: run {
                val file = PovExtensionFormat.safePath(dir, path) ?: return@run null
                if (file.length() > PovExtensionFormat.MAX_FILE_BYTES) return@run null
                runCatching { file.readText() }.getOrNull()?.also { cache[path] = it }
            }
            if (text != null) out[path] = text
        }
        return out
    }

    fun contentScriptsFor(url: String): List<PovExtension> = installed.filter { extension ->
        extension.enabled && extension.contentScripts.any { script ->
            script.matches.any { PovExtensionFormat.matches(it, url) } &&
                script.excludeMatches.none { PovExtensionFormat.matches(it, url) }
        }
    }

    fun setEnabled(id: String, enabled: Boolean) {
        val index = installed.indexOfFirst { it.id == id }
        if (index < 0) return
        prefs.edit().putBoolean("enabled_$id", enabled).apply()
        installed[index] = installed[index].copy(enabled = enabled)
        ensureBackgrounds()
    }

    fun remove(id: String) {
        val index = installed.indexOfFirst { it.id == id }
        if (index < 0) return
        installed.removeAt(index)
        File(root, id).deleteRecursively()
        storagePrefs.edit().remove(id).apply()
        prefs.edit().remove("enabled_$id").apply()
        loadedContents.remove(id)
        loadedMessages.remove(id)
        ensureBackgrounds()
    }

    // ---- Store ----

    suspend fun refreshStore(): Boolean = withContext(Dispatchers.IO) {
        storeLoading = true
        storeError = null
        try {
            val body = httpGet(STORE_URL).toString(Charsets.UTF_8)
            val json = JSONObject(body)
            val entries = mutableListOf<StoreEntry>()
            val array = json.optJSONArray("extensions") ?: JSONArray()
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val id = obj.optString("id").trim()
                val version = obj.optString("version").trim()
                val pkg = obj.optString("package").trim()
                if (id.isEmpty() || version.isEmpty() || pkg.isEmpty()) continue
                entries.add(
                    StoreEntry(
                        id = id,
                        name = obj.optString("name", id),
                        version = version,
                        description = obj.optString("description"),
                        author = obj.optString("author"),
                        packageUrl = URI(STORE_URL).resolve(pkg).toString(),
                        sha256 = obj.optString("sha256"),
                        minEngineVersion = obj.optInt("minEngineVersion", 1),
                        premium = obj.optBoolean("premium", false),
                    ),
                )
            }
            store.clear()
            store.addAll(entries)
            storeFetchedAt = System.currentTimeMillis()
            true
        } catch (e: Exception) {
            storeError = e.message ?: "Could not load the extension store"
            false
        } finally {
            storeLoading = false
        }
    }

    suspend fun install(entry: StoreEntry): Result<PovExtension> {
        installing[entry.id] = true
        return try {
            val extension = withContext(Dispatchers.IO) { downloadAndInstall(entry) }
            withContext(Dispatchers.Main) {
                val index = installed.indexOfFirst { it.id == extension.id }
                if (index >= 0) {
                    installed[index] = extension
                    stopBackground(extension.id)
                } else {
                    installed.add(extension)
                }
                installed.sortBy { it.name.lowercase() }
                prefs.edit().putBoolean("enabled_${extension.id}", true).apply()
                ensureBackgrounds()
            }
            Result.success(extension)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            installing[entry.id] = false
        }
    }

    private fun downloadAndInstall(entry: StoreEntry): PovExtension {
        if (entry.minEngineVersion > PovExtensionFormat.ENGINE_VERSION) {
            error("Needs engine ${entry.minEngineVersion}; update Pov")
        }
        val bytes = httpGet(entry.packageUrl)
        if (entry.sha256.isNotBlank() && !PovExtensionFormat.sha256(bytes).equals(entry.sha256, ignoreCase = true)) {
            error("Package checksum mismatch")
        }
        val temp = File(root, "${entry.id}.tmp")
        PovExtensionFormat.unzip(bytes, temp).getOrThrow()
        val parsed = PovExtensionFormat.parse(temp, true) ?: run {
            temp.deleteRecursively()
            error("Invalid extension manifest")
        }
        if (parsed.id != entry.id) {
            temp.deleteRecursively()
            error("Package id does not match the store")
        }
        if (parsed.minEngineVersion > PovExtensionFormat.ENGINE_VERSION) {
            temp.deleteRecursively()
            error("Needs engine ${parsed.minEngineVersion}; update Pov")
        }
        val target = File(root, entry.id)
        if (target.exists()) target.deleteRecursively()
        if (!temp.renameTo(target)) {
            temp.copyRecursively(target, overwrite = true)
            temp.deleteRecursively()
        }
        loadedContents.remove(entry.id)
        loadedMessages.remove(entry.id)
        return parsed
    }

    /** Installs newer versions of every installed extension; returns how many changed. */
    suspend fun checkUpdates(): Int {
        if (store.isEmpty() && !refreshStore()) return 0
        var updated = 0
        for (extension in installed.toList()) {
            val entry = store.firstOrNull { it.id == extension.id } ?: continue
            if (compareVersions(entry.version, extension.version) > 0) {
                if (install(entry).isSuccess) updated++
            }
        }
        return updated
    }

    fun updateFor(extension: PovExtension): StoreEntry? =
        store.firstOrNull { it.id == extension.id && compareVersions(it.version, extension.version) > 0 }

    // ---- Background hosts ----

    fun ensureBackgrounds() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post(::ensureBackgrounds)
            return
        }
        val wanted = installed.filter { it.enabled && it.background != null }.associateBy { it.id }
        for (id in backgroundHosts.keys.toList()) {
            if (id !in wanted) stopBackground(id)
        }
        for (extension in wanted.values) {
            if (extension.id !in backgroundHosts) startBackground(extension)
        }
    }

    private fun startBackground(extension: PovExtension) {
        val script = extension.background ?: return
        val code = contents(extension.id, listOf(script))[script] ?: return
        val token = UUID.randomUUID().toString().replace("-", "")
        val webView = WebView(appContext)
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.allowFileAccess = false
        webView.settings.allowContentAccess = false
        webView.addJavascriptInterface(
            ExtensionHostBridge(
                this,
                extension.id,
                token,
                deliver = { requestId, responseJson ->
                    webView.post {
                        webView.evaluateJavascript(
                            "window.__povDeliverReply&&window.__povDeliverReply(${JSONObject.quote(requestId)},${JSONObject.quote(responseJson)})",
                            null,
                        )
                    }
                },
                tabDeliver = { requestId, encoded ->
                    webView.post {
                        webView.evaluateJavascript(
                            "window.__povDeliverTabReply&&window.__povDeliverTabReply(${JSONObject.quote(requestId)},${JSONObject.quote(encoded)})",
                            null,
                        )
                    }
                },
            ),
            ExtensionScripts.HOST_BRIDGE,
        )
        backgroundHosts[extension.id] = BackgroundHost(webView, token)
        val baseUrl = ExtensionScripts.baseUrl(extension.id)
        webView.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(consoleMessage: android.webkit.ConsoleMessage): Boolean {
                Log.w(
                    "PovExtensions",
                    "bg ${extension.id}: ${consoleMessage.message()} (${consoleMessage.sourceId()}:${consoleMessage.lineNumber()})",
                )
                return true
            }
        }
        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest,
            ): WebResourceResponse? = serveExtensionAsset(this@ExtensionManager, request.url.toString())
        }
        val readyCall = ";window.__povExtensionInstalled&&window.__povExtensionInstalled();window.__povExtensionReady&&window.__povExtensionReady();"
        val html = buildString {
            append("<!doctype html><html><head><meta charset=\"utf-8\"></head><body>")
            append("<script>").append(ExtensionScripts.hostShim(extension.id, token, baseUrl)).append("</script>")
            if (extension.backgroundModule) {
                append("<script type=\"module\">import ")
                    .append(JSONObject.quote(script.removePrefix("/")))
                    .append(readyCall).append("</script>")
            } else {
                append("<script>").append(code).append(readyCall).append("</script>")
            }
            append("</body></html>")
        }
        webView.loadDataWithBaseURL(baseUrl, html, "text/html", "utf-8", null)
    }

    private fun stopBackground(id: String) {
        clearContextMenus(id)
        val host = backgroundHosts.remove(id) ?: return
        host.webView.removeJavascriptInterface(ExtensionScripts.HOST_BRIDGE)
        host.webView.stopLoading()
        host.webView.destroy()
    }

    // ---- Messaging and runtime hooks ----

    fun sendRuntimeMessage(
        extensionId: String,
        requestId: String,
        messageJson: String,
        originToken: String,
        deliver: (String, String) -> Unit,
    ) {
        pendingRuntimeReplies[requestId] = deliver
        mainHandler.post {
            val host = backgroundHosts[extensionId]
            if (host == null || host.token == originToken) {
                pendingRuntimeReplies.remove(requestId)
                deliver(requestId, "null")
                return@post
            }
            if (!host.ready) {
                host.queued.add(requestId to messageJson)
                mainHandler.postDelayed({
                    if (pendingRuntimeReplies.remove(requestId) != null) deliver(requestId, "null")
                }, 8000)
            } else {
                dispatchToBackground(host, requestId, messageJson)
            }
        }
    }

    fun deliverRuntimeReply(requestId: String, responseJson: String) {
        val deliver = pendingRuntimeReplies.remove(requestId) ?: return
        deliver(requestId, responseJson)
    }

    fun sendTabMessage(
        extensionId: String,
        requestId: String,
        tabId: Long,
        messageJson: String,
        deliver: (String, String) -> Unit,
    ) {
        pendingTabReplies[requestId] = deliver
        mainHandler.post {
            val handler = tabMessageRequest
            if (handler == null) {
                pendingTabReplies.remove(requestId)
                deliver(requestId, "__NO_LISTENER__")
            } else {
                handler(tabId, extensionId, requestId, messageJson)
            }
        }
    }

    fun deliverTabReply(requestId: String, encoded: String) {
        val deliver = pendingTabReplies.remove(requestId) ?: return
        deliver(requestId, encoded)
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
        val code = if (method == "executeScript") {
            val files = jsonStrings(obj.optJSONArray("files"))
            if (files.isNotEmpty()) {
                val map = contents(extensionId, files)
                files.mapNotNull { map[it] }.joinToString("\n;\n")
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

    fun tabsQuery(queryJson: String): String {
        val query = runCatching { JSONObject(queryJson) }.getOrNull()
        val tabs = tabsProvider?.invoke().orEmpty()
        val activeOnly = query?.optBoolean("active", false) == true
        val wantedId = if (query?.has("id") == true) query.optLong("id", -1L) else null
        val out = JSONArray()
        for (tab in tabs) {
            if (activeOnly && !tab.active) continue
            if (wantedId != null && tab.id != wantedId) continue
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

    fun extensionDownload(url: String, filename: String): Long {
        if (!url.startsWith("https://") && !url.startsWith("http://")) return -1L
        val id = System.currentTimeMillis()
        val handler = downloadRequest
        mainHandler.post { handler?.invoke(url, filename.takeIf { it.isNotBlank() }) }
        return id
    }

    // ---- Context menus ----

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

    fun menuItemsFor(url: String): List<ExtensionContextMenu> {
        val enabled = installed.filter { it.enabled }.map { it.id }.toSet()
        val all = contextMenus.toList().filter { it.extensionId in enabled }
        val parentIds = all.mapNotNull { it.parentId }.toSet()
        return all.filter { item ->
            item.id !in parentIds &&
                (item.documentUrlPatterns.isEmpty() ||
                    item.documentUrlPatterns.any { PovExtensionFormat.matches(it, url) }) &&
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

    // ---- Extension storage and i18n ----

    fun storageAll(id: String): String = storagePrefs.getString(id, "{}") ?: "{}"

    @Synchronized
    fun storageSet(id: String, valuesJson: String) {
        val current = runCatching { JSONObject(storageAll(id)) }.getOrNull() ?: JSONObject()
        val values = runCatching { JSONObject(valuesJson) }.getOrNull() ?: return
        for (key in values.keys()) current.put(key, values.opt(key))
        storagePrefs.edit().putString(id, current.toString()).apply()
    }

    @Synchronized
    fun storageRemove(id: String, keysJson: String) {
        val current = runCatching { JSONObject(storageAll(id)) }.getOrNull() ?: return
        val keys = runCatching { JSONArray(keysJson) }.getOrNull() ?: return
        for (i in 0 until keys.length()) current.remove(keys.optString(i))
        storagePrefs.edit().putString(id, current.toString()).apply()
    }

    fun i18nMessages(id: String): String = loadedMessages.getOrPut(id) {
        val extension = extension(id) ?: return@getOrPut "{}"
        val dir = File(root, id)
        val candidates = buildList {
            extension.defaultLocale?.let(::add)
            add("en")
            add("en_US")
        }
        for (locale in candidates) {
            val file = PovExtensionFormat.safePath(dir, "_locales/$locale/messages.json")
            if (file != null) return@getOrPut runCatching { file.readText() }.getOrDefault("{}")
        }
        "{}"
    }

    private fun jsonStrings(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        val out = mutableListOf<String>()
        for (i in 0 until array.length()) {
            val value = array.optString(i)
            if (value.isNotEmpty()) out.add(value)
        }
        return out
    }

    private fun httpGet(url: String): ByteArray {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "PovBrowser")
            setRequestProperty("Accept", "application/json, application/octet-stream, */*")
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) error("HTTP $code")
            return connection.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                var total = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > PovExtensionFormat.MAX_PACKAGE_BYTES) error("Response too large")
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        const val STORE_URL = "https://raw.githubusercontent.com/nolict/pov-extension/main/store.json"

        @Volatile
        private var instance: ExtensionManager? = null

        fun getInstance(context: Context): ExtensionManager =
            instance ?: synchronized(this) {
                instance ?: ExtensionManager(context.applicationContext).also { instance = it }
            }

        fun compareVersions(a: String, b: String): Int {
            val left = a.split('.').map { it.toIntOrNull() ?: 0 }
            val right = b.split('.').map { it.toIntOrNull() ?: 0 }
            for (i in 0 until maxOf(left.size, right.size)) {
                val l = left.getOrElse(i) { 0 }
                val r = right.getOrElse(i) { 0 }
                if (l != r) return l.compareTo(r)
            }
            return 0
        }
    }
}
