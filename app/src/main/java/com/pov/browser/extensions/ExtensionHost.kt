package com.pov.browser.extensions

import android.annotation.SuppressLint
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.pov.browser.BrowserController
import com.pov.browser.R
import com.pov.browser.toast
import java.io.IOException
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** An extension the user may install; [old] is set when an update asks for more than the installed version. */
class ExtensionOffer(val extension: ExtensionPackage, val old: InstalledExtension?)

/** Runs the extensions of one profile: their scripts in pages, their panel and their background script. */
class ExtensionHost(private val activity: ComponentActivity, profileId: String, private val browser: BrowserController) {
    private val store = ExtensionStore(ExtensionStore.folder(activity, profileId))
    private val source = ExtensionSource()
    private val main = Handler(Looper.getMainLooper())
    private val scope: CoroutineScope = MainScope()

    /** One thread, so that writes land in the order they were made. */
    private val disk = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    /** Without worlds of their own, pages could change what an extension does; then there are no extensions. */
    val supported by lazy {
        WebViewFeature.isFeatureSupported(WebViewFeature.JS_INJECTION_IN_FRAME_AND_WORLD) &&
            WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
    }

    val installed = mutableStateListOf<InstalledExtension>().apply { addAll(store.load()) }
    private var themeOwner: String? = null
    var theme by mutableStateOf<ExtensionTheme?>(null)
        private set
    val capture = PageCapture(activity, browser)

    // ---- Installing ----

    var offer by mutableStateOf<ExtensionOffer?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var problem by mutableStateOf<String?>(null)
        private set

    init {
        store.settings.optJSONObject("theme")?.let { saved ->
            val owner = saved.optString("id")
            if (enabled(owner) != null) {
                themeOwner = owner
                theme = runCatching { ExtensionTheme.parse(saved.getJSONObject("colors")) }.getOrNull()
            }
        }
    }

    fun forgetProblem() {
        problem = null
    }

    fun look(input: String) {
        val repo = repoOf(input)
        if (repo == null) {
            problem = activity.getString(R.string.extension_repo_invalid)
            return
        }
        work {
            val found = withContext(Dispatchers.IO) { source.download(repo) }
            val old = installed.firstOrNull { it.id == found.manifest.id }
            when {
                old != null && !old.repo.equals(repo, ignoreCase = true) ->
                    problem = activity.getString(R.string.extension_other_source, found.manifest.name, old.repo)
                old != null && !asksMore(found.manifest, old.manifest) -> install(found)
                else -> offer = ExtensionOffer(found, old)
            }
        }
    }

    fun accept() {
        val accepted = offer ?: return
        offer = null
        work { install(accepted.extension) }
    }

    fun decline() {
        offer = null
    }

    private fun work(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        problem = null
        scope.launch {
            try {
                action()
            } catch (_: NoRelease) {
                problem = activity.getString(R.string.extension_no_release)
            } catch (e: InvalidExtension) {
                problem = activity.getString(R.string.extension_invalid, e.message)
            } catch (_: IOException) {
                problem = activity.getString(R.string.extension_failed)
            } finally {
                busy = false
            }
        }
    }

    private suspend fun install(found: ExtensionPackage) {
        val old = installed.firstOrNull { it.id == found.manifest.id }
        val oldTheme = theme.takeIf { old != null && themeOwner == old.id }
        old?.let(::stop)
        val new = try {
            withContext(disk) { store.install(found, enabled = old?.enabled ?: true) }
        } catch (e: IOException) {
            old?.takeIf { it.enabled }?.let(::start)
            throw e
        }
        icons.keys.removeAll { it.first == new.id }
        put(new)
        if (new.enabled) start(new)
        // An update changes only the theme that came with the extension, not one the user chose in it.
        if (old != null) useTheme(new.id, if (oldTheme == old.manifest.theme) oldTheme?.let { new.manifest.theme } else oldTheme)
        activity.toast(activity.getString(R.string.extension_installed, new.manifest.name, new.manifest.version))
    }

    fun setEnabled(extension: InstalledExtension, enabled: Boolean) {
        if (extension.enabled == enabled) return
        val changed = extension.copy(enabled = enabled)
        put(changed)
        write { store.save(changed) }
        if (enabled) {
            start(changed)
        } else {
            stop(extension)
            reloadIfTouched(extension)
        }
    }

    fun remove(extension: InstalledExtension) {
        stop(extension)
        if (extension.enabled) reloadIfTouched(extension)
        installed.removeAll { it.id == extension.id }
        data.remove(extension.id)
        icons.keys.removeAll { it.first == extension.id }
        savedTimers.remove(extension.id)
        write { store.remove(extension.id) }
    }

    private fun put(extension: InstalledExtension) {
        val index = installed.indexOfFirst { it.id == extension.id }
        if (index < 0) installed.add(extension) else installed[index] = extension
    }

    private fun write(action: () -> Unit) {
        scope.launch(disk) { runCatching(action) }
    }

    private fun checkForUpdates() {
        val settings = store.settings
        val now = System.currentTimeMillis()
        if (installed.isEmpty() || now - settings.optLong("checked") in 0 until UPDATE_CHECK_MS) return
        scope.launch {
            for (extension in installed.toList()) {
                val latest = withContext(Dispatchers.IO) { runCatching { source.manifest(extension.repo) }.getOrNull() } ?: continue
                val current = installed.firstOrNull { it.id == extension.id } ?: continue
                if (latest.id != current.id || !isNewer(latest.version, current.manifest.version)) continue
                val changed = current.copy(latest = latest.version)
                put(changed)
                write { store.save(changed) }
            }
            changeSettings { it.put("checked", now) }
        }
    }

    private fun changeSettings(change: (JSONObject) -> Unit) = write { store.settings = store.settings.also(change) }

    // ---- Running ----

    /** Once the WebView may be used. */
    fun onWebStarted() {
        if (!supported) return
        for (extension in installed) if (extension.enabled) resumeTimers(extension.id)
        checkForUpdates()
    }

    fun dispose() {
        scope.cancel()
        disk.close()
        main.removeCallbacksAndMessages(null)
        backgrounds.keys.toList().forEach(::sleep)
        capture.dispose()
    }

    private fun enabled(id: String): InstalledExtension? = installed.firstOrNull { it.id == id && it.enabled }

    /** After installing, updating or turning on. */
    private fun start(extension: InstalledExtension) {
        for ((tabId, view) in pages) inject(tabId, view, extension)
        extension.manifest.theme?.let { useTheme(extension.id, it) }
        resumeTimers(extension.id)
        // It may want to set timers.
        if (extension.manifest.background != null) wake(extension)
        reloadIfTouched(extension)
    }

    private fun stop(extension: InstalledExtension) {
        val id = extension.id
        scripts.remove(id)
        for ((tabId, view) in pages) {
            handlers.remove(tabId to id)?.let { handler ->
                handler.remove()
                WebViewCompat.removeWebMessageListener(view, WebViewCompat.getExecutionWorld(view, id), PORT)
            }
            contentPorts.remove(tabId to id)
        }
        if (openPanel?.id == id) closePanel()
        sleep(id)
        timers.keys.filter { it.first == id }.forEach { key -> timers.remove(key)?.let(main::removeCallbacks) }
        if (themeOwner == id) useTheme(null, null)
    }

    private fun reloadIfTouched(extension: InstalledExtension) {
        val touches = extension.manifest.script != null || extension.manifest.style != null
        if (touches && extension.manifest.matches(browser.activeTab?.url)) browser.reload()
    }

    // ---- Pages ----

    private val pages = mutableMapOf<Long, WebView>()
    private val handlers = mutableMapOf<Pair<Long, String>, ScriptHandler>()
    private val contentPorts = mutableMapOf<Pair<Long, String>, JavaScriptReplyProxy>()

    /** What runs in pages, by extension; built when it is first needed. */
    private val scripts = mutableMapOf<String, String>()
    private val runtime by lazy { asset("runtime.js") }

    internal fun asset(name: String): String = activity.assets.open("extensions/$name").bufferedReader().use { it.readText() }

    /** Before the first page of the tab is loaded. */
    fun attach(tabId: Long, view: WebView) {
        if (!supported) return
        pages[tabId] = view
        for (extension in installed) if (extension.enabled) inject(tabId, view, extension)
    }

    fun detach(tabId: Long) {
        pages.remove(tabId)
        handlers.keys.removeAll { it.first == tabId }
        contentPorts.keys.removeAll { it.first == tabId }
    }

    private fun inject(tabId: Long, view: WebView, extension: InstalledExtension) {
        val manifest = extension.manifest
        if (manifest.script == null && manifest.style == null) return
        val id = extension.id
        val script = scripts[id] ?: (runCatching { contentScript(manifest) }.getOrNull() ?: return).also { scripts[id] = it }
        val origins = if (manifest.everySite) setOf("*") else manifest.matches.flatMapTo(mutableSetOf()) { it.originRules }
        val world = WebViewCompat.getExecutionWorld(view, id)
        WebViewCompat.addWebMessageListener(view, PORT, origins, world) { from, message, _, isMainFrame, reply ->
            if (isMainFrame && pages[tabId] === from) receive(Port(id, Place.CONTENT, tabId, reply), message.data)
        }
        handlers[tabId to id] = WebViewCompat.addJavaScriptOnEvent(view, script, WebViewCompat.INJECTION_EVENT_DOCUMENT_END, origins, world)
    }

    private fun contentScript(manifest: ExtensionManifest): String {
        val patterns = JSONArray(manifest.matches.map { it.regex })
        val style = manifest.style?.let { JSONObject.quote(store.read(manifest.id, it)) }
        val script = manifest.script?.let { store.read(manifest.id, it) }.orEmpty()
        // A constructed style sheet, as pages may forbid all others.
        return """
            |(() => {
            |  const url = location.href.split('#')[0];
            |  if (top !== self || !$patterns.some((pattern) => new RegExp(pattern).test(url))) return;
            |  globalThis.pov = ${makePov(manifest, Place.CONTENT)};
            |  const css = $style;
            |  if (css === null) return;
            |  const sheet = new CSSStyleSheet();
            |  sheet.replaceSync(css);
            |  document.adoptedStyleSheets = [...document.adoptedStyleSheets, sheet];
            |})();
            |if (globalThis.pov) (() => {
            |
        """.trimMargin() + script + "\n})();"
    }

    private fun makePov(manifest: ExtensionManifest, place: Place): String {
        val info = JSONObject().put("id", manifest.id).put("version", manifest.version).put("apiVersion", API_VERSION)
        return "(\n$runtime\n)($PORT, '${place.name.lowercase()}', $info)"
    }

    fun onPageLoaded(tabId: Long, url: String, title: String) {
        for (extension in installed.toList()) {
            if (!extension.enabled || !extension.manifest.wakesOnPage || !extension.manifest.matches(url)) continue
            tellBackground(extension, event("page", JSONObject().put("url", url).put("title", title).put("active", tabId == browser.activeTabId)))
        }
    }

    // ---- Menus ----

    /** By extension and version, as an update may bring another one. */
    private val icons = mutableMapOf<Pair<String, String>, ImageBitmap?>()

    /** Null when the extension has no picture of its own, or none that can be read. */
    fun iconOf(extension: InstalledExtension): ImageBitmap? = icons.getOrPut(extension.id to extension.manifest.version) {
        extension.manifest.icon?.let { file -> runCatching { store.readBytes(extension.id, file) }.getOrNull() }?.let(::decodeIcon)
    }

    fun menuItems(place: MenuPlace): List<Pair<InstalledExtension, ExtensionMenuItem>> = installed.filter { it.enabled }
        .flatMap { extension -> extension.manifest.menu.filter { place in it.places }.map { extension to it } }

    /** Whether something would answer on the open page. */
    fun canClick(extension: InstalledExtension, item: ExtensionMenuItem): Boolean =
        item.opensPanel || extension.manifest.background != null || (extension.manifest.script != null && extension.manifest.matches(browser.activeTab?.url))

    fun click(extension: InstalledExtension, item: ExtensionMenuItem, link: String? = null, image: String? = null) {
        if (item.opensPanel) showPanel(extension)
        val event = event("menu", JSONObject().put("id", item.id).put("url", browser.activeTab?.url).putOpt("linkUrl", link).putOpt("imageUrl", image))
        val port = contentPorts[browser.activeTabId to extension.id]?.takeIf { extension.manifest.matches(browser.activeTab?.url) }
        port?.postMessage(event.toString())
        if (extension.manifest.background != null) tellBackground(extension, event)
        if (port == null && !item.opensPanel && extension.manifest.background == null) activity.toast(R.string.extension_not_ready)
    }

    // ---- Panels ----

    var openPanel by mutableStateOf<InstalledExtension?>(null)
        private set
    private var panelPort: JavaScriptReplyProxy? = null

    private fun showPanel(extension: InstalledExtension) {
        if (extension.manifest.panel != null) openPanel = extension
    }

    fun closePanel() {
        openPanel = null
    }

    fun createPanelView(extension: InstalledExtension): WebView {
        panelPort = null
        return extensionView(extension, Place.PANEL) {
            if (openPanel?.id == extension.id) closePanel()
        }
    }

    // ---- Background scripts ----

    private class Background(val view: WebView) {
        var port: JavaScriptReplyProxy? = null
        val waiting = mutableListOf<String>()
    }

    private val backgrounds = mutableMapOf<String, Background>()
    private val sleeps = mutableMapOf<String, Runnable>()

    private fun wake(extension: InstalledExtension): Background {
        val background = backgrounds.getOrPut(extension.id) { Background(extensionView(extension, Place.BACKGROUND) { sleep(extension.id) }) }
        stayAwake(extension.id)
        return background
    }

    private fun stayAwake(id: String) {
        sleeps.remove(id)?.let(main::removeCallbacks)
        sleeps[id] = Runnable { sleep(id) }.also { main.postDelayed(it, BACKGROUND_IDLE_MS) }
    }

    private fun sleep(id: String) {
        sleeps.remove(id)?.let(main::removeCallbacks)
        backgrounds.remove(id)?.view?.destroy()
    }

    private fun tellBackground(extension: InstalledExtension, event: JSONObject) {
        if (!supported) return
        val background = wake(extension)
        background.port?.postMessage(event.toString()) ?: background.waiting.add(event.toString())
    }

    /** A page of the extension itself. It has no way into the network. */
    @SuppressLint("SetJavaScriptEnabled")
    private fun extensionView(extension: InstalledExtension, place: Place, onGone: () -> Unit): WebView {
        val view = WebView(activity)
        browser.useProfile(view)
        view.settings.apply {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            blockNetworkLoads = true
        }
        val origin = extensionOrigin(extension.id)
        WebViewCompat.addWebMessageListener(view, PORT, setOf(origin)) { from, message, _, isMainFrame, reply ->
            val current = if (place == Place.PANEL) openPanel?.id == extension.id else backgrounds[extension.id]?.view === from
            if (isMainFrame && current) receive(Port(extension.id, place, null, reply), message.data)
        }
        view.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse =
                runCatching { answer(extension.manifest, place, request.url.toString().removePrefix("$origin/")) }.getOrNull()
                    ?: WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), "".byteInputStream())

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                main.post(onGone)
                return true
            }
        }
        view.loadUrl("$origin/")
        return view
    }

    /** Runs on a thread of the WebView. */
    private fun answer(manifest: ExtensionManifest, place: Place, path: String): WebResourceResponse? {
        val background = manifest.background
        val (type, body) = when {
            path.isEmpty() -> "text/html" to "<!doctype html><script>globalThis.pov = ${makePov(manifest, place)};</script>" +
                if (place == Place.PANEL) store.read(manifest.id, checkNotNull(manifest.panel)) else "<script src=\"$background\"></script>"
            place == Place.BACKGROUND && path == background -> "text/javascript" to store.read(manifest.id, background)
            else -> return null
        }
        return WebResourceResponse(type, "utf-8", 200, "OK", mapOf("Content-Security-Policy" to PAGE_POLICY), body.byteInputStream())
    }

    // ---- Calls ----

    private enum class Place { CONTENT, PANEL, BACKGROUND }

    private class Port(val extension: String, val place: Place, val tabId: Long?, val reply: JavaScriptReplyProxy)

    private class Question(val extension: String, var left: Int, val respond: (Any?) -> Unit)

    private val questions = mutableMapOf<Long, Question>()
    private var lastQuestion = 0L

    private fun event(name: String, data: Any?): JSONObject = JSONObject().put("event", name).put("data", data ?: JSONObject.NULL)

    private fun receive(port: Port, text: String?) {
        val extension = enabled(port.extension) ?: return
        if (text == null || text.length > MAX_MESSAGE) return
        val message = runCatching { JSONObject(text) }.getOrNull() ?: return
        if (port.place == Place.BACKGROUND) stayAwake(extension.id)
        when {
            message.has("ready") -> onReady(port)
            message.has("answer") -> onAnswer(extension.id, message.optLong("answer"), message.opt("value"))
            message.has("call") -> {
                val number = message.optLong("call")
                fun respond(value: Any?) = port.reply.postMessage(JSONObject().put("call", number).put("value", value ?: JSONObject.NULL).toString())
                fun fail(reason: String) = port.reply.postMessage(JSONObject().put("call", number).put("error", reason).toString())
                try {
                    run(extension, port, message.optString("api"), message.optJSONObject("args") ?: JSONObject(), ::respond, ::fail)
                } catch (e: InvalidExtension) {
                    fail(e.message.orEmpty())
                } catch (e: JSONException) {
                    fail(e.message.orEmpty())
                }
            }
        }
    }

    private fun onReady(port: Port) {
        when (port.place) {
            Place.CONTENT -> contentPorts[checkNotNull(port.tabId) to port.extension] = port.reply
            Place.PANEL -> panelPort = port.reply
            Place.BACKGROUND -> backgrounds[port.extension]?.let { background ->
                background.port = port.reply
                background.waiting.forEach(port.reply::postMessage)
                background.waiting.clear()
            }
        }
    }

    private fun run(extension: InstalledExtension, port: Port, api: String, args: JSONObject, respond: (Any?) -> Unit, fail: (String) -> Unit) {
        val group = api.substringBefore('.')
        val permission = when (group) {
            "timer" -> ExtensionPermission.BACKGROUND
            else -> ExtensionPermission.entries.firstOrNull { it.key == group }
        }
        if (permission != null && permission !in extension.manifest.permissions) return fail("Missing permission: ${permission.key}")
        when (api) {
            "message.send" -> ask(extension, port, args.opt("data"), respond)
            "panel.open" -> {
                if (port.place == Place.CONTENT && port.tabId != browser.activeTabId) return fail("The tab is not open")
                showPanel(extension)
                respond(null)
            }
            "panel.close" -> {
                if (openPanel?.id == extension.id) closePanel()
                respond(null)
            }
            "theme.set" -> {
                useTheme(extension.id, ExtensionTheme.parse(args))
                respond(null)
            }
            "theme.reset" -> {
                if (themeOwner == extension.id) useTheme(null, null)
                respond(null)
            }
            "storage.get" -> respond(dataOf(extension.id).opt(args.getString("key")))
            "storage.keys" -> respond(JSONArray(dataOf(extension.id).keys().asSequence().toList()))
            "storage.set" -> changeData(extension.id, args.getString("key"), args.opt("value"), respond, fail)
            "storage.remove" -> changeData(extension.id, args.getString("key"), null, respond, fail)
            "timer.set" -> {
                setTimer(extension.id, args.getString("name"), args.getDouble("seconds"), args.optBoolean("repeat"))
                respond(null)
            }
            "timer.clear" -> {
                clearTimer(extension.id, args.getString("name"))
                respond(null)
            }
            "capture.screen", "capture.page", "capture.area" -> {
                if (port.place != Place.CONTENT || port.tabId != browser.activeTabId) return fail("Only the open page can be captured")
                val area = if (api == "capture.area") PageArea.parse(args) else null
                capture.start(port.reply, asset("capture.js"), wholePage = api == "capture.page", area, respond, fail)
            }
            else -> fail("Unknown call: $api")
        }
    }

    /** Asks the other parts of the extension; the first answer that is not empty counts. */
    private fun ask(extension: InstalledExtension, from: Port, data: Any?, respond: (Any?) -> Unit) {
        val id = ++lastQuestion
        val message = event("message", data).put("answer", id)
        val direct = listOfNotNull(
            contentPorts[browser.activeTabId to extension.id].takeIf { from.place != Place.CONTENT },
            panelPort.takeIf { from.place != Place.PANEL && openPanel?.id == extension.id },
        )
        val background = from.place != Place.BACKGROUND && extension.manifest.background != null
        val count = direct.size + if (background) 1 else 0
        if (count == 0) return respond(null)
        questions[id] = Question(extension.id, count, respond)
        // A page that was left meanwhile never answers.
        main.postDelayed({ questions.remove(id)?.respond?.invoke(null) }, ANSWER_MS)
        direct.forEach { it.postMessage(message.toString()) }
        if (background) tellBackground(extension, message)
    }

    private fun onAnswer(extension: String, id: Long, value: Any?) {
        val question = questions[id]?.takeIf { it.extension == extension } ?: return
        question.left--
        if (value == null && question.left > 0) return
        questions.remove(id)
        question.respond(value)
    }

    // ---- Themes ----

    private fun useTheme(owner: String?, colors: ExtensionTheme?) {
        themeOwner = owner.takeIf { colors != null }
        theme = colors
        val saved = if (owner == null || colors == null) null else JSONObject().put("id", owner).put("colors", colors.toJson())
        changeSettings { if (saved == null) it.remove("theme") else it.put("theme", saved) }
    }

    // ---- Data ----

    private val data = mutableMapOf<String, JSONObject>()

    private fun dataOf(id: String): JSONObject = data.getOrPut(id) { store.data(id) }

    private fun changeData(id: String, key: String, value: Any?, respond: (Any?) -> Unit, fail: (String) -> Unit) {
        val changed = JSONObject(dataOf(id).toString())
        // JSONObject.put with null removes the key.
        changed.put(key, value)
        if (changed.toString().length > MAX_DATA) return fail("The storage is full: at most 1 MB")
        data[id] = changed
        scope.launch {
            val saved = withContext(disk) { runCatching { store.saveData(id, changed) } }
            if (saved.isSuccess) respond(null) else fail("Could not save")
        }
    }

    // ---- Timers ----

    private val timers = mutableMapOf<Pair<String, String>, Runnable>()
    private val savedTimers = mutableMapOf<String, JSONObject>()

    private fun timersOf(id: String): JSONObject = savedTimers.getOrPut(id) { store.timers(id) }

    private fun saveTimers(id: String) {
        val copy = JSONObject(timersOf(id).toString())
        write { store.saveTimers(id, copy) }
    }

    private fun resumeTimers(id: String) {
        if (enabled(id)?.manifest?.background == null) return
        for (name in timersOf(id).keys().asSequence().toList()) schedule(id, name)
    }

    private fun setTimer(id: String, name: String, seconds: Double, repeat: Boolean) {
        if (seconds.isNaN() || seconds < MIN_TIMER_SECONDS || seconds > MAX_TIMER_SECONDS) {
            throw InvalidExtension("A timer needs $MIN_TIMER_SECONDS to $MAX_TIMER_SECONDS seconds")
        }
        val all = timersOf(id)
        if (!all.has(name) && all.length() >= MAX_TIMERS) throw InvalidExtension("At most $MAX_TIMERS timers")
        val ms = (seconds * 1000).toLong()
        all.put(name, JSONObject().put("at", System.currentTimeMillis() + ms).put("every", if (repeat) ms else 0))
        saveTimers(id)
        schedule(id, name)
    }

    private fun clearTimer(id: String, name: String) {
        timers.remove(id to name)?.let(main::removeCallbacks)
        timersOf(id).remove(name)
        saveTimers(id)
    }

    private fun schedule(id: String, name: String) {
        timers.remove(id to name)?.let(main::removeCallbacks)
        val at = timersOf(id).optJSONObject(name)?.optLong("at") ?: return
        val fire = Runnable { fire(id, name) }
        timers[id to name] = fire
        main.postDelayed(fire, (at - System.currentTimeMillis()).coerceIn(0, MAX_TIMER_SECONDS * 1000L))
    }

    private fun fire(id: String, name: String) {
        val extension = enabled(id) ?: return
        val timer = timersOf(id).optJSONObject(name) ?: return
        val every = timer.optLong("every")
        if (every > 0) {
            timer.put("at", System.currentTimeMillis() + every)
            saveTimers(id)
            schedule(id, name)
        } else {
            clearTimer(id, name)
        }
        tellBackground(extension, event("timer", JSONObject().put("name", name)))
    }

    private companion object {
        const val PORT = "povPort"
        const val MAX_MESSAGE = 2 shl 20
        const val MAX_DATA = 1 shl 20
        const val ANSWER_MS = 30_000L
        const val BACKGROUND_IDLE_MS = 30_000L
        const val UPDATE_CHECK_MS = 24 * 60 * 60 * 1000L
        const val MAX_TIMERS = 10
        const val MIN_TIMER_SECONDS = 30
        const val MAX_TIMER_SECONDS = 7 * 24 * 60 * 60
        const val PAGE_POLICY = "default-src 'none'; script-src 'self' 'unsafe-inline'; style-src 'unsafe-inline'; img-src data: blob:; " +
            "media-src data: blob:; font-src data:; form-action 'none'; base-uri 'none'; webrtc 'block'"
    }
}

/** Reads only as many pixels as are shown, however large the picture says it is. */
internal fun decodeIcon(bytes: ByteArray): ImageBitmap? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    options.inSampleSize = (maxOf(options.outWidth, options.outHeight) / ICON_PX).coerceAtLeast(1)
    options.inJustDecodeBounds = false
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
}

private const val ICON_PX = 192

/** An address that no server can have. */
internal fun extensionOrigin(id: String): String = "https://$id.pov-extension.invalid"

/** Whether [new] wants anything the user did not agree to for [old]. */
internal fun asksMore(new: ExtensionManifest, old: ExtensionManifest): Boolean =
    (new.permissions - old.permissions).isNotEmpty() ||
        (!old.everySite && new.matches.any { match -> old.matches.none { it.text == match.text } })
