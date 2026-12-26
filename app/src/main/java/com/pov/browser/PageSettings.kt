package com.pov.browser

import android.annotation.SuppressLint
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature

/** What every page may do. The security limits are here too: no local files, no mixed content. */
@SuppressLint("SetJavaScriptEnabled")
internal fun WebSettings.applyPageDefaults() {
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
    // Passkey/WebAuthn lewat Google Password Manager dan provider kredensial lain.
    if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_AUTHENTICATION)) {
        WebSettingsCompat.setWebAuthenticationSupport(
            this,
            WebSettingsCompat.WEB_AUTHENTICATION_SUPPORT_FOR_BROWSER,
        )
    }
}
