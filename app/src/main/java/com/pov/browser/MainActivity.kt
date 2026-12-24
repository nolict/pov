package com.pov.browser

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.webkit.WebViewFeature
import kotlin.concurrent.thread

class MainActivity : ComponentActivity() {
    private var link by mutableStateOf<String?>(null)
    private var profileId by mutableStateOf<String?>(null)
    private var mediaTab by mutableStateOf<Long?>(null)
    private var welcome by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Loading the WebView is slow and the first frame waits for it; this gives it a head start.
        thread { WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) }
        // Neither a restart nor the list of recent apps may open the same link or profile again.
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) {
            link = linkOf(intent)
            profileId = ProfileShortcuts.profileOf(intent)
            // Before the first frame, or the browser of the last profile would be built for nothing.
            profileId?.let { Profiles.get(this).activate(it) }
        }
        welcome = savedInstanceState == null && link == null && WelcomeState.shouldShow(this)
        enableEdgeToEdge()
        // The app paints its own background behind the navigation buttons; the system's scrim would tint it.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced = false
        setContent {
            PovTheme {
                if (welcome) {
                    WelcomeScreen(
                        onDone = {
                            WelcomeState.markDone(this@MainActivity)
                            welcome = false
                        },
                    )
                } else {
                    BrowserApp(link, onLinkOpened = { link = null }, profileId = profileId, onProfileOpened = { profileId = null }, mediaTab = mediaTab, onMediaTabShown = { mediaTab = null })
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        linkOf(intent)?.let {
            link = it
            welcome = false
        }
        ProfileShortcuts.profileOf(intent)?.let { profileId = it }
        if (intent.hasExtra(EXTRA_MEDIA_TAB)) mediaTab = intent.getLongExtra(EXTRA_MEDIA_TAB, 0)
    }

    /** Any app can send an intent, so only web addresses pass. */
    private fun linkOf(intent: Intent): String? {
        val data = intent.takeIf { it.action == Intent.ACTION_VIEW }?.data?.normalizeScheme() ?: return null
        return when (data.scheme) {
            "https" -> data.toString()
            // Pov opens no unencrypted pages, and most sites with old links answer over https.
            "http" -> if (data.port == -1) data.buildUpon().scheme("https").build().toString() else data.toString()
            else -> null
        }
    }
}
