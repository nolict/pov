package com.pov.browser

import android.app.Activity
import android.webkit.WebView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pov.browser.adblock.SiteKey

/** Asks the user, and then Android, what pages want to use. */
class PermissionPrompts(
    private val activity: Activity,
    private val permissions: SitePermissions,
    private val viewOf: (Long) -> WebView?,
    private val activeTab: () -> Long,
) {
    private val prompts = mutableStateListOf<PermissionPrompt>()
    private var nextId = 1L

    /** Pages in other tabs wait until the user looks at them. */
    val current: PermissionPrompt? get() = prompts.firstOrNull { it.tabId == activeTab() }

    /** What Android no longer lets Pov ask for. */
    var refused by mutableStateOf<SitePermission?>(null)
        private set

    fun request(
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
        submit(PermissionPrompt(nextId++, tabId, origin, wanted, source, answer))
    }

    private fun submit(prompt: PermissionPrompt) {
        val decisions = prompt.wanted.associateWith { permissions.decision(prompt.tabId, prompt.origin, it) }
        prompt.undecided = decisions.filterValues { it == null }.keys
        when {
            false in decisions.values -> prompt.answer(false)
            prompt.undecided.isEmpty() && prompt.wanted.all { hasAndroidPermission(activity, it) } -> grant(prompt)
            else -> prompts += prompt
        }
    }

    private fun grant(prompt: PermissionPrompt) {
        permissions.markUsed(prompt.tabId, prompt.origin, prompt.wanted)
        viewOf(prompt.tabId)?.let { applyAutoplay(prompt.tabId, it, prompt.origin) }
        prompt.answer(true)
    }

    /** In a call the pictures and voices of others must start by themselves. */
    fun applyAutoplay(tabId: Long, webView: WebView, origin: String?) {
        val inCall = origin != null && listOf(SitePermission.CAMERA, SitePermission.MICROPHONE)
            .any { permissions.decision(tabId, origin, it) == true }
        webView.settings.mediaPlaybackRequiresUserGesture = !inCall
    }

    /** Returns true when Android has to be asked next, before [finish]. */
    fun answer(prompt: PermissionPrompt, answer: PermissionAnswer): Boolean {
        if (prompt !in prompts) return false
        permissions.answer(prompt.tabId, prompt.origin, prompt.undecided, answer)
        if (answer == PermissionAnswer.ALLOW || answer == PermissionAnswer.ONCE) return true
        prompts -= prompt
        prompt.answer(false)
        resubmit(prompt.tabId)
        return false
    }

    fun finish(prompt: PermissionPrompt) {
        if (!prompts.remove(prompt)) return
        val missing = prompt.wanted.filterNot { hasAndroidPermission(activity, it) }
        if (missing.isEmpty()) {
            grant(prompt)
        } else {
            prompt.answer(false)
            // Android asks at most twice; after that only its settings can change the answer.
            refused = missing.firstOrNull { it.android.none(activity::shouldShowRequestPermissionRationale) }
        }
        resubmit(prompt.tabId)
    }

    /** The answer just given may also settle what the same page asked next. */
    private fun resubmit(tabId: Long) {
        val waiting = prompts.filter { it.tabId == tabId }
        prompts.removeAll(waiting)
        waiting.forEach(::submit)
    }

    fun dismissRefused() {
        refused = null
    }

    /** The page took its request back. */
    fun withdraw(source: Any) {
        prompts.removeAll { it.source === source }
    }

    fun forget(tabId: Long) {
        prompts.removeAll { it.tabId == tabId }
    }
}
