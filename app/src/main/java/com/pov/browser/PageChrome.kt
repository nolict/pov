package com.pov.browser

import android.graphics.Bitmap
import android.net.Uri
import android.os.Message
import android.view.View
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView

/** What the page of one tab asks of the browser around it: windows, fullscreen, files and permissions. */
internal class PageChrome(
    private val tabId: Long,
    private val webView: WebView,
    private val browser: BrowserController,
) : WebChromeClient() {
    override fun onReceivedIcon(view: WebView, icon: Bitmap?) {
        if (icon != null) {
            browser.onIcon(tabId, view.url ?: browser.tabs.firstOrNull { it.id == tabId }?.url, icon)
        }
    }

    override fun onShowCustomView(view: View, callback: CustomViewCallback) =
        browser.enterFullscreen(tabId, webView, view, callback)

    override fun onHideCustomView() {
        browser.exitFullscreenOf(tabId)
    }

    override fun onCreateWindow(
        view: WebView,
        isDialog: Boolean,
        isUserGesture: Boolean,
        resultMsg: Message,
    ): Boolean = isUserGesture && tabId !in browser.popups &&
        browser.createPopup(view, tabId, resultMsg)

    override fun onCloseWindow(window: WebView) {
        if (!browser.isPageOf(tabId, window)) return
        window.post { if (tabId in browser.popups) browser.popups.discard(tabId) else browser.closeTab(tabId) }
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
        browser.permissionPrompts.request(tabId, webView, request.origin.toString(), wanted, request) { allowed ->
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
        if (tabId != browser.activeTabId || !multiple && params.mode != FileChooserParams.MODE_OPEN) return false
        browser.askForFiles(FileRequest(tabId, params.acceptTypes.orEmpty().toList(), multiple, callback))
        return true
    }

    override fun onPermissionRequestCanceled(request: PermissionRequest) {
        browser.permissionPrompts.withdraw(request)
    }

    override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) =
        browser.permissionPrompts.request(tabId, webView, origin, setOf(SitePermission.LOCATION), webView) { allowed ->
            // Pov remembers the choice itself, so the WebView must not.
            callback.invoke(origin, allowed, false)
        }

    override fun onGeolocationPermissionsHidePrompt() {
        browser.permissionPrompts.withdraw(webView)
    }

    override fun onProgressChanged(view: WebView, newProgress: Int) {
        browser.updateTab(tabId) {
            if (it.progress == newProgress) it else it.copy(progress = newProgress)
        }
    }

    override fun onReceivedTitle(view: WebView, title: String?) {
        val clean = title?.trim().orEmpty()
        if (clean.isEmpty() || clean == "about:blank") return
        browser.updateTab(tabId) { if (it.title == clean) it else it.copy(title = clean) }
        val currentUrl = browser.tabs.firstOrNull { it.id == tabId }?.url
        if (currentUrl != null && isWebUrl(currentUrl)) {
            browser.updateHistoryTitle(currentUrl, clean)
        }
        browser.persistTabs()
    }
}
