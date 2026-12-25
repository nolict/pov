package com.pov.browser

import android.app.Activity
import android.webkit.WebView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pov.browser.adblock.PopupDecision
import com.pov.browser.adblock.PopupPolicy

class PendingPopup(val openerId: Long, val openerUrl: String?, val linkUrl: String?)

/** Windows opened by pages that are not a tab yet. */
class PopupWindows(
    private val activity: Activity,
    private val filters: (pageUrl: String?) -> Boolean,
    private val isAd: (url: String, pageUrl: String) -> Boolean,
    private val adopt: (Long, PendingPopup, String) -> Unit,
    private val destroy: (Long) -> Unit,
) {
    /** They have no address yet; keyed by their future tab id. */
    private val pending = mutableMapOf<Long, PendingPopup>()
    val tabs: Set<Long> get() = pending.keys
    var blocked by mutableStateOf<BlockedPopup?>(null)
        private set

    operator fun get(id: Long): PendingPopup? = pending[id]

    operator fun contains(id: Long): Boolean = id in pending

    fun add(id: Long, popup: PendingPopup) {
        pending[id] = popup
    }

    /** Returns true when the popup's own navigation to [url] must not continue. */
    fun holds(id: Long, popup: PendingPopup, url: String): Boolean {
        val filtering = filters(popup.openerUrl)
        val matches = filtering && popup.openerUrl != null && isAd(url, popup.openerUrl)
        val decision = if (filtering) {
            PopupPolicy.decide(url, popup.openerUrl, popup.linkUrl, matches)
        } else {
            PopupDecision.OPEN
        }
        when (decision) {
            PopupDecision.OPEN -> {
                pending.remove(id)
                adopt(id, popup, url)
                return false
            }
            PopupDecision.ASK -> blocked = BlockedPopup(id, url)
            PopupDecision.BLOCK -> discardLater(id)
        }
        return true
    }

    /**
     * Destroying a WebView inside its own callback is unsafe. Posting on the popup's own view would
     * never run, because it is not attached to a window.
     */
    fun discardLater(id: Long) {
        activity.window.decorView.post { discard(id) }
    }

    fun discard(id: Long) {
        if (pending.remove(id) == null) return
        if (blocked?.id == id) blocked = null
        destroy(id)
    }

    /** Makes a tab of the blocked popup; its address still has to be loaded. */
    fun openBlocked(): Pair<BlockedPopup, PendingPopup>? {
        val window = blocked ?: return null
        blocked = null
        val popup = pending.remove(window.id) ?: return null
        adopt(window.id, popup, window.url)
        return window to popup
    }

    fun dismissBlocked() {
        blocked?.let { discard(it.id) }
    }

    fun discardAll() = pending.keys.toList().forEach(::discard)
}
