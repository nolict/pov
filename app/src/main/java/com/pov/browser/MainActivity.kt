package com.pov.browser

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

class MainActivity : ComponentActivity() {
    private var link by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Neither a restart nor the list of recent apps may open the same link again.
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) link = linkOf(intent)
        enableEdgeToEdge()
        setContent {
            PovTheme {
                BrowserApp(link, onLinkOpened = { link = null })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        linkOf(intent)?.let { link = it }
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
