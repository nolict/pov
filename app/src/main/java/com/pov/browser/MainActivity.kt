package com.pov.browser

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

class MainActivity : ComponentActivity() {
    private var link by mutableStateOf<String?>(null)
    private var profileId by mutableStateOf<String?>(null)
    private var welcome by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
                var splashDone by rememberSaveable { mutableStateOf(false) }
                Box(Modifier.fillMaxSize()) {
                    if (welcome) {
                        WelcomeScreen(
                            onDone = {
                                WelcomeState.markDone(this@MainActivity)
                                welcome = false
                            },
                        )
                    } else {
                        BrowserApp(link, onLinkOpened = { link = null }, profileId = profileId, onProfileOpened = { profileId = null })
                    }
                    if (!splashDone) {
                        SplashScreen(onFinished = { splashDone = true })
                    }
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
