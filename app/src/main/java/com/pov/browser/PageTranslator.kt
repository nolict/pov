package com.pov.browser

import android.app.Activity
import android.content.res.Resources
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pov.browser.adblock.SiteKey
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/**
 * Translates the page of a tab in place. The user's language is remembered in [store], which is null for incognito.
 * The state is only touched on the main thread.
 */
class PageTranslator(
    private val activity: Activity,
    private val store: BrowserStore?,
    private val urlOf: (Long) -> String?,
    private val viewOf: (Long) -> WebView?,
    readerable: () -> String,
) {
    private val detectJs by lazy { translationDetectJs(readerable()) }
    /** Sites where the user closed the offer, until Pov is closed. */
    private val declinedSites = mutableSetOf<String>()
    private val executor = Executors.newFixedThreadPool(3)
    private val sessions = mutableMapOf<Long, TranslationSession>()
    private val states = mutableStateMapOf<Long, TranslationUiState>()
    private val generations = mutableMapOf<Long, Long>()
    @Volatile private var disposed = false
    private var chosenTarget by mutableStateOf(store?.loadTranslateTarget()?.takeIf(::isSupportedLanguage))
    val target: String get() = chosenTarget ?: defaultTranslateTarget()

    fun stateOf(tabId: Long?): TranslationUiState =
        if (tabId == null) TranslationUiState() else states[tabId] ?: TranslationUiState()

    fun pickTarget(tabId: Long?, code: String) {
        val normalized = normalizeLanguageCode(code) ?: return
        if (!isSupportedLanguage(normalized)) return
        chosenTarget = normalized
        store?.saveTranslateTarget(normalized)
        val state = states[tabId ?: return] ?: return
        if (state.phase == TranslationPhase.OFFERED && state.targetLanguage != normalized) {
            states[tabId] = state.copy(targetLanguage = normalized)
        }
    }

    fun translate(tabId: Long, targetCode: String? = null) {
        if (!isWebUrl(urlOf(tabId) ?: return)) return
        val target = normalizeLanguageCode(targetCode ?: this.target) ?: return
        if (!isSupportedLanguage(target)) return
        val webView = viewOf(tabId) ?: return
        pickTarget(tabId, target)
        sessions.remove(tabId)?.cancelled?.set(true)
        val sessionId = UUID.randomUUID().toString()
        sessions[tabId] = TranslationSession(id = sessionId, target = target)
        val previous = states[tabId]
        states[tabId] = TranslationUiState(
            phase = TranslationPhase.TRANSLATING,
            sourceLanguage = previous?.sourceLanguage.orEmpty(),
            targetLanguage = target,
            bannerDismissed = false,
        )
        webView.evaluateJavascript(translationBootstrapJs(sessionId), null)
    }

    fun restore(tabId: Long) {
        val session = sessions.remove(tabId)
        if (session != null) {
            session.cancelled.set(true)
            viewOf(tabId)?.evaluateJavascript(translationRestoreJs(session.id), null)
        }
        val state = states[tabId] ?: return
        if (state.phase == TranslationPhase.TRANSLATED) {
            states[tabId] = state.copy(
                phase = TranslationPhase.OFFERED,
                bannerDismissed = true,
                failure = null,
            )
        }
    }

    fun dismissBanner(tabId: Long) {
        val state = states[tabId] ?: return
        if (state.phase == TranslationPhase.OFFERED) SiteKey.fromUrl(urlOf(tabId))?.let(declinedSites::add)
        states[tabId] = state.copy(bannerDismissed = true)
    }

    fun retry(tabId: Long) {
        val state = states[tabId] ?: return
        translate(tabId, state.targetLanguage.ifBlank { target })
    }

    fun detect(tabId: Long, view: WebView) {
        val url = urlOf(tabId) ?: return
        if (!isWebUrl(url) || SiteKey.fromUrl(url) in declinedSites) return
        val generation = generations[tabId] ?: 0L
        view.evaluateJavascript(detectJs) { result ->
            if (disposed) return@evaluateJavascript
            if ((generations[tabId] ?: 0L) != generation) return@evaluateJavascript
            if (!isWebUrl(urlOf(tabId) ?: return@evaluateJavascript)) return@evaluateJavascript
            val existing = states[tabId]
            if (existing != null && existing.phase != TranslationPhase.IDLE) return@evaluateJavascript
            val page = parseDetectedPage(result) ?: return@evaluateJavascript
            // The languages of the phone, not of Pov, are the ones the user reads.
            val phone = Resources.getSystem().configuration.locales
            val known = List(phone.size()) { phone[it].toLanguageTag() } + target
            val detected = foreignLanguage(page.lang, page.sample, known) ?: return@evaluateJavascript
            states[tabId] = TranslationUiState(
                phase = TranslationPhase.OFFERED,
                sourceLanguage = detected,
                targetLanguage = target,
            )
        }
    }

    fun reset(tabId: Long) {
        sessions.remove(tabId)?.cancelled?.set(true)
        states.remove(tabId)
        generations[tabId] = (generations[tabId] ?: 0L) + 1L
    }

    private fun fail(tabId: Long, sessionId: String, failure: TranslationFailure) {
        val session = sessions[tabId] ?: return
        if (session.id != sessionId) return
        val state = states[tabId] ?: return
        if (state.phase != TranslationPhase.TRANSLATING) return
        session.cancelled.set(true)
        sessions.remove(tabId)
        viewOf(tabId)?.evaluateJavascript(translationRestoreJs(sessionId), null)
        states[tabId] = state.copy(
            phase = TranslationPhase.ERROR,
            bannerDismissed = false,
            failure = failure,
        )
    }

    inner class Bridge(private val tabId: Long) {
        @JavascriptInterface
        fun submitBatch(sessionId: String, batchIndex: Int, batchCount: Int, payloadJson: String) {
            activity.runOnUiThread {
                if (disposed) return@runOnUiThread
                val session = sessions[tabId] ?: return@runOnUiThread
                if (session.id != sessionId) return@runOnUiThread
                if (batchCount <= 0 || batchIndex !in 0 until batchCount) return@runOnUiThread
                if (session.batchCount >= 0 && session.batchCount != batchCount) return@runOnUiThread
                session.batchCount = batchCount
                if (batchIndex in session.completed || batchIndex in session.inFlight) return@runOnUiThread
                val items = parseTranslationPayload(payloadJson)
                if (items == null) {
                    fail(tabId, sessionId, TranslationFailure.FAILED)
                    return@runOnUiThread
                }
                val webView = viewOf(tabId)
                if (webView == null) {
                    fail(tabId, sessionId, TranslationFailure.FAILED)
                    return@runOnUiThread
                }
                session.inFlight.add(batchIndex)
                val userAgent = runCatching { webView.settings.userAgentString }.getOrNull().orEmpty()
                val target = session.target
                val activeSession = session
                executor.execute {
                    if (disposed || activeSession.cancelled.get()) return@execute
                    val result = runCatching {
                        GoogleTranslateClient.translate(items.map { it.text }, target, userAgent)
                    }
                    if (disposed || activeSession.cancelled.get()) return@execute
                    webView.post {
                        if (disposed) return@post
                        val current = sessions[tabId]
                        if (current == null || current.id != sessionId) return@post
                        result.onSuccess { response ->
                            val itemsJson = buildTranslatedItemsJson(items.map { it.id }, response.translations)
                            webView.evaluateJavascript(
                                translationApplyJs(sessionId, batchIndex, itemsJson),
                                null,
                            )
                            current.inFlight.remove(batchIndex)
                            current.completed.add(batchIndex)
                            val source = response.sourceLanguage
                            if (source != null && source.isNotBlank()) {
                                current.sourceLanguage = source
                                val state = states[tabId]
                                if (state != null && state.sourceLanguage.isBlank()) {
                                    states[tabId] = state.copy(sourceLanguage = source)
                                }
                            }
                            val latest = states[tabId]
                            if (latest != null && latest.phase == TranslationPhase.TRANSLATING) {
                                states[tabId] = latest.copy(
                                    phase = TranslationPhase.TRANSLATED,
                                    bannerDismissed = false,
                                    failure = null,
                                )
                            }
                        }.onFailure {
                            val latest = states[tabId]
                            if (latest != null && latest.phase == TranslationPhase.TRANSLATED) {
                                current.inFlight.remove(batchIndex)
                            } else {
                                fail(tabId, sessionId, TranslationFailure.FAILED)
                            }
                        }
                    }
                }
            }
        }

        @JavascriptInterface
        fun noText(sessionId: String) {
            activity.runOnUiThread {
                if (disposed) return@runOnUiThread
                val session = sessions[tabId] ?: return@runOnUiThread
                if (session.id != sessionId) return@runOnUiThread
                session.cancelled.set(true)
                sessions.remove(tabId)
                val state = states[tabId] ?: return@runOnUiThread
                if (state.phase == TranslationPhase.TRANSLATING) {
                    states[tabId] = state.copy(
                        phase = TranslationPhase.ERROR,
                        bannerDismissed = false,
                        failure = TranslationFailure.NO_TEXT,
                    )
                }
            }
        }
    }

    fun dispose() {
        disposed = true
        sessions.clear()
        states.clear()
        generations.clear()
        executor.shutdownNow()
    }
}
