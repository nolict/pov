package com.pov.browser

import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.webkit.HttpAuthHandler
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.pov.browser.adblock.SiteKey
import com.pov.browser.external.ExternalLinkPolicy

/** Follows the navigation of one tab: what may load, what is shown when it fails, and what the tab then says. */
internal class PageClient(private val tabId: Long, private val browser: BrowserController) : WebViewClient() {
    /** Where the page last asked to go, which a redirect changes before the page is there. */
    private var requestedUrl: String? = null
    private var httpError: Int? = null

    override fun shouldInterceptRequest(
        view: WebView,
        request: WebResourceRequest,
    ): WebResourceResponse? {
        val url = request.url?.toString().orEmpty()
        if (browser.isSiteBlocked(url)) {
            if (request.isForMainFrame) {
                view.post { browser.onBlockedNavigation(tabId, view, url) }
            }
            return blockedSiteResponse(request.isForMainFrame)
        }
        if (request.isForMainFrame) return null
        val response = filterRequest(browser.adblock, request, browser.tabPageUrls[tabId])
        if (response == null && acceptsHtml(request)) {
            val frameUrl = request.url.toString()
            view.post { browser.scriptlets.register(tabId, view, frameUrl) }
        }
        return response
    }

    override fun shouldOverrideUrlLoading(
        view: WebView,
        request: WebResourceRequest,
    ): Boolean {
        val url = request.url?.toString() ?: return false
        if (browser.isSiteBlocked(url)) {
            if (request.isForMainFrame) browser.onBlockedNavigation(tabId, view, url)
            return true
        }
        val popup = browser.popups[tabId]
        // Frames included: an ad frame can open another app just as well as the page.
        if (ExternalLinkPolicy.isExternal(url)) {
            // A popup only exists because of a tap.
            browser.appLinks.handle(url, tapped = popup != null || request.hasGesture())
            if (popup != null) browser.popups.discardLater(tabId)
            return true
        }
        if (!request.isForMainFrame) return false
        if (popup != null) {
            if (!isWebUrl(url)) return true
            if (popup.linkUrl == url && browser.appLinks.openInAllowedApp(url, popup.openerUrl)) {
                browser.popups.discardLater(tabId)
                return true
            }
            if (browser.popups.holds(tabId, popup, url)) return true
            browser.scriptlets.register(tabId, view, url)
            return false
        }
        if (!isWebUrl(url)) return false
        requestedUrl = url
        val current = browser.tabPageUrls[tabId]
        if (request.hasGesture() && browser.appLinks.openInAllowedApp(url, current)) return true
        val isGet = request.method.equals("GET", ignoreCase = true)
        // The user agent has to change before the request is sent.
        val switches = isGet && browser.isDesktopSite(url) != browser.hasDesktopAgent(tabId, view)
        if (!browser.adblock.isReady() || !browser.adblock.isFilteringEnabledFor(url)) {
            if (switches) browser.loadWithAdblock(tabId, view, url, referer = current)
            return switches
        }
        if (current != null && isAdNavigation(url, current)) return true
        // A redirect may re-add stripped parameters, so only clean direct navigations.
        val cleaned = if (isGet && !request.isRedirect) cleanUrl(url, current) else url
        if (cleaned != url || switches) {
            browser.loadWithAdblock(tabId, view, cleaned, referer = current)
            return true
        }
        browser.scriptlets.register(tabId, view, url)
        return false
    }

    override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
        val current = url?.takeIf { it.isNotEmpty() && it != "about:blank" }
        if (current != null && browser.isSiteBlocked(current)) {
            view.stopLoading()
            browser.onBlockedNavigation(tabId, view, current)
            return
        }
        val popup = browser.popups[tabId]
        if (popup != null) {
            // Form posts reach a new window without shouldOverrideUrlLoading.
            if (current == null || !isWebUrl(current)) return
            if (browser.popups.holds(tabId, popup, current)) {
                view.stopLoading()
                return
            }
            browser.scriptlets.register(tabId, view, current)
        }
        if (current != null) browser.mainFrameErrors.remove(tabId)
        browser.closeFindIn(tabId)
        browser.httpLogins.cancelAll(tabId)
        browser.media.end(tabId)
        browser.translator.reset(tabId)
        if (favicon != null) {
            browser.onIcon(tabId, current ?: view.url, favicon)
        }
        browser.pictures.remove(tabId)
        if (current != null && isWebUrl(current)) {
            browser.tabPageUrls[tabId] = current
            browser.injectContentScriptFallback(view)
            // Back, forward and new windows do not pass shouldOverrideUrlLoading.
            if (browser.isDesktopSite(current) != browser.hasDesktopAgent(tabId, view)) {
                browser.applyDesktopMode(tabId, view, current)
                view.reload()
            }
        }
        browser.updateTab(tabId) {
            it.copy(
                url = current ?: it.url,
                // The end of an error page is not always reported.
                loading = tabId !in browser.mainFrameErrors,
                progress = 0,
                canGoBack = view.canGoBack(),
                canGoForward = view.canGoForward(),
            )
        }
        browser.persistTabs()
    }

    // Without this Android closes the whole app when the renderer dies.
    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        browser.onRendererGone(tabId, view, detail.didCrash())
        return true
    }

    override fun onPageCommitVisible(view: WebView, url: String?) {
        val current = url?.takeIf { it.isNotEmpty() && it != "about:blank" }
        if (current != null && browser.isSiteBlocked(current)) {
            browser.onBlockedPageCommitted(tabId, view, current)
            return
        }
        if (current != null && isWebUrl(current)) browser.rememberSafePage(tabId, current)
        browser.applyDesktopOverrides(tabId, view)
    }

    override fun onPageFinished(view: WebView, url: String?) {
        (view as? PullRefreshWebView)?.finishRefresh()
        httpError?.let { status ->
            httpError = null
            view.evaluateJavascript("location.protocol") { protocol ->
                if (browser.isPageOf(tabId, view) && protocol == "\"chrome-error:\"") showError(view, url.orEmpty(), "HTTP $status")
            }
        }
        val current = url?.takeIf { it.isNotEmpty() && it != "about:blank" }
        if (current != null && browser.isSiteBlocked(current)) {
            browser.onBlockedPageCommitted(tabId, view, current)
            return
        }
        if (current != null && isWebUrl(current)) {
            browser.rememberSafePage(tabId, current)
            browser.tabPageUrls[tabId] = current
        }
        browser.updateTab(tabId) {
            it.copy(
                url = current ?: it.url,
                loading = false,
                progress = 100,
                canGoBack = view.canGoBack(),
                canGoForward = view.canGoForward(),
            )
        }
        if (current != null && isWebUrl(current)) {
            browser.recordVisit(current, view.title?.trim().orEmpty())
        }
        view.post {
            // A picture taken from the screen is on its way.
            if (browser.isPageOf(tabId, view) && !browser.pictures.copies(tabId)) browser.captureThumbnail(tabId, view)
        }
        if (current != null && isWebUrl(current)) {
            browser.applyDesktopOverrides(tabId, view)
        }
        if (current != null && isWebUrl(current) && tabId !in browser.mainFrameErrors) {
            browser.detectLanguage(tabId, view)
        }
        browser.persistTabs()
    }

    override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
        if (url.isNullOrEmpty() || url == "about:blank") return
        if (browser.isSiteBlocked(url)) {
            browser.onBlockedPageCommitted(tabId, view, url)
            return
        }
        if (isWebUrl(url)) browser.rememberSafePage(tabId, url)
        val previousUrl = browser.tabs.firstOrNull { it.id == tabId }?.url
        val isLoading = browser.tabs.firstOrNull { it.id == tabId }?.loading == true
        if (isWebUrl(url)) browser.tabPageUrls[tabId] = url
        val origin = SiteKey.originRule(url)
        browser.sitePermissions.onVisit(tabId, origin)
        browser.permissionPrompts.applyAutoplay(tabId, view, origin)
        browser.updateTab(tabId) {
            it.copy(
                url = url,
                canGoBack = view.canGoBack(),
                canGoForward = view.canGoForward(),
            )
        }
        if (url != previousUrl && isWebUrl(url)) {
            browser.translator.reset(tabId)
            if (!isLoading) {
                view.postDelayed({ browser.detectLanguage(tabId, view) }, 400L)
            }
        }
    }

    override fun onReceivedHttpAuthRequest(view: WebView, handler: HttpAuthHandler, host: String, realm: String) {
        val addresses = listOf(browser.tabPageUrls[tabId], requestedUrl, browser.tabs.firstOrNull { it.id == tabId }?.url)
        // Not for a part from elsewhere, such as a picture: the user would think that the page asks.
        if (addresses.none { it != null && Uri.parse(it).host.equals(host, ignoreCase = true) }) return handler.cancel()
        browser.httpLogins.add(HttpLogin(tabId, host, refused = !handler.useHttpAuthUsernamePassword(), handler))
    }

    /** Android cancels these too, but says nothing more and leaves the page empty. */
    override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
        handler.cancel()
        val failed = stripFragment(error.url)
        // It does not tell whether this was the page or only a part of it.
        if (listOf(browser.tabPageUrls[tabId], requestedUrl, view.url).none { it != null && stripFragment(it) == failed }) return
        val code = when (error.primaryError) {
            SslError.SSL_EXPIRED, SslError.SSL_NOTYETVALID, SslError.SSL_DATE_INVALID -> "ERR_CERT_DATE_INVALID"
            SslError.SSL_IDMISMATCH -> "ERR_CERT_COMMON_NAME_INVALID"
            SslError.SSL_UNTRUSTED -> "ERR_CERT_AUTHORITY_INVALID"
            else -> "ERR_CERT_INVALID"
        }
        showError(view, error.url, code)
    }

    /** Without content of its own such an answer becomes Android's error page, which onReceivedError does not report. */
    override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
        if (request.isForMainFrame) httpError = response.statusCode
    }

    override fun onReceivedError(
        view: WebView,
        request: WebResourceRequest,
        error: WebResourceError,
    ) {
        if (request.isForMainFrame) showError(view, request.url?.toString().orEmpty(), error.description?.toString().orEmpty())
    }

    private fun showError(view: WebView, url: String, code: String) {
        (view as? PullRefreshWebView)?.finishRefresh()
        browser.mainFrameErrors.add(tabId)
        browser.translator.reset(tabId)
        browser.updateTab(tabId) {
            it.copy(
                url = url.ifEmpty { it.url },
                loading = false,
                progress = 0,
                canGoBack = view.canGoBack(),
                canGoForward = view.canGoForward(),
            )
        }
        view.loadDataWithBaseURL("about:blank", errorPageHtml(view.context, url, code), "text/html", "utf-8", null)
        browser.persistTabs()
    }

    private fun acceptsHtml(request: WebResourceRequest): Boolean =
        request.requestHeaders.orEmpty().any { (name, value) ->
            name.equals("Accept", ignoreCase = true) && value.contains("text/html")
        }

    private fun stripFragment(url: String): String = url.substringBefore('#')
}
