package com.pov.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.app.DownloadManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.ComponentCallbacks2
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.util.Base64
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.HttpAuthHandler
import android.webkit.JavascriptInterface
import android.webkit.MimeTypeMap
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.ServiceWorkerClient
import android.webkit.ServiceWorkerController
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.children
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.ScriptHandler
import androidx.webkit.WebStorageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.pov.browser.adblock.AdblockBridge
import com.pov.browser.adblock.AdblockContentScript
import com.pov.browser.adblock.AdblockManager
import com.pov.browser.adblock.AdblockRequestClassifier
import com.pov.browser.adblock.AdblockUpdateWorker
import com.pov.browser.adblock.PopupDecision
import com.pov.browser.adblock.PopupPolicy
import com.pov.browser.adblock.SiteKey
import com.pov.browser.core.PovCore
import com.pov.browser.download.DownloadNotifications
import com.pov.browser.download.DownloadRecord
import com.pov.browser.download.DownloadState
import com.pov.browser.download.Downloads
import com.pov.browser.download.HttpRules
import com.pov.browser.external.ExternalApps
import com.pov.browser.external.ExternalLinkDecision
import com.pov.browser.external.ExternalLinkPolicy
import com.pov.browser.extensions.ExtensionBridge
import com.pov.browser.extensions.ExtensionManager
import com.pov.browser.extensions.ExtensionScriptingRequest
import com.pov.browser.extensions.ExtensionScripts
import com.pov.browser.extensions.ExtensionTab
import com.pov.browser.extensions.PovExtension
import com.pov.browser.extensions.PovExtensionFormat
import com.pov.browser.extensions.serveExtensionAsset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import kotlin.coroutines.resume
import kotlin.math.sqrt
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

const val HOME_PAGE = "pov://home"

/** Height of the floating bottom bar, in dp, without the navigation bar. */
const val BOTTOM_BAR_DP = 68

data class BrowserTab(
    val id: Long,
    val url: String,
    val title: String = "",
    val loading: Boolean = false,
    val progress: Int = 0,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val pinned: Boolean = false,
    /** The tab this one was opened from; it may be closed by now. */
    val openerId: Long? = null,
    /** The first page of this tab was opened from its home page, which is not in the WebView's history. */
    val fromHome: Boolean = false,
)

internal enum class BackStep { PAGE, HOME, OPENER, LEAVE }

/** Where the back button leads from [tab]; LEAVE lets Android close the app. */
internal fun backStep(tab: BrowserTab, tabs: List<BrowserTab>): BackStep = when {
    tab.canGoBack -> BackStep.PAGE
    tab.fromHome -> BackStep.HOME
    tabs.any { it.id == tab.openerId } -> BackStep.OPENER
    else -> BackStep.LEAVE
}

/** Tabs closed in the deck in that order, kept for undo; [placeholderId] is the home tab opened in their place. */
data class ClosedTabs(
    val tabs: List<IndexedValue<BrowserTab>>,
    val activeId: Long,
    val pictures: Map<Long, Bitmap> = emptyMap(),
    val placeholderId: Long? = null,
)

/** Puts [closed] back in reverse, so that every index is right again when it is used. */
internal fun <T> reinsertClosed(tabs: MutableList<T>, closed: List<IndexedValue<T>>) {
    for ((index, tab) in closed.asReversed()) tabs.add(index.coerceAtMost(tabs.size), tab)
}

/** A popup held back until the user chooses to open it. */
data class BlockedPopup(val id: Long, val url: String)

/** An extension page shown over the browser: its popup, options page or side panel. */
data class ExtensionPage(val extensionId: String, val title: String, val path: String)

/** A link to another app that was stopped; [label] names the app when it is known. */
data class BlockedAppLink(val id: Long, val intent: Intent, val label: String?)

/** A download waiting for the user to confirm it. */
data class PendingDownload(
    val url: String,
    val pageUrl: String?,
    val fileName: String,
    val mimeType: String?,
    val userAgent: String?,
    val size: Long,
    /** An unfinished download this link may continue. */
    val continues: DownloadRecord?,
    /** Already here, because the page made the file itself. */
    val file: File? = null,
)

data class DownloadItem(
    val id: Long,
    val title: String,
    val status: Int,
    val mimeType: String?,
    val contentUri: String?,
)

/**
 * With [webApp] this runs one installed site beside the browser of the same profile. That browser owns the
 * tabs, history and bookmarks, so an app never writes them.
 */
@SuppressLint("SetJavaScriptEnabled")
class BrowserController(
    private val activity: ComponentActivity,
    private val profile: BrowserProfile,
    private val webApp: WebApp? = null,
) {
    val incognito: Boolean = profile.incognito
    private val keepsNothing = incognito || webApp != null
    private val store = BrowserStore(activity.applicationContext, profile.id)
    // These start the WebView, so nothing may use them before the first frame.
    private val webProfile by lazy { Profiles.get(activity).webProfile(profile) }
    private val cookies by lazy { webProfile?.cookieManager ?: CookieManager.getInstance() }
    private var webStarted = false
    private val webViews = mutableMapOf<Long, WebView>()
    private val translationExecutor = Executors.newFixedThreadPool(3)
    private val iconExecutor = Executors.newSingleThreadExecutor()

    /** Apart from [iconExecutor], so that a slow site does not hold up the saved icons. */
    private val iconFetcher = Executors.newFixedThreadPool(3)
    private val translationSessions = mutableMapOf<Long, TranslationSession>()
    private val translationStates = mutableStateMapOf<Long, TranslationUiState>()
    private val detectionGenerations = mutableMapOf<Long, Long>()
    private val baseUserAgents = mutableMapOf<Long, String>()
    private val mainFrameErrors = mutableSetOf<Long>()
    private val httpErrors = mutableMapOf<Long, Int>()
    /** Where the page of a tab last asked to go, which a redirect changes before the page is there. */
    private val requestedUrls = mutableMapOf<Long, String>()
    @Volatile private var disposed = false
    private val tabPageUrls = ConcurrentHashMap<Long, String>()
    private val tabLoadGenerations = ConcurrentHashMap<Long, Long>()
    private val tabScriptlets = mutableMapOf<Long, TabScriptlets>()
    /** Windows opened by a page that have no address yet, keyed by their future tab id. */
    private val pendingPopups = mutableMapOf<Long, PendingPopup>()
    private val loadCounter = AtomicLong(0L)
    private var host: PageFrame? = null

    /** Where pages play on while another tab stack is on the screen. */
    private var parking: PageFrame? = null

    /** The history and scroll position of pages whose WebView may be or is gone. */
    private val savedPages = mutableMapOf<Long, Bundle>()
    private val lastCrash = mutableMapOf<Long, Long>()

    /** Whether the user can see this browser; a page that was lost meanwhile is loaded on return. */
    private var visible = true
    private val memoryCallbacks = object : ComponentCallbacks2 {
        // Android 14 and later no longer send RUNNING_CRITICAL.
        @Suppress("DEPRECATION")
        override fun onTrimMemory(level: Int) {
            if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND || level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) {
                releaseHiddenPages()
            }
        }

        override fun onConfigurationChanged(newConfig: Configuration) = Unit

        @Deprecated("Android calls onTrimMemory as well")
        override fun onLowMemory() = Unit
    }
    // Controllers of one profile share its permissions, which are kept by tab.
    private var nextId = firstTabId.also { firstTabId += 1L shl 32 }
    private var nextPromptId = 1L
    val adblock: AdblockManager = AdblockManager.getInstance(activity)
    val extensions: ExtensionManager = ExtensionManager.getInstance(activity)
    private val tabExtensionTokens = mutableMapOf<Long, String>()
    private val tabExtendedUrls = mutableMapOf<Long, String>()
    private val extensionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val extensionTabsProvider: () -> List<ExtensionTab> = {
        tabs.map { ExtensionTab(it.id, it.url, it.title, it.id == activeTabId) }
    }
    private val extensionOpenTab: (String) -> Unit = { url ->
        when {
            isWebUrl(url) || url == HOME_PAGE -> newTab(url)
            else -> runCatching {
                activity.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }
    private val extensionDownloadHandler: (String, String?) -> Unit = { url, name ->
        offerExtensionDownload(url, name)
    }
    private val extensionPopupHandler: (String) -> Unit = { id ->
        extensions.extension(id)?.takeIf { it.popup != null }?.let(::openExtensionPopup)
    }
    private val extensionOptionsHandler: (String) -> Unit = { id ->
        extensions.extension(id)?.takeIf { it.options != null }?.let(::openExtensionOptions)
    }
    private val extensionSidePanelHandler: (String, String?) -> Unit = { id, path ->
        val extension = extensions.extension(id)
        val target = path?.takeIf { it.startsWith("http") || extensions.extensionFile(id, path) != null }
            ?: extension?.sidePanel
        if (extension != null && target != null) {
            extensionPage = ExtensionPage(extension.id, extension.name, target)
        }
    }
    private val extensionScriptingHandler: (ExtensionScriptingRequest) -> Unit = { runExtensionScripting(it) }
    private val extensionTabMessageHandler: (Long, String, String, String) -> Unit = { tabId, extensionId, requestId, messageJson ->
        deliverTabMessage(tabId, extensionId, requestId, messageJson)
    }

    private var chosenTranslateTarget by mutableStateOf(
        if (incognito) null else store.loadTranslateTarget()?.takeIf(::isSupportedLanguage),
    )
    val translateTarget: String get() = chosenTranslateTarget ?: defaultTranslateTarget()

    val tabs = mutableStateListOf<BrowserTab>()
    var activeTabId by mutableLongStateOf(0L)
        private set
    val history = mutableStateListOf<HistoryEntry>()
    val bookmarks = mutableStateListOf<Bookmark>()
    private val thumbnails = mutableStateMapOf<Long, Bitmap>()
    private val tabIcons = mutableStateMapOf<Long, Bitmap>()
    private val siteIcons = mutableStateMapOf<String, Bitmap>()
    private val requestedSiteIcons = mutableSetOf<String>()
    val downloads: Downloads = Downloads.getInstance(activity)
    val externalApps = ExternalApps(activity)
    val searchSuggestions = SearchSuggestions(activity)
    val links = PageLinks(activity)
    val readerSettings = ReaderSettings(activity)

    /** The article shown in reader mode. */
    var reader by mutableStateOf<ReaderArticle?>(null)
        private set
    var blockedAppLink by mutableStateOf<BlockedAppLink?>(null)
        private set
    @Volatile private var pageFile: PageFile? = null
    var pendingDownload by mutableStateOf<PendingDownload?>(null)
        private set
    /** The link or image whose menu is open. */
    var pageHold by mutableStateOf<PageHold?>(null)
        private set

    /** A tab that was just opened behind the page. */
    var openedTab by mutableStateOf<Long?>(null)
        private set
    private val linkOpeners = mutableMapOf<Long, Long>()
    private var renewingId: Long? = null
    private val popupOpeners = mutableMapOf<Long, String>()
    var closedTabs by mutableStateOf<ClosedTabs?>(null)
        private set
    private var fullscreen by mutableStateOf<Fullscreen?>(null)
    val isFullscreen: Boolean get() = fullscreen != null
    var blockedPopup by mutableStateOf<BlockedPopup?>(null)
        private set

    /** The popup, options or side panel page of an extension shown over the browser. */
    var extensionPage by mutableStateOf<ExtensionPage?>(null)
        private set

    val sitePermissions = if (incognito) {
        SitePermissions(emptyMap()) {}
    } else {
        // One for the browser and the apps of a profile, or the last to save would undo the others' choices.
        sharedPermissions.getOrPut(profile.id) { SitePermissions(store.loadSitePermissions(), store::saveSitePermissions) }
    }

    /** Sites, by [SiteKey], that the user wants to see as on a computer. */
    private var desktopSites by mutableStateOf(if (incognito) emptySet() else store.loadDesktopSites())
    private val permissionPrompts = mutableStateListOf<PermissionPrompt>()

    /** Pages in other tabs wait until the user looks at them. */
    val permissionPrompt: PermissionPrompt? get() = permissionPrompts.firstOrNull { it.tabId == activeTabId }

    private val httpLogins = mutableStateListOf<HttpLogin>()
    val httpLogin: HttpLogin? get() = httpLogins.firstOrNull { it.tabId == activeTabId }

    private var search by mutableStateOf<FindInPage?>(null)
    val find: FindInPage? get() = search?.takeIf { it.tabId == activeTabId }

    private class TabMedia(val frame: String, val source: MediaSource, var now: NowPlaying) {
        var place: VideoPlace? = null
        var art: Bitmap? = null
        /** Empty until the first look for a picture. */
        var artUrl: String? = ""
    }

    /** What the tabs play; only the one behind the media notification is here. */
    private val tabMedia = mutableStateMapOf<Long, TabMedia>()
    private val playback = MediaPlayback.get(activity)
    val hasMedia: Boolean get() = tabMedia.isNotEmpty()
    private val smallWindow = SmallWindow(activity) { closed ->
        if (closed) tabMedia[activeTabId]?.source?.send?.invoke("pause", 0.0)
        offerSmallWindow()
    }

    /** Pov shows only a video, in a small window above other apps. */
    val inSmallWindow: Boolean get() = smallWindow.open

    /** The page is not covered by a panel, a menu or the tab cards. */
    var pageInFront = false
        set(value) {
            if (field == value) return
            field = value
            offerSmallWindow()
        }

    /** The page the user wants on the home screen. */
    var installRequest by mutableStateOf<InstallRequest?>(null)
        private set

    /** The page in front wants files from the user. */
    var fileRequest by mutableStateOf<FileRequest?>(null)
        private set

    /** What Android no longer lets Pov ask for. */
    var refusedPermission by mutableStateOf<SitePermission?>(null)
        private set

    /** Leaves an incognito session or an app when its last tab is gone instead of opening another home tab. */
    var onNoTabs: (() -> Unit)? = null

    val activeTab: BrowserTab?
        get() = tabs.firstOrNull { it.id == activeTabId } ?: tabs.firstOrNull()

    init {
        if (!keepsNothing) {
            history.addAll(store.loadHistory())
            bookmarks.addAll(store.loadBookmarks())
        }
        restoreTabs()
        activity.registerComponentCallbacks(memoryCallbacks)
        AdblockUpdateWorker.schedule(activity.applicationContext)
        adblock.initialize()
        if (!keepsNothing) {
            extensions.tabsProvider = extensionTabsProvider
            extensions.openTab = extensionOpenTab
            extensions.downloadRequest = extensionDownloadHandler
            extensions.popupRequest = extensionPopupHandler
            extensions.optionsRequest = extensionOptionsHandler
            extensions.sidePanelRequest = extensionSidePanelHandler
            extensions.scriptingRequest = extensionScriptingHandler
            extensions.tabMessageRequest = extensionTabMessageHandler
            extensions.ensureBackgrounds()
            extensionScope.launch {
                extensions.refreshStore()
                extensions.checkUpdates()
            }
        }
    }

    private fun startWeb() {
        if (webStarted) return
        webStarted = true
        // Android keeps this for as long as the process runs, so it must not hold on to the controller.
        val adblock = adblock
        val serviceWorkers = webProfile?.serviceWorkerController ?: ServiceWorkerController.getInstance()
        serviceWorkers.setServiceWorkerClient(object : ServiceWorkerClient() {
            override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? =
                filterRequest(adblock, request, pageUrl = null)
        })
    }

    private fun restoreTabs() {
        if (keepsNothing) {
            tabs.add(BrowserTab(id = nextId++, url = webApp?.startUrl ?: HOME_PAGE))
            activeTabId = tabs.first().id
            return
        }
        val (saved, activeIndex) = store.migrateLegacyHome(HOME_PAGE)
        for (tab in saved) {
            tabs.add(
                BrowserTab(
                    id = nextId++,
                    url = tab.url,
                    title = tab.title,
                    pinned = tab.pinned,
                ),
            )
        }
        if (tabs.isEmpty()) {
            tabs.add(BrowserTab(id = nextId++, url = HOME_PAGE))
        }
        activeTabId = tabs[activeIndex.coerceIn(0, tabs.size - 1)].id
    }

    /** Before [host] goes away. */
    fun parkMedia() {
        val playing = host?.children?.filter { (it as? PullRefreshWebView)?.keepsPlaying == true }?.toList().orEmpty()
        if (playing.isEmpty()) return
        val parking = parking ?: PageFrame(activity).also {
            // Below everything, and what is in it is invisible.
            activity.findViewById<ViewGroup>(android.R.id.content).addView(it, 0)
            parking = it
        }
        for (view in playing) {
            view.visibility = View.INVISIBLE
            parking.take(view)
        }
    }

    fun attachHost(container: PageFrame) {
        if (host !== container) {
            host?.removeAllViews()
            host = container
        }
        // Making a WebView is slow: let the browser itself appear first.
        container.post {
            if (host !== container || disposed) return@post
            parking?.children?.toList()?.forEach(container::take)
            startWeb()
            showActiveTab()
        }
    }

    private val tabsAboveBar = mutableStateMapOf<Long, Boolean>()

    /** The active page would lose something behind the address bar, so it has to end above it. */
    val pageEndsAboveBar: Boolean get() = tabsAboveBar[activeTabId] == true

    /** Keeps [pageEndsAboveBar] up to date while the page is shown; [barSpace] is in pixels. */
    suspend fun watchAddressBar(barSpace: Int) {
        var different = 0
        while (true) {
            delay(BAR_CHECK_MS)
            val id = activeTabId
            val view = webViews[id]?.takeIf { it.width > 0 } ?: continue
            val above = pageEndsAboveBar
            // A renderer that died never answers.
            val needed = withTimeoutOrNull(BAR_ANSWER_MS) {
                suspendCancellableCoroutine { answer ->
                    view.evaluateJavascript(barCheckJs(barSpace.toFloat() / view.width, above)) { if (answer.isActive) answer.resume(it) }
                }
            }?.toIntOrNull()?.also { host?.edgeMoves = it == BAR_OVER_VIDEO }?.let { it > 0 } ?: continue
            different = if (needed == above) 0 else different + 1
            // Slower to give the space back: bars that hide while scrolling come back soon.
            if (different >= if (needed) 2 else 5) {
                tabsAboveBar[id] = needed
                different = 0
            }
        }
    }

    private class Fullscreen(
        val tabId: Long,
        val view: ViewGroup,
        val callback: WebChromeClient.CustomViewCallback,
    )

    private fun enterFullscreen(
        tabId: Long,
        webView: WebView,
        view: View,
        callback: WebChromeClient.CustomViewCallback,
    ) {
        if (tabId != activeTabId || fullscreen != null) {
            callback.onCustomViewHidden()
            return
        }
        val entered = Fullscreen(
            tabId,
            FullscreenFrame(activity) { (webView as? PullRefreshWebView)?.keepsPlaying == true }.apply {
                addView(view)
                // It has no size yet, and turning the phone gives it another one.
                view.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> post { offerSmallWindow() } }
            },
            callback,
        )
        fullscreen = entered
        offerSmallWindow()
        entered.view.setBackgroundColor(Color.BLACK)
        // WebView itself keeps the screen on only while a video plays, not while it is paused.
        entered.view.keepScreenOn = true
        (activity.window.decorView as ViewGroup).addView(
            entered.view,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        systemBars().apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        // Portrait videos such as Shorts keep the current orientation.
        webView.evaluateJavascript(PORTRAIT_VIDEO_JS) { portrait ->
            if (fullscreen === entered && portrait != "true") {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
        }
    }

    fun exitFullscreen() {
        val current = fullscreen ?: return
        fullscreen = null
        offerSmallWindow()
        (current.view.parent as? ViewGroup)?.removeView(current.view)
        current.view.removeAllViews()
        systemBars().show(WindowInsetsCompat.Type.systemBars())
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        current.callback.onCustomViewHidden()
    }

    private fun systemBars(): WindowInsetsControllerCompat =
        WindowCompat.getInsetsController(activity.window, activity.window.decorView)

    private fun detachHost() {
        host?.removeAllViews()
        host = null
        parking?.let { (it.parent as? ViewGroup)?.removeView(it) }
        parking = null
    }

    fun dispose() {
        disposed = true
        pageFile?.file?.delete()
        pendingDownload?.file?.delete()
        if (!keepsNothing) {
            if (extensions.tabsProvider === extensionTabsProvider) extensions.tabsProvider = null
            if (extensions.openTab === extensionOpenTab) extensions.openTab = null
            if (extensions.downloadRequest === extensionDownloadHandler) extensions.downloadRequest = null
            if (extensions.popupRequest === extensionPopupHandler) extensions.popupRequest = null
            if (extensions.optionsRequest === extensionOptionsHandler) extensions.optionsRequest = null
            if (extensions.sidePanelRequest === extensionSidePanelHandler) extensions.sidePanelRequest = null
            if (extensions.scriptingRequest === extensionScriptingHandler) extensions.scriptingRequest = null
            if (extensions.tabMessageRequest === extensionTabMessageHandler) extensions.tabMessageRequest = null
        }
        extensionScope.cancel()
        for (tab in tabs) sitePermissions.onVisit(tab.id, null)
        activity.unregisterComponentCallbacks(memoryCallbacks)
        tabMedia.keys.toList().forEach(::endMedia)
        smallWindow.close()
        exitFullscreen()
        detachHost()
        for (webView in webViews.values) {
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.stopLoading()
            webView.destroy()
        }
        webViews.clear()
        thumbnails.clear()
        tabIcons.clear()
        siteIcons.clear()
        requestedSiteIcons.clear()
        translationSessions.clear()
        translationStates.clear()
        detectionGenerations.clear()
        baseUserAgents.clear()
        mainFrameErrors.clear()
        translationExecutor.shutdownNow()
        iconExecutor.shutdownNow()
        iconFetcher.shutdownNow()
        if (webStarted) cookies.flush()
    }

    /** While the deck covers the page, the WebView of a newly active tab is attached only when it closes. */
    var deckOpen = false
        set(value) {
            field = value
            offerSmallWindow()
        }

    fun isPageAttached(id: Long): Boolean {
        val tab = tabs.firstOrNull { it.id == id } ?: return false
        return if (tab.url == HOME_PAGE) id == activeTabId else webViews[id]?.let { it.parent === host && it.visibility == View.VISIBLE } == true
    }

    fun afterPageDraw(id: Long, action: () -> Unit) {
        val webView = webViews[id] ?: return action()
        webView.postVisualStateCallback(id, object : WebView.VisualStateCallback() {
            override fun onComplete(requestId: Long) = action()
        })
    }

    fun openFind() {
        val tab = activeTab ?: return
        val webView = webViews[tab.id] ?: return
        closeFind()
        val find = FindInPage(tab.id)
        webView.setFindListener { active, count, _ ->
            if (search !== find || find.query.isEmpty()) return@setFindListener
            find.count = count
            find.current = if (count == 0) 0 else active + 1
        }
        search = find
    }

    fun findInPage(query: String) {
        val find = search ?: return
        val webView = webViews[find.tabId] ?: return
        find.query = query
        if (query.isEmpty()) {
            find.current = 0
            find.count = 0
            webView.clearMatches()
        } else {
            webView.findAllAsync(query)
        }
    }

    fun findNext(forward: Boolean) {
        search?.let { webViews[it.tabId]?.findNext(forward) }
    }

    fun closeFind() {
        val find = search ?: return
        search = null
        webViews[find.tabId]?.run {
            setFindListener(null)
            clearMatches()
        }
    }

    private fun showActiveTab() {
        if (search?.tabId != activeTabId) closeFind()
        if (deckOpen || !visible) return
        if (fullscreen?.tabId != activeTabId) exitFullscreen()
        val container = host ?: return
        val tab = activeTab
        if (tab == null || tab.url == HOME_PAGE) {
            showOnly(container, null)
            return
        }
        val pageHadFocus = container.hasFocus()
        val existing = webViews[tab.id]
        val webView = existing ?: createWebView(tab.id)
        if (webView.parent !== container) {
            container.take(webView)
        }
        // Move focus before removing the old page, or it lands on the address bar and opens the keyboard.
        if (pageHadFocus) webView.requestFocus()
        showOnly(container, webView)
        if (existing == null) {
            loadWithAdblock(tab.id, webView, tab.url, saved = savedPages.remove(tab.id))
        }
    }

    private fun showOnly(container: PageFrame, front: WebView?) {
        for (index in container.childCount - 1 downTo 0) {
            val view = container.getChildAt(index)
            when {
                view === front -> view.visibility = View.VISIBLE
                // Outside the window Chromium would pause it. Invisible views cost no drawing.
                (view as? PullRefreshWebView)?.keepsPlaying == true -> view.visibility = View.INVISIBLE
                else -> container.removeViewAt(index)
            }
        }
        offerSmallWindow()
    }

    private fun onPageMedia(tabId: Long, view: WebView, message: String?, fromPage: Boolean, reply: JavaScriptReplyProxy) {
        if (disposed || webViews[tabId] !== view || tabId in pendingPopups) return
        val data = runCatching { JSONObject(message.orEmpty()) }.getOrNull() ?: return
        val known = tabMedia[tabId]
        val frame = data.optString("frame")
        when (data.optString("type")) {
            "gone" -> if (known?.frame == frame) endMedia(tabId)
            "place" -> if (known != null && fromPage) {
                known.place = parseVideoPlace(data)
                offerSmallWindow()
            }
            "state" -> {
                val now = parseNowPlaying(data).let {
                    // The notification can be read by anyone who sees the phone.
                    if (incognito) it.copy(title = activity.getString(R.string.incognito_mode), artist = "", album = "", art = null) else it
                }
                val media = known?.takeIf { it.frame == frame } ?: run {
                    if (!now.playing) return
                    TabMedia(frame, mediaSource(tabId, reply), now).also {
                        it.place = known?.place
                        tabMedia[tabId] = it
                    }
                }
                media.now = now
                (view as? PullRefreshWebView)?.keepsPlaying = true
                playback.update(media.source, now, media.art)
                loadArt(tabId, media, view)
                offerSmallWindow()
            }
        }
    }

    private fun mediaSource(tabId: Long, reply: JavaScriptReplyProxy): MediaSource {
        lateinit var source: MediaSource
        val open = webApp?.intent(activity)
            ?: Intent(activity, activity.javaClass).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(EXTRA_MEDIA_TAB, tabId)
        source = MediaSource(
            open = PendingIntent.getActivity(activity, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
            send = { action, time -> reply.postMessage(JSONObject().put("action", action).put("time", time).toString()) },
            released = {
                // Another frame of the same page may have taken over.
                if (tabMedia[tabId]?.source === source) {
                    tabMedia.remove(tabId)
                    val view = webViews[tabId] as? PullRefreshWebView
                    view?.keepsPlaying = false
                    if (view != null && tabId != activeTabId) (view.parent as? ViewGroup)?.removeView(view)
                    offerSmallWindow()
                }
            },
        )
        return source
    }

    private fun loadArt(tabId: Long, media: TabMedia, view: WebView) {
        val url = media.now.art
        if (url == media.artUrl) return
        media.artUrl = url
        media.art = null
        val page = tabPageUrls[tabId] ?: return
        val icon = if (incognito) null else siteIconFor(page)
        val headers = headersFor(page, view.settings.userAgentString, crossSiteCookies = false)
        CompletableFuture.supplyAsync { url?.let { runCatching { loadHeldImage(it, headers)?.preview }.getOrNull() } ?: icon }
            .thenAccept { art ->
                activity.runOnUiThread {
                    if (art == null || tabMedia[tabId] !== media || media.artUrl != url) return@runOnUiThread
                    media.art = art
                    playback.update(media.source, media.now, art)
                }
            }
    }

    private fun endMedia(tabId: Long) {
        tabMedia[tabId]?.let { playback.end(it.source) }
    }

    /** Lets Android show the video in a small window when the user leaves Pov while it plays. */
    private fun offerSmallWindow() {
        val media = tabMedia[activeTabId]?.takeIf { it.now.playing && it.now.ratio > 0f }
        val view = webViews[activeTabId]
        when {
            media == null || view == null || deckOpen -> smallWindow.offer(null, null)
            fullscreen?.tabId == activeTabId -> {
                val screen = fullscreen?.view?.getChildAt(0)
                smallWindow.offer(screen, screen?.takeIf { it.height > 0 }?.let { centeredVideo(media.now.ratio, it.width.toFloat() / it.height) })
            }
            else -> smallWindow.offer(view, media.place.takeIf { pageInFront && activeTab?.url != HOME_PAGE })
        }
    }

    fun selectTab(id: Long, capture: Boolean = true) {
        if (tabs.none { it.id == id }) return
        val previousId = activeTabId
        if (capture && previousId != id) {
            webViews[previousId]?.let { captureThumbnail(previousId, it) }
        }
        activeTabId = id
        showActiveTab()
        persistTabs()
    }

    fun newTab(url: String = HOME_PAGE, select: Boolean = true, openerId: Long? = null) {
        val tab = BrowserTab(id = nextId++, url = url, openerId = openerId)
        tabs.add(tab)
        if (select) {
            activeTabId = tab.id
            showActiveTab()
        }
        persistTabs()
    }

    fun closeTab(id: Long, undoable: Boolean = false) {
        val index = tabs.indexOfFirst { it.id == id }
        if (index < 0 || tabs[index].pinned) return
        if (undoable) rememberClosed(listOf(IndexedValue(index, tabs[index])))
        // Destroying blocks the main thread, so let the other cards glide into the gap first.
        destroyWebView(id, delayMs = 500)
        tabs.removeAt(index)
        if (tabs.isEmpty()) {
            finishEmptyTabs()
            return
        }
        if (activeTabId == id) {
            activeTabId = tabs[index.coerceAtMost(tabs.lastIndex)].id
            showActiveTab()
        }
        persistTabs()
    }

    fun moveTab(id: Long, to: Int) {
        val from = tabs.indexOfFirst { it.id == id }
        if (from < 0 || from == to || to !in tabs.indices) return
        tabs.add(to, tabs.removeAt(from))
        persistTabs()
    }

    fun togglePin(id: Long) {
        val index = tabs.indexOfFirst { it.id == id }
        if (index < 0) return
        tabs[index] = tabs[index].copy(pinned = !tabs[index].pinned)
        persistTabs()
    }

    fun closeAllTabs() {
        // Last first, so that every index is still right at the moment its tab leaves.
        val closable = tabs.withIndex().filter { !it.value.pinned }.reversed()
        if (closable.isEmpty()) return
        rememberClosed(closable)
        for ((_, tab) in closable) destroyWebView(tab.id)
        tabs.removeAll { !it.pinned }
        if (tabs.isEmpty()) {
            finishEmptyTabs()
            return
        }
        if (tabs.none { it.id == activeTabId }) {
            activeTabId = tabs.last().id
        }
        showActiveTab()
        persistTabs()
    }

    private fun rememberClosed(closing: List<IndexedValue<BrowserTab>>) {
        val before = closedTabs
        // An empty home tab that only fills in for the closed ones is not worth restoring.
        val kept = closing.filter { (_, tab) ->
            tab.id != before?.placeholderId && !(tabs.size == 1 && tab.url == HOME_PAGE)
        }
        if (kept.isEmpty()) return
        closedTabs = ClosedTabs(
            tabs = before?.tabs.orEmpty() + kept,
            activeId = before?.activeId ?: activeTabId,
            pictures = before?.pictures.orEmpty() +
                kept.mapNotNull { (_, tab) -> thumbnails[tab.id]?.let { tab.id to it } },
            placeholderId = before?.placeholderId,
        )
    }

    private fun openPlaceholder() {
        newTab()
        closedTabs = closedTabs?.copy(placeholderId = activeTabId)
    }

    private fun finishEmptyTabs() {
        val leave = if (keepsNothing) onNoTabs else null
        if (leave != null) leave() else openPlaceholder()
    }

    /** Brings back every remembered tab; returns their ids, the one closed last first. */
    fun undoCloseTabs(): List<Long> {
        val closed = closedTabs ?: return emptyList()
        closedTabs = null
        tabs.removeAll { it.id == closed.placeholderId && it.url == HOME_PAGE }
        // New ids: the old WebViews may still report to theirs. The page reloads, so its back history is gone.
        val ids = closed.tabs.associate { (_, tab) -> tab.id to nextId++ }
        val restored = closed.tabs.map { (index, tab) ->
            IndexedValue(
                index,
                tab.copy(
                    id = ids.getValue(tab.id),
                    loading = false,
                    canGoBack = false,
                    canGoForward = false,
                    openerId = ids[tab.openerId] ?: tab.openerId,
                ),
            )
        }
        for ((id, picture) in closed.pictures) thumbnails[ids.getValue(id)] = picture
        reinsertClosed(tabs, restored)
        activeTabId = ids[closed.activeId] ?: closed.activeId.takeIf { id -> tabs.any { it.id == id } } ?: tabs.last().id
        showActiveTab()
        persistTabs()
        return restored.map { it.value.id }.reversed()
    }

    fun forgetClosedTabs() {
        closedTabs = null
    }

    fun navigate(url: String) {
        val tab = activeTab ?: return
        val home = url == HOME_PAGE
        mainFrameErrors.remove(tab.id)
        resetTranslation(tab.id)
        updateTab(tab.id) {
            it.copy(
                url = url,
                title = "",
                loading = !home,
                progress = if (home) 100 else 0,
                canGoBack = !home && it.canGoBack,
                canGoForward = false,
                fromHome = !home && (it.fromHome || it.url == HOME_PAGE),
            )
        }
        val webView = webViews[tab.id]
        if (home) {
            destroyWebView(tab.id)
            showActiveTab()
        } else if (webView != null) {
            loadWithAdblock(tab.id, webView, url)
        } else {
            showActiveTab()
        }
        persistTabs()
    }

    fun canStepBack(): Boolean = activeTab?.let { backStep(it, tabs) != BackStep.LEAVE } == true

    fun goBack() {
        val tab = activeTab ?: return
        when (backStep(tab, tabs)) {
            BackStep.PAGE -> activeWebView?.goBack()
            BackStep.HOME -> navigate(HOME_PAGE)
            BackStep.OPENER -> {
                selectTab(checkNotNull(tab.openerId), capture = false)
                closeTab(tab.id)
            }
            BackStep.LEAVE -> Unit
        }
    }

    fun goForward() {
        activeWebView?.goForward()
    }

    fun reload() {
        val webView = activeWebView
        val tab = activeTab
        if (webView != null && tab != null) {
            if (isWebUrl(tab.url)) loadWithAdblock(tab.id, webView, tab.url) else webView.reload()
        } else if (tab?.url != HOME_PAGE) {
            showActiveTab()
        }
    }

    /** The site whose data [clearSiteData] would delete for the current page, or null when that is not possible. */
    fun clearableSite(): String? =
        SiteKey.fromUrl(activeTab?.url)?.takeIf {
            // The WebView throws for IPv6 addresses.
            ':' !in it && WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)
        }

    /** Deletes cookies, cache and storage of [site] and its subdomains, then reloads the page if it is still open. */
    fun clearSiteData(site: String, onDone: () -> Unit) {
        WebStorageCompat.deleteBrowsingDataForSite(webProfile?.webStorage ?: WebStorage.getInstance(), site) {
            if (disposed) return@deleteBrowsingDataForSite
            sitePermissions.forget { SiteKey.fromUrl(it) == site }
            saveDesktopSites(desktopSites - site)
            if (SiteKey.fromUrl(activeTab?.url) == site) reload()
            reloadRevoked()
            onDone()
        }
    }

    private fun requestPermission(
        tabId: Long,
        view: WebView,
        requester: String,
        wanted: Set<SitePermission>,
        source: Any,
        answer: (Boolean) -> Unit,
    ) {
        val origin = SiteKey.originRule(requester)
        // Only the page itself may ask: the user cannot see which frame is asking.
        if (wanted.isEmpty() || origin == null || origin != SiteKey.originRule(view.url)) return answer(false)
        submitPermission(PermissionPrompt(nextPromptId++, tabId, origin, wanted, source, answer))
    }

    private fun submitPermission(prompt: PermissionPrompt) {
        val decisions = prompt.wanted.associateWith { sitePermissions.decision(prompt.tabId, prompt.origin, it) }
        prompt.undecided = decisions.filterValues { it == null }.keys
        when {
            false in decisions.values -> prompt.answer(false)
            prompt.undecided.isEmpty() && prompt.wanted.all { hasAndroidPermission(activity, it) } -> grantPermission(prompt)
            else -> permissionPrompts += prompt
        }
    }

    private fun grantPermission(prompt: PermissionPrompt) {
        sitePermissions.markUsed(prompt.tabId, prompt.origin, prompt.wanted)
        webViews[prompt.tabId]?.let { applyAutoplay(prompt.tabId, it, prompt.origin) }
        prompt.answer(true)
    }

    /** In a call the pictures and voices of others must start by themselves. */
    private fun applyAutoplay(tabId: Long, webView: WebView, origin: String?) {
        val inCall = origin != null && listOf(SitePermission.CAMERA, SitePermission.MICROPHONE)
            .any { sitePermissions.decision(tabId, origin, it) == true }
        webView.settings.mediaPlaybackRequiresUserGesture = !inCall
    }

    /** Returns true when Android has to be asked next, before [finishPermission]. */
    fun answerPermission(prompt: PermissionPrompt, answer: PermissionAnswer): Boolean {
        if (prompt !in permissionPrompts) return false
        sitePermissions.answer(prompt.tabId, prompt.origin, prompt.undecided, answer)
        if (answer == PermissionAnswer.ALLOW || answer == PermissionAnswer.ONCE) return true
        permissionPrompts -= prompt
        prompt.answer(false)
        resubmitPermissions(prompt.tabId)
        return false
    }

    fun finishPermission(prompt: PermissionPrompt) {
        if (!permissionPrompts.remove(prompt)) return
        val missing = prompt.wanted.filterNot { hasAndroidPermission(activity, it) }
        if (missing.isEmpty()) {
            grantPermission(prompt)
        } else {
            prompt.answer(false)
            // Android asks at most twice; after that only its settings can change the answer.
            refusedPermission = missing.firstOrNull { it.android.none(activity::shouldShowRequestPermissionRationale) }
        }
        resubmitPermissions(prompt.tabId)
    }

    fun answerLogin(login: HttpLogin, name: String, password: String) {
        if (httpLogins.remove(login)) login.handler.proceed(name, password)
    }

    fun cancelLogin(login: HttpLogin) {
        if (httpLogins.remove(login)) login.handler.cancel()
    }

    private fun cancelLogins(tabId: Long) = httpLogins.filter { it.tabId == tabId }.forEach(::cancelLogin)

    /** The answer just given may also settle what the same page asked next. */
    private fun resubmitPermissions(tabId: Long) {
        val waiting = permissionPrompts.filter { it.tabId == tabId }
        permissionPrompts.removeAll(waiting)
        waiting.forEach(::submitPermission)
    }

    fun finishFileRequest(request: FileRequest, files: List<Uri>) {
        if (fileRequest !== request) return
        fileRequest = null
        request.callback.onReceiveValue(files.toTypedArray().takeIf { it.isNotEmpty() })
    }

    fun dismissRefusedPermission() {
        refusedPermission = null
    }

    fun setSitePermission(origin: String, permission: SitePermission, allow: Boolean?) {
        sitePermissions.set(origin, permission, allow)
        reloadRevoked()
    }

    fun forgetSitePermissions(origin: String) {
        sitePermissions.forget { it == origin }
        reloadRevoked()
    }

    /** A page keeps a camera it was given until it is loaded again. */
    private fun reloadRevoked() {
        for (id in sitePermissions.takeRevoked(webViews::containsKey)) webViews[id]?.reload()
    }

    fun openReader() {
        val webView = activeWebView ?: return
        val tab = activeTab ?: return
        val script = readerExtractJs(readerAsset("Readability.js"), readerAsset("Readability-readerable.js"))
        webView.evaluateJavascript(script) { result ->
            if (disposed || activeTab?.id != tab.id || activeTab?.url != tab.url) return@evaluateJavascript
            reader = parseReaderArticle(tab.url, result)
            if (reader == null) toast(R.string.reader_unavailable)
        }
    }

    fun closeReader() {
        reader = null
    }

    private fun readerAsset(name: String): String =
        activity.assets.open("reader/$name").bufferedReader(Charsets.UTF_8).use { it.readText() }

    /** Shows only prepared articles: no scripts, no storage, no files. */
    fun createReaderWebView(): WebView {
        val webView = WebView(activity)
        webProfile?.let { WebViewCompat.setProfile(webView, it.name) }
        webView.settings.apply {
            javaScriptEnabled = false
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
        return webView
    }

    /** Looks for the manifest of the page only now, so browsing pays nothing for it. */
    fun askInstall() {
        val tab = activeTab ?: return
        val webView = activeWebView ?: return
        val icon = siteIconFor(tab.url)
        val headers = headersFor(tab.url, webView.settings.userAgentString, crossSiteCookies = false)
        val offer = CompletableFuture<InstallOffer>()
        installRequest = InstallRequest(tab.url, offer)
        val title = tab.title.ifBlank { SiteKey.hostFromUrl(tab.url).orEmpty() }
        webView.evaluateJavascript(FIND_MANIFEST_JS) { found ->
            CompletableFuture.runAsync {
                offer.complete(
                    runCatching { loadInstallOffer(tab.url, title, found, icon, headers) }
                        .getOrElse { InstallOffer(title, tab.url, null, icon, maskable = false) },
                )
            }
        }
    }

    fun dismissInstall() {
        installRequest = null
    }

    /** From a page outside the app back into it. */
    fun returnToApp() {
        val app = webApp ?: return
        val tab = activeTab ?: return
        if (tabs.any { it.id == tab.openerId }) {
            selectTab(checkNotNull(tab.openerId), capture = false)
            closeTab(tab.id)
            return
        }
        val pages = activeWebView?.copyBackForwardList()
        val back = pages?.let { list -> (list.currentIndex - 1 downTo 0).firstOrNull { app.contains(list.getItemAtIndex(it).url) } }
        if (back != null) activeWebView?.goBackOrForward(back - pages.currentIndex) else navigate(app.startUrl)
    }

    fun copyLink() {
        val tab = activeTab?.takeIf { isWebUrl(it.url) } ?: return
        copyText(tab.url, isLink = true)
    }

    fun copyText(text: String, isLink: Boolean) {
        if (isLink) links.copy(text) else links.copyText(text)
        confirmCopy(if (isLink) R.string.link_copied else R.string.text_copied)
    }

    /** Newer versions show their own confirmation. */
    private fun confirmCopy(@StringRes message: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) toast(message)
    }

    // ---- Holding a link or image ----

    /** False leaves the touch to the page, which then selects text. */
    private fun holdPage(tabId: Long, view: WebView): Boolean {
        if (tabId != activeTabId || isFullscreen) return false
        val hit = view.hitTestResult
        val onImage = hit.type == WebView.HitTestResult.IMAGE_TYPE || hit.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
        val image = if (onImage) holdableImage(hit.extra) else null
        when (hit.type) {
            WebView.HitTestResult.IMAGE_TYPE -> {
                if (image == null) return false
                showHold(tabId, null, "", image)
            }
            WebView.HitTestResult.SRC_ANCHOR_TYPE,
            WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE,
            WebView.HitTestResult.EMAIL_TYPE,
            WebView.HitTestResult.PHONE_TYPE,
            WebView.HitTestResult.GEO_TYPE,
            -> {
                // The hit has no link for an image and no text for a link; the page is asked for both.
                val answer = Handler(Looper.getMainLooper()) { message ->
                    val text = message.data.getString("title").orEmpty().trim().replace(Regex("\\s+"), " ")
                    showHold(tabId, holdableLink(message.data.getString("url")), text, image)
                    true
                }
                view.requestFocusNodeHref(answer.obtainMessage())
            }
            else -> return false
        }
        return true
    }

    private fun showHold(tabId: Long, link: String?, text: String, image: String?) {
        if (disposed || tabId != activeTabId || link == null && image == null) return
        val page = tabPageUrls[tabId]
        val agent = webViews[tabId]?.settings?.userAgentString
        val loading = image?.let {
            CompletableFuture.supplyAsync { runCatching { loadHeldImage(it, headersFor(page, agent, crossSiteCookies = false)) }.getOrNull() }
        }
        pageHold = PageHold(tabId, page, link, text, image, loading)
    }

    fun dismissHold(hold: PageHold) {
        if (pageHold === hold) pageHold = null
    }

    /** A page does not send cookies with images of other sites, so holding one must not either. */
    private fun headersFor(page: String?, agent: String?, crossSiteCookies: Boolean): (String) -> Map<String, String> = { url ->
        buildMap {
            put("Accept", "*/*")
            agent?.let { put("User-Agent", it) }
            HttpRules.referer(page, url)?.let { put("Referer", it) }
            if (crossSiteCookies || SiteKey.fromUrl(url) == SiteKey.fromUrl(page)) {
                cookies.getCookie(url)?.takeIf { it.isNotBlank() }?.let { put("Cookie", it) }
            }
        }
    }

    fun openInBackground(hold: PageHold, url: String) {
        openedTab = openBeside(hold, url, title = hold.linkText.takeIf { url == hold.linkUrl }.orEmpty())
    }

    /** Sends the address of the image to Google. */
    fun searchImage(hold: PageHold, url: String) {
        selectTab(openBeside(hold, "https://lens.google.com/uploadbyurl?url=" + URLEncoder.encode(url, "UTF-8")))
    }

    fun showOpenedTab() {
        openedTab?.let(::selectTab)
        openedTab = null
    }

    fun dismissOpenedTab() {
        openedTab = null
    }

    private fun openBeside(hold: PageHold, url: String, title: String = ""): Long {
        val id = nextId++
        val index = childIndex(tabs.map { it.id }, linkOpeners, hold.tabId)
        linkOpeners[id] = hold.tabId
        hold.pageUrl?.let { popupOpeners[id] = it }
        tabs.add(index, BrowserTab(id = id, url = url, title = title, loading = true, openerId = hold.tabId))
        val webView = createWebView(id)
        // Not on the screen yet, but the page must know how wide it will be.
        host?.let {
            webView.measure(
                View.MeasureSpec.makeMeasureSpec(it.width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(it.height, View.MeasureSpec.EXACTLY),
            )
            webView.layout(0, 0, it.width, it.height)
        }
        loadWithAdblock(id, webView, url, HttpRules.referer(hold.pageUrl, url))
        persistTabs()
        return id
    }

    fun downloadLink(hold: PageHold, url: String) {
        val agent = webViews[hold.tabId]?.settings?.userAgentString
        CompletableFuture.runAsync {
            // The address alone rarely tells the name and type of the file.
            val info = runCatching { describeLink(url, headersFor(hold.pageUrl, agent, crossSiteCookies = true)) }.getOrNull()
            activity.runOnUiThread { confirmDownload(hold, url, agent, info) }
        }
    }

    fun downloadImage(hold: PageHold, url: String) {
        val image = hold.image?.getNow(null) ?: return downloadLink(hold, url)
        val agent = webViews[hold.tabId]?.settings?.userAgentString
        confirmDownload(hold, url, agent, LinkInfo(image.mimeType, null, image.bytes.size.toLong()))
    }

    fun reloadForExtensions() {
        if (keepsNothing) return
        tabExtendedUrls.clear()
        for (webView in webViews.values) webView.reload()
    }

    fun openExtensionPopup(extension: PovExtension) {
        val path = extension.popup ?: return
        extensionPage = ExtensionPage(extension.id, extension.name, path)
    }

    fun openExtensionOptions(extension: PovExtension) {
        val path = extension.options ?: return
        extensionPage = ExtensionPage(extension.id, extension.name, path)
    }

    fun openExtensionSidePanel(extension: PovExtension) {
        val path = extension.sidePanel ?: return
        extensionPage = ExtensionPage(extension.id, extension.name, path)
    }

    fun openExtensionAction(extension: PovExtension) {
        if (extension.popup != null) openExtensionPopup(extension) else openExtensionSidePanel(extension)
    }

    fun closeExtensionPage() {
        extensionPage = null
    }

    private fun injectPageExtensions(tabId: Long, webView: WebView, url: String) {
        if (keepsNothing || !isWebUrl(url)) return
        if (tabExtendedUrls[tabId] == url) return
        val token = tabExtensionTokens[tabId] ?: return
        val matching = extensions.contentScriptsFor(url)
        if (matching.isEmpty()) return
        tabExtendedUrls[tabId] = url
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

    private fun runExtensionScripting(request: ExtensionScriptingRequest) {
        val view = webViews[request.tabId] ?: return
        val token = tabExtensionTokens[request.tabId] ?: return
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
        val view = webViews[tabId]
        val token = tabExtensionTokens[tabId]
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

    private fun offerExtensionDownload(url: String, name: String?) {
        if (disposed || pendingDownload != null || !isWebUrl(url)) return
        val agent = webViews[activeTabId]?.settings?.userAgentString
        pendingDownload = PendingDownload(
            url = url,
            pageUrl = activeTab?.url,
            fileName = sanitizeFileName(name?.takeIf { it.isNotBlank() } ?: fileNameOf(url, null, null)),
            mimeType = null,
            userAgent = agent,
            size = -1,
            continues = null,
        )
    }

    private fun confirmDownload(hold: PageHold, url: String, agent: String?, info: LinkInfo?) {
        if (disposed || pendingDownload != null) return
        pendingDownload = PendingDownload(
            url = url,
            pageUrl = hold.pageUrl,
            fileName = fileNameOf(url, info?.disposition, info?.mimeType),
            mimeType = info?.mimeType,
            userAgent = agent,
            size = info?.size ?: -1,
            continues = null,
        )
    }

    fun copyImage(hold: PageHold) = withImageFile(hold) { uri, mimeType ->
        links.copyImage(uri, mimeType)
        confirmCopy(R.string.image_copied)
    }

    fun shareImage(hold: PageHold) = withImageFile(hold, links::shareImage)

    private fun withImageFile(hold: PageHold, use: (Uri, String) -> Unit) {
        hold.image?.thenAcceptAsync { image ->
            val uri = image?.let { runCatching { SharedImages.save(activity, it, incognito) }.getOrNull() }
            activity.runOnUiThread {
                when {
                    // The session ended while the image was written.
                    disposed -> if (incognito) SharedImages.clearIncognito(activity)
                    uri == null -> toast(R.string.image_failed)
                    else -> use(uri, image.mimeType)
                }
            }
        }
    }

    fun shareLink() {
        val tab = activeTab?.takeIf { isWebUrl(it.url) } ?: return
        links.share(tab.url, tab.title)
    }

    fun stopLoading() {
        activeWebView?.stopLoading()
        activeTab?.let { tab -> updateTab(tab.id) { it.copy(loading = false) } }
    }

    fun removeHistory(urls: List<String>) {
        if (history.removeAll { it.url in urls }) store.saveHistory(history)
    }

    /** The address that typed text opens. */
    fun resolve(input: String): String = searchSuggestions.shortcuts.match(input)?.let { (site, query) -> site.searchUrl(query) }
        ?: searchSuggestions.engine.address(input, PovCore::resolveAddress)

    /** Deletes what the user chose in the open profile and, when asked, in all others. */
    fun clearData(choice: ClearChoice, profiles: Profiles, onDone: () -> Unit) {
        if (choice.tabs) {
            for (tab in tabs.toList()) destroyWebView(tab.id)
            tabs.clear()
            openPlaceholder()
        }
        if (choice.tabs || choice.history) closedTabs = null
        if (choice.history) {
            clearHistory()
            siteIcons.clear()
            requestedSiteIcons.clear()
        }
        if (choice.bookmarks) {
            bookmarks.clear()
            store.saveBookmarks(bookmarks)
        }
        if (choice.webData) {
            sitePermissions.forget { true }
            saveDesktopSites(emptySet())
        }
        if (choice.downloads) {
            val ended = setOf(DownloadState.COMPLETED, DownloadState.FAILED)
            for (item in downloads.items.filter { it.state in ended }) downloads.remove(item.id, deleteFile = false)
        }
        val targets = if (choice.allProfiles) profiles.list.profiles else listOf(profile)
        for (target in targets) {
            if (target.id != profile.id) {
                if (choice.webData) sharedPermissions[target.id]?.forget { true }
                BrowserStore(activity, target.id).clear(choice)
            }
            // The icons tell which sites were visited.
            if (choice.history) Profiles.iconDir(activity, target.id).deleteRecursively()
        }
        if (!choice.webData) {
            onDone()
            return
        }
        var left = targets.size
        for (target in targets) {
            profiles.clearWebData(target) {
                if (--left > 0 || disposed) return@clearWebData
                // Pages that stay open must not go on with the deleted login.
                reload()
                reloadRevoked()
                onDone()
            }
        }
    }

    fun clearHistory() {
        history.clear()
        store.saveHistory(history)
    }

    fun toggleBookmark() {
        if (incognito) return
        val tab = activeTab ?: return
        val url = tab.url
        if (!isWebUrl(url)) return
        val index = bookmarks.indexOfFirst { it.url == url }
        if (index >= 0) {
            bookmarks.removeAt(index)
        } else {
            bookmarks.add(0, Bookmark(url, tab.title.ifBlank { url }, System.currentTimeMillis()))
        }
        store.saveBookmarks(bookmarks)
    }

    fun removeBookmark(url: String) {
        if (bookmarks.removeAll { it.url == url }) {
            store.saveBookmarks(bookmarks)
        }
    }

    fun exportBookmarks(file: Uri) {
        val html = bookmarksHtml(bookmarks)
        thread {
            val done = runCatching {
                checkNotNull(activity.contentResolver.openOutputStream(file, "wt")).use { it.write(html.toByteArray()) }
            }.isSuccess
            activity.runOnUiThread { toast(if (done) R.string.bookmarks_exported else R.string.bookmarks_export_failed) }
        }
    }

    /** Adds the bookmarks in [file] behind the ones that are there. */
    fun importBookmarks(file: Uri) {
        thread {
            val read = runCatching {
                val bytes = checkNotNull(activity.contentResolver.openInputStream(file)).use { it.readBytes() }
                parseBookmarks(bytes.decodeToString())
            }.getOrNull()
            activity.runOnUiThread {
                if (disposed) return@runOnUiThread
                if (read.isNullOrEmpty()) {
                    toast(if (read == null) R.string.bookmarks_import_failed else R.string.bookmarks_import_none)
                    return@runOnUiThread
                }
                val known = bookmarks.mapTo(mutableSetOf()) { it.url }
                val new = read.filter { it.url !in known }
                bookmarks.addAll(new)
                store.saveBookmarks(bookmarks)
                toast(activity.resources.getQuantityString(R.plurals.bookmarks_imported, new.size, new.size))
            }
        }
    }

    /** Shows the confirmation sheet; one at a time, so a page cannot stack them up. */
    private fun offerDownload(
        tabId: Long,
        view: WebView,
        url: String,
        userAgent: String?,
        disposition: String?,
        mimeType: String?,
        size: Long,
    ) {
        if (!isWebUrl(url)) {
            if (url.startsWith("blob:") || url.startsWith("data:")) takePageFile(view, url) else toast(R.string.download_unsupported)
            return
        }
        // The address already points at the file; go back to the page that is still on screen.
        val shown = view.copyBackForwardList().currentItem?.url?.takeIf { isWebUrl(it) && it != url }
        restoreAddress(tabId, view, shown)
        if (pendingDownload != null) return
        val page = shown ?: popupOpeners[tabId]
        val old = downloads.items.firstOrNull { it.id == renewingId && !it.isActive && it.state != DownloadState.COMPLETED }
        pendingDownload = PendingDownload(
            url = url,
            pageUrl = page,
            fileName = fileNameOf(url, disposition, mimeType),
            mimeType = mimeType,
            userAgent = userAgent,
            size = size,
            continues = old?.takeIf { size <= 0 || it.total <= 0 || size == it.total },
        )
    }

    private fun restoreAddress(tabId: Long, view: WebView, shown: String?) {
        if (shown == null && tabId in popupOpeners && tabs.size > 1) {
            // A tab opened only for this download has nothing to show.
            view.post { closeTab(tabId) }
            return
        }
        if (shown != null) tabPageUrls[tabId] = shown else tabPageUrls.remove(tabId)
        updateTab(tabId) { it.copy(url = shown ?: HOME_PAGE, title = if (shown == null) "" else it.title, loading = false) }
        if (shown == null && tabId == activeTabId) showActiveTab()
        persistTabs()
    }

    /** Only the page can read it, so it is copied before the user is asked; the page may be gone by then. */
    private fun takePageFile(view: WebView, url: String) {
        if (pendingDownload != null) return
        pageFile?.file?.delete()
        val page = PageFile(downloads.newPageFile())
        pageFile = page
        view.evaluateJavascript(sendPageFileJs(page.token, url), null)
    }

    private fun onPageFile(tabId: Long, page: PageFile, name: String, mimeType: String, complete: Boolean) {
        if (pageFile !== page) return
        pageFile = null
        // An empty file was never written.
        val exists = complete && runCatching { page.file.createNewFile() }.isSuccess
        if (!exists || disposed || pendingDownload != null) {
            page.file.delete()
            if (!complete && !disposed) toast(R.string.download_unsupported)
            return
        }
        pendingDownload = PendingDownload(
            url = "blob:",
            pageUrl = tabPageUrls[tabId],
            fileName = if (name.isBlank()) fileNameOf("", null, mimeType) else sanitizeFileName(name),
            mimeType = mimeType.ifBlank { null },
            userAgent = null,
            size = page.file.length(),
            continues = null,
            file = page.file,
        )
    }

    fun startDownload(pending: PendingDownload, name: String) {
        pendingDownload = null
        val fileName = sanitizeFileName(name)
        if (pending.file != null) {
            downloads.addFile(profile.id, pending.pageUrl, fileName, pending.mimeType, pending.file)
        } else {
            downloads.add(profile.id, pending.url, pending.pageUrl, fileName, pending.mimeType, pending.userAgent)
        }
        toast(activity.getString(R.string.download_started, fileName))
    }

    fun continueDownload(old: DownloadRecord, pending: PendingDownload) {
        pendingDownload = null
        renewingId = null
        downloads.replaceLink(old.id, profile.id, pending.url, pending.userAgent)
        toast(activity.getString(R.string.download_started, old.fileName))
    }

    fun dismissDownload() {
        pendingDownload?.file?.delete()
        pendingDownload = null
    }

    fun onStorageDenied() {
        dismissDownload()
        toast(R.string.download_storage_denied)
    }

    /** Opens the page a download came from; the next download there may continue the old file. */
    fun renewLink(record: DownloadRecord) {
        renewingId = record.id
        newTab(record.pageUrl ?: return, openerId = activeTabId)
        toast(R.string.download_renew_hint)
    }

    fun openDownload(record: DownloadRecord) {
        val uri = record.contentUri?.let(Uri::parse)
        val exists = uri != null && runCatching {
            activity.contentResolver.openFileDescriptor(uri, "r")?.close()
        }.isSuccess
        if (uri == null || !exists) {
            toast(R.string.download_file_missing)
            return
        }
        try {
            activity.startActivity(DownloadNotifications.viewIntent(activity, uri, record.mimeType))
        } catch (_: ActivityNotFoundException) {
            toast(R.string.download_open_failed)
        }
    }

    /** Files from the system downloader, which Pov used before it had its own. Asks the system, so not for the main thread. */
    fun listDownloads(): List<DownloadItem> {
        val manager = activity.getSystemService(DownloadManager::class.java) ?: return emptyList()
        val cursor = manager.query(DownloadManager.Query()) ?: return emptyList()
        return cursor.use { c ->
            val idCol = c.getColumnIndex(DownloadManager.COLUMN_ID)
            val titleCol = c.getColumnIndex(DownloadManager.COLUMN_TITLE)
            val statusCol = c.getColumnIndex(DownloadManager.COLUMN_STATUS)
            val mimeCol = c.getColumnIndex(DownloadManager.COLUMN_MEDIA_TYPE)
            buildList {
                while (c.moveToNext()) {
                    val status = c.getInt(statusCol)
                    val id = c.getLong(idCol)
                    add(
                        DownloadItem(
                            id = id,
                            title = c.getString(titleCol).orEmpty().ifBlank {
                                activity.getString(R.string.downloads)
                            },
                            status = status,
                            mimeType = c.getString(mimeCol),
                            contentUri = if (status == DownloadManager.STATUS_SUCCESSFUL) {
                                manager.getUriForDownloadedFile(id)?.toString()
                            } else {
                                null
                            },
                        ),
                    )
                }
            }
        }.sortedByDescending { it.id }
    }

    fun openDownload(item: DownloadItem) {
        val manager = activity.getSystemService(DownloadManager::class.java) ?: return
        val uri = manager.getUriForDownloadedFile(item.id)
        if (uri == null) {
            toast(R.string.download_file_missing)
            return
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, item.mimeType?.takeIf { it.isNotBlank() } ?: "*/*")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            activity.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            toast(R.string.download_open_failed)
        }
    }

    fun removeDownload(id: Long) {
        val manager = activity.getSystemService(DownloadManager::class.java) ?: return
        manager.remove(id)
    }

    private val activeWebView: WebView?
        get() = activeTab?.let { webViews[it.id] }

    private class PendingPopup(val openerId: Long, val openerUrl: String?, val linkUrl: String?)

    private fun createPopup(opener: WebView, openerId: Long, resultMsg: Message): Boolean {
        val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
        val hit = opener.hitTestResult
        val linkUrl = hit.extra?.takeIf { hit.type == WebView.HitTestResult.SRC_ANCHOR_TYPE }
        // Only one window may wait at a time, so popup floods cannot pile up.
        pendingPopups.keys.toList().forEach(::discardPopup)
        val id = nextId++
        pendingPopups[id] = PendingPopup(openerId, tabPageUrls[openerId], linkUrl)
        transport.webView = createWebView(id)
        resultMsg.sendToTarget()
        return true
    }

    /** Never lets the page itself go: a blocked app link leaves it on screen. */
    private fun handleExternalLink(url: String, tapped: Boolean) {
        val link = externalApps.resolve(url)
        when (ExternalLinkPolicy.decide(link?.allowed == true, link != null, tapped)) {
            ExternalLinkDecision.OPEN -> launchApp(link!!.intent)
            ExternalLinkDecision.ASK -> blockedAppLink = BlockedAppLink(nextId++, link!!.intent, link.app?.label)
            ExternalLinkDecision.DROP -> Unit
        }
    }

    /** Opens a tapped link to another site in the app the user allowed for it. */
    private fun openInAllowedApp(url: String, pageUrl: String?): Boolean {
        if (externalApps.allowed.isEmpty() || SiteKey.fromUrl(url) == SiteKey.fromUrl(pageUrl)) return false
        if (pageUrl != null && adblock.isFilteringEnabledFor(pageUrl) && isAdNavigation(url, pageUrl)) return false
        return launchApp(externalApps.resolveWeb(url) ?: return false)
    }

    private fun launchApp(intent: Intent): Boolean = try {
        activity.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        toast(R.string.app_link_failed)
        false
    } catch (_: SecurityException) {
        toast(R.string.app_link_failed)
        false
    }

    fun openBlockedAppLink() {
        val link = blockedAppLink ?: return
        blockedAppLink = null
        launchApp(link.intent)
    }

    fun dismissBlockedAppLink() {
        blockedAppLink = null
    }

    /** Returns true when the popup's own navigation to [url] must not continue. */
    private fun resolvePopup(id: Long, popup: PendingPopup, url: String): Boolean {
        val filtering = adblock.isFilteringEnabledFor(popup.openerUrl)
        val matches = filtering && popup.openerUrl != null && isAdNavigation(url, popup.openerUrl)
        val decision = if (filtering) {
            PopupPolicy.decide(url, popup.openerUrl, popup.linkUrl, matches)
        } else {
            PopupDecision.OPEN
        }
        when (decision) {
            PopupDecision.OPEN -> {
                adoptPopup(id, popup, url)
                registerScriptlets(id, webViews.getValue(id), url)
                return false
            }
            PopupDecision.ASK -> blockedPopup = BlockedPopup(id, url)
            PopupDecision.BLOCK -> discardPopupLater(id)
        }
        return true
    }

    private fun adoptPopup(id: Long, popup: PendingPopup, url: String) {
        pendingPopups.remove(id)
        popup.openerUrl?.let { popupOpeners[id] = it }
        val openerIndex = tabs.indexOfFirst { it.id == popup.openerId }
        val index = if (openerIndex >= 0) openerIndex + 1 else tabs.size
        tabs.add(index, BrowserTab(id = id, url = url, loading = true, openerId = popup.openerId))
        activeTabId = id
        showActiveTab()
        persistTabs()
    }

    /**
     * Destroying a WebView inside its own callback is unsafe. Posting on the popup's own view would
     * never run, because it is not attached to a window.
     */
    private fun discardPopupLater(id: Long) {
        activity.window.decorView.post { discardPopup(id) }
    }

    private fun discardPopup(id: Long) {
        if (pendingPopups.remove(id) == null) return
        if (blockedPopup?.id == id) blockedPopup = null
        destroyWebView(id)
    }

    fun openBlockedPopup() {
        val blocked = blockedPopup ?: return
        blockedPopup = null
        val popup = pendingPopups[blocked.id] ?: return
        adoptPopup(blocked.id, popup, blocked.url)
        loadWithAdblock(blocked.id, webViews.getValue(blocked.id), blocked.url, popup.openerUrl)
    }

    fun dismissBlockedPopup() {
        blockedPopup?.let { discardPopup(it.id) }
    }

    private fun createWebView(tabId: Long): WebView {
        startWeb()
        val webView = PullRefreshWebView(activity) { reload() }
        // Must come first: a WebView that was used cannot change its profile.
        webProfile?.let { WebViewCompat.setProfile(webView, it.name) }
        webView.layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            safeBrowsingEnabled = true
            mediaPlaybackRequiresUserGesture = true
            javaScriptCanOpenWindowsAutomatically = false
            // Windows are handled in onCreateWindow; otherwise popups replace the page.
            setSupportMultipleWindows(true)
            setGeolocationEnabled(true)
            // Like other browsers: a page without a viewport is made to fit the screen.
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            // Buang penanda WebView ("; wv" / "Version/4.0") agar situs seperti Google
            // tidak menganggap browser ini embedded WebView dan memicu verifikasi manusia.
            userAgentString = userAgentString
                .replace("; wv", "")
                .replace(" Version/4.0", "")
        }
        baseUserAgents[tabId] = webView.settings.userAgentString
        webView.addJavascriptInterface(TranslationBridge(tabId), BRIDGE_NAME)
        val pageFiles = PageFileBridge({ pageFile }) { page, name, mimeType, complete ->
            activity.runOnUiThread { onPageFile(tabId, page, name, mimeType, complete) }
        }
        webView.addJavascriptInterface(pageFiles, PAGE_FILE_BRIDGE)
        cookies.setAcceptCookie(true)
        installContentScript(tabId, webView)
        if (!keepsNothing) {
            val token = UUID.randomUUID().toString().replace("-", "")
            tabExtensionTokens[tabId] = token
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

        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest,
            ): WebResourceResponse? {
                if (!keepsNothing) {
                    serveExtensionAsset(extensions, request.url.toString())?.let { return it }
                }
                if (request.isForMainFrame) return null
                val response = filterRequest(adblock, request, tabPageUrls[tabId])
                if (response == null && acceptsHtml(request)) {
                    val frameUrl = request.url.toString()
                    view.post { registerScriptlets(tabId, view, frameUrl) }
                }
                return response
            }

            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest,
            ): Boolean {
                val url = request.url?.toString() ?: return false
                val popup = pendingPopups[tabId]
                // Frames included: an ad frame can open another app just as well as the page.
                if (ExternalLinkPolicy.isExternal(url)) {
                    // A popup only exists because of a tap.
                    handleExternalLink(url, tapped = popup != null || request.hasGesture())
                    if (popup != null) discardPopupLater(tabId)
                    return true
                }
                if (!request.isForMainFrame) return false
                if (popup != null) {
                    if (!isWebUrl(url)) return true
                    if (popup.linkUrl == url && openInAllowedApp(url, popup.openerUrl)) {
                        discardPopupLater(tabId)
                        return true
                    }
                    return resolvePopup(tabId, popup, url)
                }
                if (!isWebUrl(url)) return false
                requestedUrls[tabId] = url
                val current = tabPageUrls[tabId]
                if (request.hasGesture() && openInAllowedApp(url, current)) return true
                val isGet = request.method.equals("GET", ignoreCase = true)
                // The user agent has to change before the request is sent.
                val switches = isGet && isDesktopSite(url) != hasDesktopAgent(tabId, view)
                if (!adblock.isReady() || !adblock.isFilteringEnabledFor(url)) {
                    if (switches) loadWithAdblock(tabId, view, url, referer = current)
                    return switches
                }
                if (current != null && isAdNavigation(url, current)) return true
                // A redirect may re-add stripped parameters, so only clean direct navigations.
                val cleaned = if (isGet && !request.isRedirect) cleanUrl(url, current) else url
                if (cleaned != url || switches) {
                    loadWithAdblock(tabId, view, cleaned, referer = current)
                    return true
                }
                registerScriptlets(tabId, view, url)
                return false
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                val current = url?.takeIf { it.isNotEmpty() && it != "about:blank" }
                val popup = pendingPopups[tabId]
                if (popup != null) {
                    // Form posts reach a new window without shouldOverrideUrlLoading.
                    if (current == null || !isWebUrl(current)) return
                    if (resolvePopup(tabId, popup, current)) {
                        view.stopLoading()
                        return
                    }
                }
                if (current != null) mainFrameErrors.remove(tabId)
                if (search?.tabId == tabId) closeFind()
                cancelLogins(tabId)
                endMedia(tabId)
                resetTranslation(tabId)
                if (favicon != null) {
                    tabIcons[tabId] = favicon
                    recordSiteIcon(current ?: view.url, favicon)
                }
                thumbnails.remove(tabId)
                if (current != null && isWebUrl(current)) {
                    tabPageUrls[tabId] = current
                    injectContentScriptFallback(view)
                    // Back, forward and new windows do not pass shouldOverrideUrlLoading.
                    if (isDesktopSite(current) != hasDesktopAgent(tabId, view)) {
                        applyDesktopMode(tabId, view, current)
                        view.reload()
                    }
                }
                updateTab(tabId) {
                    it.copy(
                        url = current ?: it.url,
                        // The end of an error page is not always reported.
                        loading = tabId !in mainFrameErrors,
                        progress = 0,
                        canGoBack = view.canGoBack(),
                        canGoForward = view.canGoForward(),
                    )
                }
                persistTabs()
            }

            // Without this Android closes the whole app when the renderer dies.
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                onRendererGone(tabId, view, detail.didCrash())
                return true
            }

            override fun onPageCommitVisible(view: WebView, url: String?) {
                applyDesktopOverrides(tabId, view)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                (view as? PullRefreshWebView)?.finishRefresh()
                httpErrors.remove(tabId)?.let { status ->
                    view.evaluateJavascript("location.protocol") { protocol ->
                        if (webViews[tabId] === view && protocol == "\"chrome-error:\"") showError(tabId, view, url.orEmpty(), "HTTP $status")
                    }
                }
                val current = url?.takeIf { it.isNotEmpty() && it != "about:blank" }
                if (current != null && isWebUrl(current)) {
                    tabPageUrls[tabId] = current
                }
                updateTab(tabId) {
                    it.copy(
                        url = current ?: it.url,
                        loading = false,
                        progress = 100,
                        canGoBack = view.canGoBack(),
                        canGoForward = view.canGoForward(),
                    )
                }
                if (current != null && isWebUrl(current)) {
                    recordVisit(current, view.title?.trim().orEmpty())
                }
                view.post {
                    // A picture taken from the screen is on its way.
                    if (webViews[tabId] === view && pageCopy?.tabId != tabId) captureThumbnail(tabId, view)
                }
                if (current != null && isWebUrl(current)) {
                    applyDesktopOverrides(tabId, view)
                }
                if (current != null && isWebUrl(current) && tabId !in mainFrameErrors) {
                    detectTranslation(tabId, view)
                }
                if (current != null) injectPageExtensions(tabId, view, current)
                persistTabs()
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                if (url.isNullOrEmpty() || url == "about:blank") return
                val previousUrl = tabs.firstOrNull { it.id == tabId }?.url
                val isLoading = tabs.firstOrNull { it.id == tabId }?.loading == true
                if (isWebUrl(url)) tabPageUrls[tabId] = url
                val origin = SiteKey.originRule(url)
                sitePermissions.onVisit(tabId, origin)
                applyAutoplay(tabId, view, origin)
                updateTab(tabId) {
                    it.copy(
                        url = url,
                        canGoBack = view.canGoBack(),
                        canGoForward = view.canGoForward(),
                    )
                }
                if (url != previousUrl && isWebUrl(url)) {
                    resetTranslation(tabId)
                    if (!isLoading) {
                        view.postDelayed({
                            if (!disposed) detectTranslation(tabId, view)
                        }, 400L)
                    }
                }
            }

            override fun onReceivedHttpAuthRequest(view: WebView, handler: HttpAuthHandler, host: String, realm: String) {
                val addresses = listOf(tabPageUrls[tabId], requestedUrls[tabId], tabs.firstOrNull { it.id == tabId }?.url)
                // Not for a part from elsewhere, such as a picture: the user would think that the page asks.
                if (addresses.none { it != null && Uri.parse(it).host.equals(host, ignoreCase = true) }) return handler.cancel()
                httpLogins += HttpLogin(tabId, host, refused = !handler.useHttpAuthUsernamePassword(), handler)
            }

            /** Android cancels these too, but says nothing more and leaves the page empty. */
            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                handler.cancel()
                val failed = stripFragment(error.url)
                // It does not tell whether this was the page or only a part of it.
                if (listOf(tabPageUrls[tabId], requestedUrls[tabId], view.url).none { it != null && stripFragment(it) == failed }) return
                val code = when (error.primaryError) {
                    SslError.SSL_EXPIRED, SslError.SSL_NOTYETVALID, SslError.SSL_DATE_INVALID -> "ERR_CERT_DATE_INVALID"
                    SslError.SSL_IDMISMATCH -> "ERR_CERT_COMMON_NAME_INVALID"
                    SslError.SSL_UNTRUSTED -> "ERR_CERT_AUTHORITY_INVALID"
                    else -> "ERR_CERT_INVALID"
                }
                showError(tabId, view, error.url, code)
            }

            /** Without content of its own such an answer becomes Android's error page, which onReceivedError does not report. */
            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                if (request.isForMainFrame) httpErrors[tabId] = response.statusCode
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError,
            ) {
                if (request.isForMainFrame) showError(tabId, view, request.url?.toString().orEmpty(), error.description?.toString().orEmpty())
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onReceivedIcon(view: WebView, icon: Bitmap?) {
                if (icon != null) {
                    tabIcons[tabId] = icon
                    val url = view.url ?: tabs.firstOrNull { it.id == tabId }?.url
                    recordSiteIcon(url, icon)
                }
            }

            override fun onShowCustomView(view: View, callback: CustomViewCallback) =
                enterFullscreen(tabId, webView, view, callback)

            override fun onHideCustomView() {
                if (fullscreen?.tabId == tabId) exitFullscreen()
            }

            override fun onCreateWindow(
                view: WebView,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message,
            ): Boolean = isUserGesture && !pendingPopups.containsKey(tabId) &&
                createPopup(view, tabId, resultMsg)

            override fun onCloseWindow(window: WebView) {
                if (webViews[tabId] !== window) return
                window.post { if (tabId in pendingPopups) discardPopup(tabId) else closeTab(tabId) }
            }

            override fun onPermissionRequest(request: PermissionRequest) {
                val wanted = request.resources.map {
                    when (it) {
                        PermissionRequest.RESOURCE_VIDEO_CAPTURE -> SitePermission.CAMERA
                        PermissionRequest.RESOURCE_AUDIO_CAPTURE -> SitePermission.MICROPHONE
                        PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID -> SitePermission.PROTECTED_MEDIA
                        // MIDI stays off.
                        else -> return request.deny()
                    }
                }.toSet()
                requestPermission(tabId, webView, request.origin.toString(), wanted, request) { allowed ->
                    if (allowed) request.grant(request.resources) else request.deny()
                }
            }

            override fun onShowFileChooser(
                view: WebView,
                callback: ValueCallback<Array<Uri>>,
                params: FileChooserParams,
            ): Boolean {
                val multiple = params.mode == FileChooserParams.MODE_OPEN_MULTIPLE
                // Only the page on screen, and no folders; the WebView then tells the page that nothing was picked.
                if (tabId != activeTabId || !multiple && params.mode != FileChooserParams.MODE_OPEN) return false
                fileRequest?.let { finishFileRequest(it, emptyList()) }
                fileRequest = FileRequest(tabId, params.acceptTypes.orEmpty().toList(), multiple, callback)
                return true
            }

            override fun onPermissionRequestCanceled(request: PermissionRequest) {
                permissionPrompts.removeAll { it.source === request }
            }

            override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) =
                requestPermission(tabId, webView, origin, setOf(SitePermission.LOCATION), webView) { allowed ->
                    // Pov remembers the choice itself, so the WebView must not.
                    callback.invoke(origin, allowed, false)
                }

            override fun onGeolocationPermissionsHidePrompt() {
                permissionPrompts.removeAll { it.source === webView }
            }

            override fun onProgressChanged(view: WebView, newProgress: Int) {
                updateTab(tabId) {
                    if (it.progress == newProgress) it else it.copy(progress = newProgress)
                }
            }

            override fun onReceivedTitle(view: WebView, title: String?) {
                val clean = title?.trim().orEmpty()
                if (clean.isEmpty() || clean == "about:blank") return
                updateTab(tabId) { if (it.title == clean) it else it.copy(title = clean) }
                val currentUrl = tabs.firstOrNull { it.id == tabId }?.url
                if (currentUrl != null && isWebUrl(currentUrl)) {
                    updateHistoryTitle(currentUrl, clean)
                }
                persistTabs()
            }
        }

        webView.setOnLongClickListener { holdPage(tabId, webView) }
        webView.setDownloadListener { url, userAgent, disposition, mimeType, size ->
            offerDownload(tabId, webView, url, userAgent, disposition, mimeType, size)
        }

        webViews[tabId] = webView
        return webView
    }

    private fun showError(tabId: Long, view: WebView, url: String, code: String) {
        (view as? PullRefreshWebView)?.finishRefresh()
        mainFrameErrors.add(tabId)
        resetTranslation(tabId)
        updateTab(tabId) {
            it.copy(
                url = url.ifEmpty { it.url },
                loading = false,
                progress = 0,
                canGoBack = view.canGoBack(),
                canGoForward = view.canGoForward(),
            )
        }
        view.loadDataWithBaseURL("about:blank", errorPageHtml(activity, url, code), "text/html", "utf-8", null)
        persistTabs()
    }

    fun translationFor(tabId: Long?): TranslationUiState =
        if (tabId == null) TranslationUiState() else translationStates[tabId] ?: TranslationUiState()

    fun selectTranslateTarget(code: String) {
        val normalized = normalizeLanguageCode(code) ?: return
        if (!isSupportedLanguage(normalized)) return
        chosenTranslateTarget = normalized
        if (!incognito) store.saveTranslateTarget(normalized)
        val tabId = activeTab?.id ?: return
        val state = translationStates[tabId] ?: return
        if (state.phase == TranslationPhase.OFFERED && state.targetLanguage != normalized) {
            translationStates[tabId] = state.copy(targetLanguage = normalized)
        }
    }

    fun translateActiveTab(targetCode: String? = null) {
        val tab = activeTab ?: return
        if (!isWebUrl(tab.url)) return
        val target = normalizeLanguageCode(targetCode ?: translateTarget) ?: return
        if (!isSupportedLanguage(target)) return
        val webView = webViews[tab.id] ?: return
        selectTranslateTarget(target)
        translationSessions.remove(tab.id)?.cancelled?.set(true)
        val sessionId = UUID.randomUUID().toString()
        translationSessions[tab.id] = TranslationSession(id = sessionId, target = target)
        val previous = translationStates[tab.id]
        translationStates[tab.id] = TranslationUiState(
            phase = TranslationPhase.TRANSLATING,
            sourceLanguage = previous?.sourceLanguage.orEmpty(),
            targetLanguage = target,
            bannerDismissed = false,
        )
        webView.evaluateJavascript(translationBootstrapJs(sessionId), null)
    }

    fun restoreActiveTranslation() {
        val tab = activeTab ?: return
        val session = translationSessions.remove(tab.id)
        if (session != null) {
            session.cancelled.set(true)
            webViews[tab.id]?.evaluateJavascript(translationRestoreJs(session.id), null)
        }
        val state = translationStates[tab.id] ?: return
        if (state.phase == TranslationPhase.TRANSLATED) {
            translationStates[tab.id] = state.copy(
                phase = TranslationPhase.OFFERED,
                bannerDismissed = true,
                failure = null,
            )
        }
    }

    fun dismissTranslationBanner() {
        val tabId = activeTab?.id ?: return
        val state = translationStates[tabId] ?: return
        translationStates[tabId] = state.copy(bannerDismissed = true)
    }

    fun retryTranslation() {
        val tabId = activeTab?.id ?: return
        val state = translationStates[tabId] ?: return
        translateActiveTab(state.targetLanguage.ifBlank { translateTarget })
    }

    fun toggleDesktopMode() {
        val tab = activeTab ?: return
        val site = SiteKey.fromUrl(tab.url) ?: return
        saveDesktopSites(if (site in desktopSites) desktopSites - site else desktopSites + site)
        val webView = webViews[tab.id] ?: return
        applyDesktopMode(tab.id, webView, tab.url)
        resetTranslation(tab.id)
        webView.reload()
    }

    fun isDesktopSite(url: String?): Boolean = desktopSites.isNotEmpty() && SiteKey.fromUrl(url) in desktopSites

    private fun saveDesktopSites(sites: Set<String>) {
        if (sites == desktopSites) return
        desktopSites = sites
        if (!incognito) store.saveDesktopSites(sites)
    }

    private fun hasDesktopAgent(tabId: Long, webView: WebView): Boolean =
        webView.settings.userAgentString != baseUserAgents[tabId]

    private fun applyDesktopMode(tabId: Long, webView: WebView, url: String) {
        val base = baseUserAgents[tabId] ?: return
        val agent = if (isDesktopSite(url)) desktopUserAgent(base) else base
        // Setting it reloads a page that is still loading, even when nothing changes.
        if (webView.settings.userAgentString != agent) webView.settings.userAgentString = agent
    }

    private fun applyDesktopOverrides(tabId: Long, webView: WebView) {
        if (hasDesktopAgent(tabId, webView)) {
            webView.evaluateJavascript(DESKTOP_MODE_JS, null)
        }
    }

    private fun desktopUserAgent(baseUserAgent: String): String {
        val version = Regex("""Chrome/([\d.]+)""").find(baseUserAgent)?.groupValues?.getOrNull(1) ?: "120.0.0.0"
        return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/$version Safari/537.36"
    }

    private fun detectTranslation(tabId: Long, view: WebView) {
        // An app has no translation bar.
        if (webApp != null) return
        val tab = tabs.firstOrNull { it.id == tabId } ?: return
        if (!isWebUrl(tab.url)) return
        val generation = detectionGenerations[tabId] ?: 0L
        view.evaluateJavascript(TRANSLATION_DETECT_JS) { result ->
            if (disposed) return@evaluateJavascript
            if ((detectionGenerations[tabId] ?: 0L) != generation) return@evaluateJavascript
            val currentTab = tabs.firstOrNull { it.id == tabId } ?: return@evaluateJavascript
            if (!isWebUrl(currentTab.url)) return@evaluateJavascript
            val existing = translationStates[tabId]
            if (existing != null && existing.phase != TranslationPhase.IDLE) return@evaluateJavascript
            val page = parseDetectedPage(result) ?: return@evaluateJavascript
            val detected = detectLanguageFromSample(page.lang, page.sample) ?: return@evaluateJavascript
            if (sameLanguage(detected, translateTarget)) return@evaluateJavascript
            translationStates[tabId] = TranslationUiState(
                phase = TranslationPhase.OFFERED,
                sourceLanguage = detected,
                targetLanguage = translateTarget,
            )
        }
    }

    private fun resetTranslation(tabId: Long) {
        translationSessions.remove(tabId)?.cancelled?.set(true)
        translationStates.remove(tabId)
        detectionGenerations[tabId] = (detectionGenerations[tabId] ?: 0L) + 1L
    }

    private fun failTranslation(tabId: Long, sessionId: String, failure: TranslationFailure) {
        val session = translationSessions[tabId] ?: return
        if (session.id != sessionId) return
        val state = translationStates[tabId] ?: return
        if (state.phase != TranslationPhase.TRANSLATING) return
        session.cancelled.set(true)
        translationSessions.remove(tabId)
        webViews[tabId]?.evaluateJavascript(translationRestoreJs(sessionId), null)
        translationStates[tabId] = state.copy(
            phase = TranslationPhase.ERROR,
            bannerDismissed = false,
            failure = failure,
        )
    }

    private inner class TranslationBridge(private val tabId: Long) {
        @JavascriptInterface
        fun submitBatch(sessionId: String, batchIndex: Int, batchCount: Int, payloadJson: String) {
            activity.runOnUiThread {
                if (disposed) return@runOnUiThread
                val session = translationSessions[tabId] ?: return@runOnUiThread
                if (session.id != sessionId) return@runOnUiThread
                if (batchCount <= 0 || batchIndex !in 0 until batchCount) return@runOnUiThread
                if (session.batchCount >= 0 && session.batchCount != batchCount) return@runOnUiThread
                session.batchCount = batchCount
                if (batchIndex in session.completed || batchIndex in session.inFlight) return@runOnUiThread
                val items = parseTranslationPayload(payloadJson)
                if (items == null) {
                    failTranslation(tabId, sessionId, TranslationFailure.FAILED)
                    return@runOnUiThread
                }
                val webView = webViews[tabId]
                if (webView == null) {
                    failTranslation(tabId, sessionId, TranslationFailure.FAILED)
                    return@runOnUiThread
                }
                session.inFlight.add(batchIndex)
                val userAgent = runCatching { webView.settings.userAgentString }.getOrNull().orEmpty()
                val target = session.target
                val activeSession = session
                translationExecutor.execute {
                    if (disposed || activeSession.cancelled.get()) return@execute
                    val result = runCatching {
                        GoogleTranslateClient.translate(items.map { it.text }, target, userAgent)
                    }
                    if (disposed || activeSession.cancelled.get()) return@execute
                    webView.post {
                        if (disposed) return@post
                        val current = translationSessions[tabId]
                        if (current == null || current.id != sessionId) return@post
                        result.onSuccess { response ->
                            val itemsJson = buildTranslatedItemsJson(items.map { it.id }, response.translations)
                            webView.evaluateJavascript(
                                translationApplyJs(sessionId, batchIndex, itemsJson),
                                null,
                            )
                            current.inFlight.remove(batchIndex)
                            current.completed.add(batchIndex)
                            val source = response.sourceLanguage
                            if (source != null && source.isNotBlank()) {
                                current.sourceLanguage = source
                                val state = translationStates[tabId]
                                if (state != null && state.sourceLanguage.isBlank()) {
                                    translationStates[tabId] = state.copy(sourceLanguage = source)
                                }
                            }
                            val latest = translationStates[tabId]
                            if (latest != null && latest.phase == TranslationPhase.TRANSLATING) {
                                translationStates[tabId] = latest.copy(
                                    phase = TranslationPhase.TRANSLATED,
                                    bannerDismissed = false,
                                    failure = null,
                                )
                            }
                        }.onFailure {
                            val latest = translationStates[tabId]
                            if (latest != null && latest.phase == TranslationPhase.TRANSLATED) {
                                current.inFlight.remove(batchIndex)
                            } else {
                                failTranslation(tabId, sessionId, TranslationFailure.FAILED)
                            }
                        }
                    }
                }
            }
        }

        @JavascriptInterface
        fun noText(sessionId: String) {
            activity.runOnUiThread {
                if (disposed) return@runOnUiThread
                val session = translationSessions[tabId] ?: return@runOnUiThread
                if (session.id != sessionId) return@runOnUiThread
                session.cancelled.set(true)
                translationSessions.remove(tabId)
                val state = translationStates[tabId] ?: return@runOnUiThread
                if (state.phase == TranslationPhase.TRANSLATING) {
                    translationStates[tabId] = state.copy(
                        phase = TranslationPhase.ERROR,
                        bannerDismissed = false,
                        failure = TranslationFailure.NO_TEXT,
                    )
                }
            }
        }
    }

    private fun loadWithAdblock(
        tabId: Long,
        webView: WebView,
        url: String,
        referer: String? = null,
        saved: Bundle? = null,
    ) {
        val generation = loadCounter.incrementAndGet()
        tabLoadGenerations[tabId] = generation
        if (!isWebUrl(url)) {
            tabPageUrls.remove(tabId)
            webView.loadUrl(url)
            return
        }
        val target = if (adblock.isFilteringEnabledFor(url)) cleanUrl(url, referer) else url
        tabPageUrls[tabId] = target
        registerScriptlets(tabId, webView, target) {
            if (tabLoadGenerations[tabId] != generation || webViews[tabId] !== webView) {
                return@registerScriptlets
            }
            applyDesktopMode(tabId, webView, target)
            if (saved != null && webView.restoreState(saved) != null) return@registerScriptlets
            if (referer == null) {
                webView.loadUrl(target)
            } else {
                webView.loadUrl(target, mapOf("Referer" to referer))
            }
        }
    }

    private fun acceptsHtml(request: WebResourceRequest): Boolean =
        request.requestHeaders.orEmpty().any { (name, value) ->
            name.equals("Accept", ignoreCase = true) && value.contains("text/html")
        }

    /** Matches `$popup` and `$document` rules for a navigation to another site. */
    private fun isAdNavigation(url: String, sourceUrl: String): Boolean =
        SiteKey.fromUrl(url) != SiteKey.fromUrl(sourceUrl) &&
            runCatching { PovCore.nativeCheckNetwork(url, sourceUrl, "popup,document", "GET") }
                .getOrNull() != null

    private fun cleanUrl(url: String, sourceUrl: String?): String =
        runCatching { PovCore.nativeRewriteNavigation(url, sourceUrl.orEmpty()) }.getOrNull() ?: url

    // ---- Adblock content scripts ----

    /** Scriptlets registered per origin, so they also run under a strict page CSP. */
    private class TabScriptlets(val revision: Int) {
        /** A null handler marks an origin without scriptlets. */
        val handlers = LinkedHashMap<String, ScriptHandler?>()
    }

    private val documentStartSupported: Boolean
        get() = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)

    @SuppressLint("JavascriptInterface")
    private fun installContentScript(tabId: Long, webView: WebView) {
        webView.addJavascriptInterface(
            AdblockBridge(adblock) { tabPageUrls[tabId] },
            AdblockContentScript.bridgeName,
        )
        // Must stay the first registered script: it disables scriptlets on excepted sites.
        if (documentStartSupported) {
            WebViewCompat.addDocumentStartJavaScript(
                webView,
                AdblockContentScript.source(activity),
                setOf("*"),
            )
            WebViewCompat.addDocumentStartJavaScript(webView, PAGE_FILE_JS, setOf("*"))
            WebViewCompat.addDocumentStartJavaScript(webView, PAGE_POSTER_JS, setOf("*"))
            if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                WebViewCompat.addWebMessageListener(webView, PAGE_MEDIA_PORT, setOf("*")) { view, message, _, isMainFrame, reply ->
                    onPageMedia(tabId, view, message.data, isMainFrame, reply)
                }
                WebViewCompat.addDocumentStartJavaScript(webView, PAGE_MEDIA_JS, setOf("*"))
            }
        }
    }

    private fun injectContentScriptFallback(webView: WebView) {
        if (documentStartSupported) return
        webView.evaluateJavascript(AdblockContentScript.source(activity), null)
        webView.evaluateJavascript(PAGE_FILE_JS, null)
        webView.evaluateJavascript(PAGE_POSTER_JS, null)
    }

    private fun registerScriptlets(
        tabId: Long,
        webView: WebView,
        url: String,
        onReady: () -> Unit = {},
    ) {
        val origin = SiteKey.originRule(url)
        val known = tabScriptlets[tabId]?.takeIf { it.revision == adblock.engineRevision }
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
            if (webViews[tabId] === webView) addScriptlets(tabId, webView, origin, script)
            onReady()
        }
    }

    private fun addScriptlets(tabId: Long, webView: WebView, origin: String, script: String) {
        val current = tabScriptlets[tabId]
        val scriptlets = if (current?.revision == adblock.engineRevision) {
            current
        } else {
            current?.handlers?.values?.forEach { it?.remove() }
            TabScriptlets(adblock.engineRevision).also { tabScriptlets[tabId] = it }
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

    // ---- Adblock policy toggles (reload only when the active page is affected) ----

    fun setGlobalAdblockEnabled(enabled: Boolean) {
        val activeUrl = activeTab?.url
        val hadWebUrl = activeUrl != null && isWebUrl(activeUrl)
        val before = hadWebUrl && adblock.isFilteringEnabledFor(activeUrl)
        adblock.setGlobalEnabled(enabled)
        val after = hadWebUrl && adblock.isFilteringEnabledFor(activeUrl)
        if (hadWebUrl && before != after) reload()
    }

    fun setSkipCountdownEnabled(enabled: Boolean) {
        adblock.updateSkipCountdown(enabled)
        if (adblock.isFilteringEnabledFor(activeTab?.url)) reload()
    }

    fun setSiteAdblockEnabled(site: String, enabled: Boolean) {
        val activeUrl = activeTab?.url
        val hadWebUrl = activeUrl != null && isWebUrl(activeUrl)
        val before = hadWebUrl && adblock.isFilteringEnabledFor(activeUrl)
        adblock.setSiteEnabled(site, enabled)
        val after = hadWebUrl && adblock.isFilteringEnabledFor(activeUrl)
        if (hadWebUrl && before != after) reload()
    }

    fun removeAdblockException(site: String) {
        val activeUrl = activeTab?.url
        val hadWebUrl = activeUrl != null && isWebUrl(activeUrl)
        val before = hadWebUrl && adblock.isFilteringEnabledFor(activeUrl)
        adblock.removeException(site)
        val after = hadWebUrl && adblock.isFilteringEnabledFor(activeUrl)
        if (hadWebUrl && before != after) reload()
    }

    private fun updateTab(id: Long, transform: (BrowserTab) -> BrowserTab) {
        val index = tabs.indexOfFirst { it.id == id }
        if (index >= 0) tabs[index] = transform(tabs[index])
    }

    private fun recordVisit(url: String, title: String) {
        if (keepsNothing || !isWebUrl(url)) return
        val existing = history.indexOfFirst { it.url == url }
        val previous = if (existing >= 0) history.removeAt(existing) else null
        val entry = HistoryEntry(
            url = url,
            title = title.trim().ifEmpty { previous?.title?.ifEmpty { url } ?: url },
            timestamp = System.currentTimeMillis(),
            visits = (previous?.visits ?: 0) + 1,
        )
        history.add(0, entry)
        while (history.size > MAX_HISTORY) {
            history.removeAt(history.lastIndex)
        }
        store.saveHistory(history)
    }

    private fun updateHistoryTitle(url: String, title: String) {
        if (keepsNothing || !isWebUrl(url) || title.isBlank()) return
        val index = history.indexOfFirst { it.url == url }
        if (index < 0) return
        val entry = history[index]
        if (entry.title == title) return
        history[index] = entry.copy(title = title)
        store.saveHistory(history)
    }

    fun thumbnailFor(id: Long): Bitmap? = thumbnails[id]

    fun iconFor(id: Long): Bitmap? = tabIcons[id]

    fun siteIconFor(url: String): Bitmap? = siteHost(url)?.let { siteIcons[it] }

    /** Loads the saved icon of a site; with [fetch] a missing one is asked from the site itself. */
    fun requestSiteIcon(url: String, fetch: Boolean = true) {
        // Incognito keeps only icons the page itself provides; no network fetch, no disk cache.
        if (incognito) return
        val host = siteHost(url) ?: return
        if (siteIcons.containsKey(host) || !requestedSiteIcons.add(host)) return
        val submitted = submitIconTask {
            val icon = runCatching { BitmapFactory.decodeFile(siteIconFile(host).path) }.getOrNull()
            if (icon == null && fetch) {
                runCatching { iconFetcher.execute { fetchSiteIcon(host) } }
                return@submitIconTask
            }
            activity.runOnUiThread {
                if (disposed) return@runOnUiThread
                if (icon != null) siteIcons[host] = icon else requestedSiteIcons.remove(host)
            }
        }
        if (!submitted) requestedSiteIcons.remove(host)
    }

    private fun recordSiteIcon(url: String?, icon: Bitmap) {
        val host = siteHost(url ?: return) ?: return
        if (siteIcons[host] === icon) return
        siteIcons[host] = icon
        if (!incognito) submitIconTask { saveSiteIcon(host, icon) }
    }

    private fun submitIconTask(task: () -> Unit): Boolean = runCatching {
        iconExecutor.execute(task)
    }.isSuccess

    private fun saveSiteIcon(host: String, icon: Bitmap) {
        runCatching {
            val dir = siteIconDir()
            dir.mkdirs()
            FileOutputStream(siteIconFile(host)).use { out ->
                icon.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
        }
    }

    private fun fetchSiteIcon(host: String) {
        val icon = runCatching {
            val bytes = loadBytes("https://$host/favicon.ico", MAX_ICON_BYTES) { mapOf("User-Agent" to "Mozilla/5.0") } ?: return
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            options.inJustDecodeBounds = false
            options.inSampleSize = (minOf(options.outWidth, options.outHeight) / ICON_PX).coerceAtLeast(1)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        }.getOrNull() ?: return
        activity.runOnUiThread {
            // The page itself may have given one in the meantime.
            if (disposed || siteIcons.containsKey(host)) return@runOnUiThread
            siteIcons[host] = icon
            submitIconTask { saveSiteIcon(host, icon) }
        }
    }

    private fun siteIconDir(): File = Profiles.iconDir(activity, profile.id)

    private fun siteIconFile(host: String): File =
        File(siteIconDir(), host.replace(Regex("[^a-z0-9.-]"), "_") + ".png")

    private fun siteHost(url: String): String? = runCatching { Uri.parse(url).host }
        .getOrNull()
        ?.lowercase()
        ?.removePrefix("www.")
        ?.takeIf { it.isNotEmpty() }

    /** The page as it was on the screen, with the address bar still over its lower edge. */
    private class PageCopy(val tabId: Long, val bitmap: Bitmap) {
        var ready = false

        /** Drawn in the meantime when the picture could not wait; its lower edge completes the copy. */
        var drawn: Bitmap? = null
    }

    private var pageCopy: PageCopy? = null

    /**
     * Copies the pixels of the page from the screen. Call before anything moves or covers it. Drawing the
     * WebView into a bitmap instead leaves out videos and WebGL.
     */
    fun copyPage() {
        pageCopy = null
        val tab = activeTab ?: return
        val view = webViews[tab.id] ?: return
        if (tab.url == HOME_PAGE || !view.isAttachedToWindow || view.width <= 0 || view.height <= 0) return
        val frame = view.parent as? PageFrame ?: return
        val (x, y) = IntArray(2).also(frame::getLocationInWindow)
        val copy = PageCopy(tab.id, pictureFor(frame))
        pageCopy = copy
        // The window has no surface while the app is in the background.
        runCatching {
            PixelCopy.request(activity.window, Rect(x, y, x + frame.width, y + frame.height), copy.bitmap, { result ->
                val drawn = copy.drawn
                when {
                    result != PixelCopy.SUCCESS -> if (pageCopy === copy) pageCopy = null
                    drawn == null -> copy.ready = true
                    tabs.any { it.id == copy.tabId } && thumbnails[copy.tabId] in setOf(drawn, null) -> {
                        val top = barTop(frame, copy.bitmap)
                        val edge = Rect(0, top, copy.bitmap.width, copy.bitmap.height)
                        Canvas(copy.bitmap).drawBitmap(drawn, edge, edge, null)
                        thumbnails[copy.tabId] = copy.bitmap
                    }
                }
            }, Handler(Looper.getMainLooper()))
        }.onFailure { pageCopy = null }
    }

    /** The page went on without a new picture, so the copy is out of date. */
    fun dropPageCopy() {
        pageCopy = null
    }

    fun captureActiveThumbnail() {
        val tab = activeTab ?: return
        if (tab.url == HOME_PAGE) return
        webViews[tab.id]?.let { captureThumbnail(tab.id, it) }
    }

    private fun captureThumbnail(tabId: Long, view: WebView) {
        // An app has no tab deck.
        if (webApp != null) return
        if (!view.isAttachedToWindow || view.width <= 0 || view.height <= 0) return
        val frame = view.parent as? PageFrame ?: return
        val copy = pageCopy?.takeIf { it.tabId == tabId }
        pageCopy = null
        if (copy?.ready == true) {
            val canvas = Canvas(copy.bitmap)
            canvas.clipRect(0, barTop(frame, copy.bitmap), copy.bitmap.width, copy.bitmap.height)
            canvas.drawColor(frame.barColor)
            drawPage(view, canvas)
            thumbnails[tabId] = copy.bitmap
            return
        }
        val bitmap = pictureFor(frame)
        val canvas = Canvas(bitmap)
        canvas.drawColor(frame.barColor)
        drawPage(view, canvas)
        copy?.drawn = bitmap
        if (isBlankThumbnail(bitmap, barTop(frame, bitmap))) return
        thumbnails[tabId] = bitmap
    }

    private fun pictureFor(view: View): Bitmap {
        val budgetWidth = sqrt(PICTURE_PIXEL_BUDGET.toDouble() * view.width / view.height).toInt()
        val width = minOf(view.width, budgetWidth).coerceAtLeast(1)
        val height = (view.height.toFloat() * width / view.width).toInt().coerceAtLeast(1)
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    }

    private fun drawPage(view: WebView, canvas: Canvas) {
        val scale = canvas.width.toFloat() / view.width
        canvas.scale(scale, scale)
        canvas.clipRect(0, 0, view.width, view.height)
        // A view draws its whole content; its parent normally applies the scroll position.
        canvas.translate(-view.scrollX.toFloat(), -view.scrollY.toFloat())
        view.draw(canvas)
    }

    /** Where the address bar, or its shadow on a page behind it, starts in a [picture] of [frame]. */
    private fun barTop(frame: PageFrame, picture: Bitmap): Int {
        val covered = if (frame.paddingBottom > 0) frame.paddingBottom else frame.barSpace + (6 * activity.resources.displayMetrics.density).toInt()
        return picture.height - covered * picture.width / frame.width
    }

    private fun isBlankThumbnail(bitmap: Bitmap, height: Int): Boolean {
        val stepX = (bitmap.width / 6).coerceAtLeast(1)
        val stepY = (height / 6).coerceAtLeast(1)
        val first = bitmap.getPixel(0, 0)
        for (y in stepY until height step stepY) {
            for (x in stepX until bitmap.width step stepX) {
                if (bitmap.getPixel(x, y) != first) return false
            }
        }
        return true
    }

    /** Delay only for tabs that are gone for good: late callbacks would otherwise update the tab with this [id]. */
    private fun destroyWebView(id: Long, delayMs: Long = 0) {
        tabsAboveBar.remove(id)
        thumbnails.remove(id)
        tabIcons.remove(id)
        popupOpeners.remove(id)
        linkOpeners.remove(id)
        savedPages.remove(id)
        lastCrash.remove(id)
        sitePermissions.onVisit(id, null)
        releaseWebView(id, delayMs)
    }

    /** Frees the page of a tab that stays open. */
    private fun releaseWebView(id: Long, delayMs: Long = 0) {
        if (fullscreen?.tabId == id) exitFullscreen()
        baseUserAgents.remove(id)
        mainFrameErrors.remove(id)
        requestedUrls.remove(id)
        httpErrors.remove(id)
        resetTranslation(id)
        tabLoadGenerations[id] = loadCounter.incrementAndGet()
        tabScriptlets.remove(id)
        tabPageUrls.remove(id)
        permissionPrompts.removeAll { it.tabId == id }
        cancelLogins(id)
        endMedia(id)
        if (search?.tabId == id) closeFind()
        if (fileRequest?.tabId == id) fileRequest = null
        val webView = webViews.remove(id) ?: return
        webView.removeJavascriptInterface(BRIDGE_NAME)
        webView.removeJavascriptInterface(PAGE_FILE_BRIDGE)
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.stopLoading()
        if (delayMs == 0L) {
            webView.destroy()
        } else {
            webView.onPause()
            Handler(Looper.getMainLooper()).postDelayed(webView::destroy, delayMs)
        }
    }

    private fun savePage(id: Long) {
        // An error page replaced the address in the WebView; the tab itself still knows it.
        if (id in mainFrameErrors || tabs.none { it.id == id }) return
        val state = Bundle()
        if (webViews[id]?.saveState(state) != null) savedPages[id] = state
    }

    private fun releaseHiddenPages() {
        for (id in webViews.keys - activeTabId - pendingPopups.keys - tabMedia.keys) {
            savePage(id)
            releaseWebView(id)
        }
        // Up to 7 MB each; a small one still shows which tab it is.
        for ((id, picture) in thumbnails.toMap()) {
            if (id == activeTabId || picture.width <= SMALL_PICTURE_WIDTH) continue
            thumbnails[id] = Bitmap.createScaledBitmap(picture, SMALL_PICTURE_WIDTH, picture.height * SMALL_PICTURE_WIDTH / picture.width, true)
        }
    }

    fun onVisible() {
        if (visible) return
        visible = true
        reloadRevoked()
        savedPages.keys.removeAll(webViews.keys)
        showActiveTab()
    }

    fun onHidden() {
        // Android may now end the process that renders the pages, and then it is too late to save them.
        webViews.keys.forEach(::savePage)
        visible = false
    }

    /** All pages share one renderer, so this runs for each of them. */
    private fun onRendererGone(id: Long, view: WebView, crashed: Boolean) {
        if (webViews[id] !== view) return
        if (id in pendingPopups) return discardPopup(id)
        // Only what onHidden saved can still be used.
        if (visible) savedPages.remove(id)
        releaseWebView(id)
        val saved = id in savedPages
        updateTab(id) { it.copy(loading = false, canGoBack = saved && it.canGoBack, canGoForward = saved && it.canGoForward) }
        if (id != activeTabId || disposed) return
        val now = SystemClock.elapsedRealtime()
        val again = crashed && now - (lastCrash.put(id, now) ?: -CRASH_LOOP_MS) < CRASH_LOOP_MS
        // Later, so that the new page does not start in the renderer that is going away.
        activity.window.decorView.post {
            if (disposed || activeTabId != id || webViews[id] != null) return@post
            // A page that crashes every time would otherwise reload forever.
            when {
                !again -> showActiveTab()
                webApp != null -> onNoTabs?.invoke()
                else -> navigate(HOME_PAGE)
            }
        }
    }

    private fun persistTabs() {
        if (keepsNothing) return
        val activeIndex = tabs.indexOfFirst { it.id == activeTabId }.coerceAtLeast(0)
        store.saveTabs(tabs, activeIndex)
    }

    private fun fileNameOf(url: String, disposition: String?, mimeType: String?): String =
        sanitizeFileName(HttpRules.fileName(url, disposition, mimeType, MimeTypeMap.getSingleton()::getExtensionFromMimeType))

    private fun sanitizeFileName(name: String): String {
        val cleaned = name.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_").trim().trim('.')
        return cleaned.ifEmpty { "download.bin" }.take(120)
    }

    private fun stripFragment(url: String): String = url.substringBefore('#')

    private fun toast(message: String) {
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
    }

    private fun toast(@StringRes resId: Int) {
        Toast.makeText(activity, resId, Toast.LENGTH_SHORT).show()
    }

    private companion object {
        private var firstTabId = 1L
        private val sharedPermissions = mutableMapOf<String, SitePermissions>()

        const val MAX_HISTORY = 1_000
        /** Enough for a card to be as sharp as the page. */
        const val PICTURE_PIXEL_BUDGET = 1_700_000
        const val CRASH_LOOP_MS = 15_000L
        const val SMALL_PICTURE_WIDTH = 360
        const val MAX_ICON_BYTES = 256 shl 10
        const val ICON_PX = 64
        const val BAR_CHECK_MS = 300L
        const val BAR_ANSWER_MS = 2_000L
        const val BAR_OVER_VIDEO = 2
        const val BRIDGE_NAME = "PovTranslate"
        const val MAX_SCRIPTLET_ORIGINS = 40
        const val PORTRAIT_VIDEO_JS = "(function(){var e=document.fullscreenElement;" +
            "var v=e&&(e.matches('video')?e:e.querySelector('video'));" +
            "return !!v&&v.videoHeight>v.videoWidth})()"
    }
}

/**
 * Whether the page would lose something behind the address bar: it does not scroll as a whole, snaps to the
 * screen, or keeps something at the lower edge. Otherwise only the end of the page gets room for the bar.
 * Answers 0 for no, 1 for yes, and 2 for yes with a playing video at the edge.
 * [space] is the height of the bar in widths of the page; [above] tells that the page ends above it already.
 */
private fun barCheckJs(space: Float, above: Boolean): String = """
    (function () {
      var root = document.documentElement;
      if (!document.body || document.readyState === 'loading' || document.fullscreenElement) return null;
      var inset = Math.round($space * root.clientWidth), height = window.innerHeight;
      // Always against the full height, or the answer would change with the size it leads to.
      var full = $above ? height + inset : height;
      var added = root.style.getPropertyPriority('padding-bottom') ? parseFloat(root.style.paddingBottom) || 0 : 0;
      var needed = root.scrollHeight - added <= full + 1 ||
        [root, document.body].some(function (el) { return /mandatory/.test(getComputedStyle(el).scrollSnapType); });
      function stays(x, y) {
        var el = seen(document, x, y);
        for (; el && el !== root; el = el.parentElement || el.getRootNode().host) {
          var style = getComputedStyle(el);
          if (style.position === 'fixed' || (style.position === 'sticky' && style.bottom !== 'auto')) return true;
        }
        return false;
      }
      // The topmost element that shows something: pages keep empty and faded boxes over their content.
      function seen(within, x, y) {
        var all = within.elementsFromPoint(x, y);
        for (var i = 0; i < all.length; i++) {
          var el = all[i], inner = el.shadowRoot && el.shadowRoot !== within ? seen(el.shadowRoot, x, y) : null;
          if (inner && inner !== el) return inner;
          if (paints(el) && !faded(el)) return el;
        }
        return null;
      }
      function paints(el) {
        var style = getComputedStyle(el);
        return /^(img|svg|video|canvas|iframe|object|embed|input|button|select|textarea)$/i.test(el.tagName) || el instanceof SVGElement ||
          !/^(transparent|rgba\(.*, 0\))$/.test(style.backgroundColor) || style.backgroundImage !== 'none' ||
          getComputedStyle(el, '::before').content !== 'none' || getComputedStyle(el, '::after').content !== 'none' ||
          [].some.call(el.childNodes, function (node) { return node.nodeType === 3 && node.data.trim(); });
      }
      function faded(el) {
        for (; el; el = el.parentElement || el.getRootNode().host) if (getComputedStyle(el).opacity < 0.05) return true;
        return false;
      }
      for (var i = 0; i < 15 && !needed; i++) {
        needed = stays(root.clientWidth * (0.06 + 0.22 * (i % 5)), height - 4 - (inset - 8) * Math.floor(i / 5) / 2);
      }
      if ($above) root.style.removeProperty('padding-bottom');
      else root.style.setProperty('padding-bottom', inset + 'px', 'important');
      var video = [].some.call(document.querySelectorAll('video'), function (el) {
        return !el.paused && Math.abs(el.getBoundingClientRect().bottom - height) < 60;
      });
      return needed ? (video ? 2 : 1) : 0;
    })()
""".trimIndent()

private fun isWebUrl(url: String): Boolean =
    url.startsWith("http://") || url.startsWith("https://")

/** Runs on background threads of the WebView. */
private fun filterRequest(adblock: AdblockManager, request: WebResourceRequest, pageUrl: String?): WebResourceResponse? {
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
