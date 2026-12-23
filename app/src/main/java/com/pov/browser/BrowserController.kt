package com.pov.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Environment
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import java.io.File
import kotlin.math.sqrt

const val HOME_PAGE = "pov://home"

data class BrowserTab(
    val id: Long,
    val url: String,
    val title: String = "",
    val loading: Boolean = false,
    val progress: Int = 0,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val pinned: Boolean = false,
)

data class DownloadItem(
    val id: Long,
    val title: String,
    val status: Int,
    val progress: Int,
    val mimeType: String?,
)

@SuppressLint("SetJavaScriptEnabled")
class BrowserController(private val activity: Activity) {
    private val store = BrowserStore(activity.applicationContext)
    private val webViews = mutableMapOf<Long, WebView>()
    private var host: FrameLayout? = null
    private var nextId = 1L

    val tabs = mutableStateListOf<BrowserTab>()
    var activeTabId by mutableLongStateOf(0L)
        private set
    val history = mutableStateListOf<HistoryEntry>()
    val bookmarks = mutableStateListOf<Bookmark>()
    private val thumbnails = mutableStateMapOf<Long, Bitmap>()
    private val tabIcons = mutableStateMapOf<Long, Bitmap>()

    val activeTab: BrowserTab?
        get() = tabs.firstOrNull { it.id == activeTabId } ?: tabs.firstOrNull()

    init {
        history.addAll(store.loadHistory())
        bookmarks.addAll(store.loadBookmarks())
        restoreTabs()
    }

    private fun restoreTabs() {
        val (saved, activeIndex) = store.migrateLegacyHome(HOME_PAGE)
        for (tab in saved) {
            tabs.add(BrowserTab(id = nextId++, url = tab.url, title = tab.title, pinned = tab.pinned))
        }
        if (tabs.isEmpty()) {
            tabs.add(BrowserTab(id = nextId++, url = HOME_PAGE))
        }
        activeTabId = tabs[activeIndex.coerceIn(0, tabs.size - 1)].id
    }

    fun attachHost(container: FrameLayout) {
        if (host !== container) {
            host?.removeAllViews()
            host = container
        }
        showActiveTab()
    }

    private fun detachHost() {
        host?.removeAllViews()
        host = null
    }

    fun dispose() {
        detachHost()
        for (webView in webViews.values) {
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.stopLoading()
            webView.destroy()
        }
        webViews.clear()
        thumbnails.clear()
        tabIcons.clear()
        CookieManager.getInstance().flush()
    }

    private fun showActiveTab() {
        val container = host ?: return
        container.removeAllViews()
        val tab = activeTab ?: return
        if (tab.url == HOME_PAGE) return
        val webView = webViews[tab.id] ?: createWebView(tab)
        (webView.parent as? ViewGroup)?.removeView(webView)
        container.addView(
            webView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
    }

    fun selectTab(id: Long) {
        if (tabs.none { it.id == id }) return
        val previousId = activeTabId
        if (previousId != id) {
            webViews[previousId]?.let { captureThumbnail(previousId, it) }
        }
        activeTabId = id
        showActiveTab()
        persistTabs()
    }

    fun switchTab(delta: Int) {
        if (tabs.size < 2) return
        val index = tabs.indexOfFirst { it.id == activeTabId }
        if (index < 0) return
        selectTab(tabs[(index + delta).mod(tabs.size)].id)
    }

    fun newTab(url: String = HOME_PAGE, select: Boolean = true) {
        val tab = BrowserTab(id = nextId++, url = url)
        tabs.add(tab)
        if (select) {
            activeTabId = tab.id
            showActiveTab()
        }
        persistTabs()
    }

    fun closeTab(id: Long) {
        val index = tabs.indexOfFirst { it.id == id }
        if (index < 0 || tabs[index].pinned) return
        destroyWebView(id)
        tabs.removeAt(index)
        if (tabs.isEmpty()) {
            newTab()
            return
        }
        if (activeTabId == id) {
            activeTabId = tabs[index.coerceAtMost(tabs.lastIndex)].id
            showActiveTab()
        }
        persistTabs()
    }

    fun togglePin(id: Long) {
        val index = tabs.indexOfFirst { it.id == id }
        if (index < 0) return
        tabs[index] = tabs[index].copy(pinned = !tabs[index].pinned)
        persistTabs()
    }

    fun closeAllTabs() {
        val closable = tabs.filter { !it.pinned }
        if (closable.isEmpty()) return
        for (tab in closable) destroyWebView(tab.id)
        tabs.removeAll { !it.pinned }
        if (tabs.isEmpty()) {
            newTab()
            return
        }
        if (tabs.none { it.id == activeTabId }) {
            activeTabId = tabs.last().id
        }
        showActiveTab()
        persistTabs()
    }

    fun navigate(url: String) {
        val tab = activeTab ?: return
        val home = url == HOME_PAGE
        updateTab(tab.id) {
            it.copy(
                url = url,
                title = "",
                loading = !home,
                progress = if (home) 100 else 0,
                canGoBack = false,
                canGoForward = false,
            )
        }
        val webView = webViews[tab.id]
        if (home) {
            destroyWebView(tab.id)
            showActiveTab()
        } else if (webView != null) {
            webView.loadUrl(url)
        } else {
            showActiveTab()
        }
        persistTabs()
    }

    fun goBack() {
        activeWebView?.goBack()
    }

    fun goForward() {
        activeWebView?.goForward()
    }

    fun reload() {
        val webView = activeWebView
        if (webView != null) webView.reload() else if (activeTab?.url != HOME_PAGE) showActiveTab()
    }

    fun stopLoading() {
        activeWebView?.stopLoading()
        activeTab?.let { tab -> updateTab(tab.id) { it.copy(loading = false) } }
    }

    fun clearHistory() {
        history.clear()
        store.saveHistory(history)
    }

    fun frequentlyVisited(limit: Int = 8): List<HistoryEntry> = history
        .sortedWith(compareByDescending<HistoryEntry> { it.visits }.thenByDescending { it.timestamp })
        .take(limit)

    fun toggleBookmark() {
        val tab = activeTab ?: return
        val url = tab.url
        if (!isWebUrl(url)) return
        val index = bookmarks.indexOfFirst { it.url == url }
        if (index >= 0) {
            bookmarks.removeAt(index)
        } else {
            bookmarks.add(0, Bookmark(url, tab.title.ifBlank { url }))
        }
        store.saveBookmarks(bookmarks)
    }

    fun removeBookmark(url: String) {
        if (bookmarks.removeAll { it.url == url }) {
            store.saveBookmarks(bookmarks)
        }
    }

    fun enqueueDownload(
        url: String,
        userAgent: String?,
        contentDisposition: String?,
        mimetype: String?,
    ): Boolean {
        if (!isWebUrl(url)) {
            toast(R.string.download_unsupported)
            return false
        }
        val manager = activity.getSystemService(DownloadManager::class.java)
        if (manager == null) {
            toast(R.string.download_failed)
            return false
        }
        val guessed = URLUtil.guessFileName(url, contentDisposition, mimetype)
        val fileName = uniqueDownloadName(sanitizeFileName(guessed))
        val request = DownloadManager.Request(Uri.parse(url))
            .setTitle(fileName)
            .setDescription(url)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(
                activity.applicationContext,
                Environment.DIRECTORY_DOWNLOADS,
                fileName,
            )
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(false)
        if (!mimetype.isNullOrBlank()) request.setMimeType(mimetype)
        if (!userAgent.isNullOrBlank()) request.addRequestHeader("User-Agent", userAgent)
        val cookie = CookieManager.getInstance().getCookie(url)
        if (!cookie.isNullOrBlank()) request.addRequestHeader("Cookie", cookie)
        return try {
            manager.enqueue(request)
            toast(activity.getString(R.string.download_started, fileName))
            true
        } catch (e: RuntimeException) {
            toast(R.string.download_failed)
            false
        }
    }

    fun listDownloads(): List<DownloadItem> {
        val manager = activity.getSystemService(DownloadManager::class.java) ?: return emptyList()
        val cursor = manager.query(DownloadManager.Query()) ?: return emptyList()
        return cursor.use { c ->
            val idCol = c.getColumnIndex(DownloadManager.COLUMN_ID)
            val titleCol = c.getColumnIndex(DownloadManager.COLUMN_TITLE)
            val statusCol = c.getColumnIndex(DownloadManager.COLUMN_STATUS)
            val totalCol = c.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
            val bytesCol = c.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
            val mimeCol = c.getColumnIndex(DownloadManager.COLUMN_MEDIA_TYPE)
            buildList {
                while (c.moveToNext()) {
                    val status = c.getInt(statusCol)
                    val total = c.getLong(totalCol)
                    val bytes = c.getLong(bytesCol)
                    val progress = when {
                        status == DownloadManager.STATUS_SUCCESSFUL -> 100
                        status == DownloadManager.STATUS_RUNNING && total > 0 ->
                            ((bytes * 100L) / total).toInt().coerceIn(0, 100)
                        else -> -1
                    }
                    add(
                        DownloadItem(
                            id = c.getLong(idCol),
                            title = c.getString(titleCol).orEmpty().ifBlank {
                                activity.getString(R.string.downloads)
                            },
                            status = status,
                            progress = progress,
                            mimeType = c.getString(mimeCol),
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

    private fun createWebView(tab: BrowserTab): WebView {
        val tabId = tab.id
        val webView = WebView(activity)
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
            setSupportMultipleWindows(false)
            setGeolocationEnabled(false)
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            // Buang penanda WebView ("; wv" / "Version/4.0") agar situs seperti Google
            // tidak menganggap browser ini embedded WebView dan memicu verifikasi manusia.
            userAgentString = userAgentString
                .replace("; wv", "")
                .replace(" Version/4.0", "")
        }
        CookieManager.getInstance().setAcceptCookie(true)

        webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                val current = url?.takeIf { it.isNotEmpty() && it != "about:blank" }
                if (favicon != null) tabIcons[tabId] = favicon
                thumbnails.remove(tabId)
                updateTab(tabId) {
                    it.copy(
                        url = current ?: it.url,
                        loading = true,
                        progress = 0,
                        canGoBack = view.canGoBack(),
                        canGoForward = view.canGoForward(),
                    )
                }
                persistTabs()
            }

            override fun onPageFinished(view: WebView, url: String?) {
                val current = url?.takeIf { it.isNotEmpty() && it != "about:blank" }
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
                    if (webViews[tabId] === view) captureThumbnail(tabId, view)
                }
                persistTabs()
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                if (url.isNullOrEmpty() || url == "about:blank") return
                updateTab(tabId) {
                    it.copy(
                        url = url,
                        canGoBack = view.canGoBack(),
                        canGoForward = view.canGoForward(),
                    )
                }
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError,
            ) {
                if (!request.isForMainFrame) return
                val failedUrl = request.url?.toString().orEmpty()
                updateTab(tabId) {
                    it.copy(
                        url = failedUrl.ifEmpty { it.url },
                        loading = false,
                        progress = 0,
                        canGoBack = view.canGoBack(),
                        canGoForward = view.canGoForward(),
                    )
                }
                view.loadDataWithBaseURL(
                    "about:blank",
                    errorPageHtml(failedUrl, error.description?.toString().orEmpty()),
                    "text/html",
                    "utf-8",
                    null,
                )
                persistTabs()
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onReceivedIcon(view: WebView, icon: Bitmap?) {
                if (icon != null) tabIcons[tabId] = icon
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

        webView.setDownloadListener { url, userAgent, contentDisposition, mimetype, _ ->
            enqueueDownload(url, userAgent, contentDisposition, mimetype)
        }

        webViews[tabId] = webView
        webView.loadUrl(tab.url)
        return webView
    }

    private fun updateTab(id: Long, transform: (BrowserTab) -> BrowserTab) {
        val index = tabs.indexOfFirst { it.id == id }
        if (index >= 0) tabs[index] = transform(tabs[index])
    }

    private fun recordVisit(url: String, title: String) {
        if (!isWebUrl(url)) return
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
        if (!isWebUrl(url) || title.isBlank()) return
        val index = history.indexOfFirst { it.url == url }
        if (index < 0) return
        val entry = history[index]
        if (entry.title == title) return
        history[index] = entry.copy(title = title)
        store.saveHistory(history)
    }

    fun thumbnailFor(id: Long): Bitmap? = thumbnails[id]

    fun iconFor(id: Long): Bitmap? = tabIcons[id]

    fun captureActiveThumbnail() {
        val tab = activeTab ?: return
        if (tab.url == HOME_PAGE) return
        webViews[tab.id]?.let { captureThumbnail(tab.id, it) }
    }

    private fun captureThumbnail(tabId: Long, view: WebView) {
        if (!view.isAttachedToWindow || view.width <= 0 || view.height <= 0) return
        val budgetWidth = sqrt(PICTURE_PIXEL_BUDGET.toDouble() * view.width / view.height).toInt()
        val width = minOf(720, budgetWidth).coerceAtLeast(1)
        val scale = width.toFloat() / view.width
        val height = (view.height * scale).toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.scale(scale, scale)
        view.draw(canvas)
        if (isBlankThumbnail(bitmap)) return
        thumbnails[tabId] = bitmap
    }

    private fun isBlankThumbnail(bitmap: Bitmap): Boolean {
        val stepX = (bitmap.width / 6).coerceAtLeast(1)
        val stepY = (bitmap.height / 6).coerceAtLeast(1)
        val first = bitmap.getPixel(0, 0)
        for (y in stepY until bitmap.height step stepY) {
            for (x in stepX until bitmap.width step stepX) {
                if (bitmap.getPixel(x, y) != first) return false
            }
        }
        return true
    }

    private fun destroyWebView(id: Long) {
        thumbnails.remove(id)
        tabIcons.remove(id)
        val webView = webViews.remove(id) ?: return
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.stopLoading()
        webView.destroy()
    }

    private fun persistTabs() {
        val activeIndex = tabs.indexOfFirst { it.id == activeTabId }.coerceAtLeast(0)
        store.saveTabs(tabs, activeIndex)
    }

    private fun sanitizeFileName(name: String): String {
        val cleaned = name.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_").trim().trim('.')
        return cleaned.ifEmpty { "download.bin" }.take(120)
    }

    private fun uniqueDownloadName(name: String): String {
        val dir = activity.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
        if (dir == null || !File(dir, name).exists()) return name
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val extension = if (dot > 0) name.substring(dot) else ""
        var index = 1
        while (File(dir, "$base-$index$extension").exists()) index++
        return "$base-$index$extension"
    }

    private fun isWebUrl(url: String): Boolean =
        url.startsWith("http://") || url.startsWith("https://")

    private fun toast(message: String) {
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
    }

    private fun toast(@StringRes resId: Int) {
        Toast.makeText(activity, resId, Toast.LENGTH_SHORT).show()
    }

    private companion object {
        const val MAX_HISTORY = 200
        const val PICTURE_PIXEL_BUDGET = 1_200_000
    }
}

private fun errorPageHtml(url: String, message: String): String {
    val escapedUrl = escapeHtml(url)
    val escapedMessage = escapeHtml(message)
    return """
        <!doctype html>
        <html>
        <head>
        <meta charset="utf-8">
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <style>
        body { font-family: sans-serif; padding: 24px; line-height: 1.5; }
        code { word-break: break-all; }
        </style>
        </head>
        <body>
        <h2>Halaman gagal dimuat</h2>
        <p><code>$escapedUrl</code></p>
        <p>$escapedMessage</p>
        </body>
        </html>
    """.trimIndent()
}

private fun escapeHtml(value: String): String = value
    .replace("&", "&amp;")
    .replace("<", "&lt;")
    .replace(">", "&gt;")
    .replace("\"", "&quot;")
