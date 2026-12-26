package com.pov.browser

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pov.browser.adblock.SiteKey
import com.pov.browser.external.ExternalApps
import com.pov.browser.external.ExternalLinkDecision
import com.pov.browser.external.ExternalLinkPolicy

/** Links that belong to other apps. */
class AppLinks(
    private val activity: Activity,
    private val apps: ExternalApps,
    private val isAd: (url: String, pageUrl: String) -> Boolean,
) {
    var blocked by mutableStateOf<BlockedAppLink?>(null)
        private set
    private var nextId = 1L

    /** Never lets the page itself go: a blocked app link leaves it on screen. */
    fun handle(url: String, tapped: Boolean): ExternalLinkDecision {
        val link = apps.resolve(url)
        val decision = ExternalLinkPolicy.decide(link?.allowed == true, link != null, tapped)
        when (decision) {
            ExternalLinkDecision.OPEN -> launch(link!!.intent)
            ExternalLinkDecision.ASK -> blocked = BlockedAppLink(nextId++, link!!.intent, link.app?.label)
            ExternalLinkDecision.DROP -> Unit
        }
        return decision
    }

    /** Opens a tapped link to another site in the app the user allowed for it. */
    fun openInAllowedApp(url: String, pageUrl: String?): Boolean {
        if (apps.allowed.isEmpty() || SiteKey.fromUrl(url) == SiteKey.fromUrl(pageUrl)) return false
        if (pageUrl != null && isAd(url, pageUrl)) return false
        return launch(apps.resolveWeb(url) ?: return false)
    }

    private fun launch(intent: Intent): Boolean = try {
        activity.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        activity.toast(R.string.app_link_failed)
        false
    } catch (_: SecurityException) {
        activity.toast(R.string.app_link_failed)
        false
    }

    fun openBlocked() {
        val link = blocked ?: return
        blocked = null
        launch(link.intent)
    }

    fun dismissBlocked() {
        blocked = null
    }
}
