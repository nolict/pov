package com.pov.browser.adblock

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pov.browser.R
import com.pov.browser.core.PovCore
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Owns the adblock engine lifecycle. All engine compilation, cache loading and
 * network updates run on a single background executor; the filtered request path
 * only reads the native `Arc<Engine>` snapshot and this class's volatile policy.
 */
class AdblockManager private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val store = AdblockStore(appContext)
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "pov-adblock").apply { isDaemon = true }
    }
    /** Separate from [executor] so navigation never waits for a filter update. */
    private val lookupExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "pov-adblock-lookup").apply { isDaemon = true }
    }
    private val bootstrapped = CountDownLatch(1)
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var activeConfig: AdblockListConfig = store.loadConfig()
    @Volatile private var activeCatalog: List<BuiltinListSpec> = emptyList()
    @Volatile private var activeCatalogVersion: Int = 1
    @Volatile private var policySnapshot: AdblockPolicy =
        AdblockPolicy(
            globalEnabled = store.loadGlobalEnabled(),
            siteExceptions = store.loadExceptions(),
            blockedSites = store.loadBlockedSites(),
        )
    @Volatile private var readySnapshot: Boolean = false
    @Volatile private var skipCountdownSnapshot: Boolean = store.loadSkipCountdown()

    /** Changes whenever the engine is replaced; scriptlets registered earlier are stale. */
    @Volatile var engineRevision: Int = 0
        private set
    private var initialized = false
    private var initStarted = false

    var policy by mutableStateOf(policySnapshot)
        private set
    var config by mutableStateOf(activeConfig)
        private set
    var skipCountdown by mutableStateOf(skipCountdownSnapshot)
        private set
    var ready by mutableStateOf(false)
        private set
    var updating by mutableStateOf(false)
        private set
    var mutating by mutableStateOf(false)
        private set
    var statusMessage by mutableStateOf(store.loadLastMessage())
        private set
    var statusError by mutableStateOf(store.loadLastError())
        private set
    var lastChecked by mutableStateOf(store.loadLastChecked())
        private set

    fun initialize() {
        if (initStarted) return
        initStarted = true
        // On its own thread: the first page needs it on the main thread long before the filters are ready.
        lookupExecutor.execute(SiteKey::preload)
        executor.execute {
            try {
                ensureInitialized()
                bootstrapEngine()
            } catch (e: Exception) {
                val message = text(R.string.adblock_load_failed, e.message ?: text(R.string.adblock_unknown_error))
                store.saveUpdateState(store.loadLastChecked(), message, true)
                post {
                    statusMessage = message
                    statusError = true
                }
            } finally {
                bootstrapped.countDown()
            }
        }
    }

    private fun ensureInitialized(): Boolean {
        if (initialized) return true
        val resourcesJson = store.readResourcesJson()
        val resourcesOk = try {
            PovCore.nativeSetAdblockResources(resourcesJson)
        } catch (_: Throwable) {
            false
        }
        val (version, lists) = store.loadCatalog()
        activeCatalog = lists
        activeCatalogVersion = version
        initialized = true
        if (!resourcesOk) {
            val message = text(R.string.adblock_resources_failed)
            store.saveUpdateState(store.loadLastChecked(), message, true)
            post {
                statusMessage = message
                statusError = true
            }
        }
        return true
    }

    private fun bootstrapEngine() {
        val cfg = activeConfig
        val key = cacheKey(cfg)
        val cache = store.readEngineCache()
        if (cache != null && store.loadCacheKey() == key) {
            val loaded = try {
                PovCore.nativeLoadAdblock(cache)
            } catch (_: Throwable) {
                false
            }
            if (loaded) {
                markReady()
                post { ready = true }
                return
            }
        }
        val bytes = compileTexts(cfg)
        if (bytes != null) {
            try {
                store.writeEngineCache(bytes)
                store.saveCacheKey(key)
            } catch (_: Exception) {
                // Cache write failure is not fatal; the engine is already active.
            }
            markReady()
            post { ready = true }
        } else {
            val message = text(R.string.adblock_builtin_failed)
            store.saveUpdateState(store.loadLastChecked(), message, true)
            post {
                ready = false
                statusMessage = message
                statusError = true
            }
        }
    }

    private fun compileTexts(cfg: AdblockListConfig): ByteArray? {
        val texts = LinkedHashMap<String, String>()
        for (spec in activeCatalog) {
            texts[spec.id] =
                store.readLastGoodText(spec.id) ?: store.readAssetText(spec.asset) ?: continue
        }
        for (list in cfg.customLists) {
            if (!list.enabled) continue
            texts[list.id] = store.readLastGoodText(list.id) ?: continue
        }
        return compile(texts)
    }

    private fun compile(textsById: Map<String, String>): ByteArray? {
        val trusted = activeCatalog.filter { it.trusted }.map { it.id }.toSet()
        return try {
            PovCore.nativeCompileAdblock(
                textsById.values.toTypedArray(),
                textsById.keys.map { it in trusted }.toBooleanArray(),
            )
        } catch (_: Throwable) {
            null
        }
    }

    private fun cacheKey(cfg: AdblockListConfig): String {
        val revs = store.loadListRevs()
        val ids = cfg.enabledIds(activeCatalog)
        val entries = ids.joinToString(";") { "$it:${revs[it] ?: 0L}" }
        return "v3|cat$activeCatalogVersion|$entries"
    }

    private fun applyCandidate(candidate: AdblockListConfig, successMessage: String): String? {
        val bytes = compileTexts(candidate)
            ?: return text(R.string.adblock_compile_failed_config)
        return try {
            store.writeEngineCache(bytes)
            store.saveCacheKey(cacheKey(candidate))
            store.saveConfig(candidate)
            activeConfig = candidate
            markReady()
            post {
                config = candidate
                ready = true
                applyStatus(successMessage, false)
            }
            null
        } catch (e: Exception) {
            text(R.string.adblock_save_failed, e.message ?: text(R.string.adblock_unknown_error))
        }
    }

    private fun startMutation(work: () -> String?) {
        post { mutating = true }
        executor.execute {
            ensureInitialized()
            val error = try {
                work()
            } catch (e: Exception) {
                e.message ?: text(R.string.adblock_error)
            }
            post {
                mutating = false
                if (error != null) applyStatus(error, true)
            }
        }
    }

    // ---- Policy (global + per-site exceptions) --------------------------------

    fun isFilteringEnabledFor(url: String?): Boolean = policySnapshot.isFilteringEnabledFor(url)

    fun isReady(): Boolean = readySnapshot

    fun setGlobalEnabled(enabled: Boolean) {
        val updated = policy.withGlobalEnabled(enabled)
        policySnapshot = updated
        policy = updated
        store.saveGlobalEnabled(enabled)
    }

    fun setSiteEnabled(site: String, enabled: Boolean) {
        val normalized = site.trim().lowercase(Locale.ROOT)
        if (normalized.isEmpty()) return
        val updated = policy.withSiteEnabled(normalized, enabled)
        policySnapshot = updated
        policy = updated
        store.saveExceptions(updated.siteExceptions)
    }

    fun removeException(site: String) {
        val normalized = site.trim().lowercase(Locale.ROOT)
        val updated = policy.withoutException(normalized)
        policySnapshot = updated
        policy = updated
        store.saveExceptions(updated.siteExceptions)
    }

    fun isSiteBlocked(url: String?): Boolean = policySnapshot.isSiteBlocked(url)

    /** Adds a custom blocked site; returns null on success. */
    fun addBlockedSite(raw: String): BlockedSiteError? {
        if (raw.isBlank()) return BlockedSiteError.EMPTY
        val site = BlockedSiteInput.normalize(raw) ?: return BlockedSiteError.INVALID
        if (site in policySnapshot.blockedSites) return BlockedSiteError.DUPLICATE
        val updated = policySnapshot.withBlockedSite(site)
        policySnapshot = updated
        policy = updated
        store.saveBlockedSites(updated.blockedSites)
        return null
    }

    fun removeBlockedSite(site: String) {
        val normalized = site.trim().lowercase(Locale.ROOT)
        val updated = policySnapshot.withoutBlockedSite(normalized)
        policySnapshot = updated
        policy = updated
        store.saveBlockedSites(updated.blockedSites)
    }

    // ---- List configuration ----------------------------------------------------

    fun setCustomEnabled(id: String, enabled: Boolean) {
        startMutation {
            val list = activeConfig.customLists.firstOrNull { it.id == id }
                ?: return@startMutation text(R.string.adblock_custom_missing)
            if (enabled && store.readLastGoodText(id) == null) {
                val result = AdblockFetch.fetchHttps(
                    context = appContext,
                    url = list.url,
                    etag = null,
                    lastModified = null,
                    maxBytes = CustomListValidator.MAX_LIST_BYTES,
                    userAgent = UPDATE_USER_AGENT,
                )
                when (result) {
                    is FetchResult.Ok -> {
                        store.writeLastGoodText(id, result.text)
                        val revs = store.loadListRevs().toMutableMap()
                        revs[id] = System.currentTimeMillis()
                        store.saveListRevs(revs)
                        val meta = store.loadHttpMeta().toMutableMap()
                        meta[id] = AdblockStore.HttpMeta(result.etag, result.lastModified)
                        store.saveHttpMeta(meta)
                    }
                    FetchResult.NotModified ->
                        return@startMutation text(R.string.adblock_custom_not_modified)
                    is FetchResult.Error ->
                        return@startMutation text(R.string.adblock_custom_failed, result.message)
                }
            }
            val candidate = activeConfig.withCustomEnabled(id, enabled)
            applyCandidate(candidate, text(R.string.adblock_applied))
        }
    }

    fun addCustomList(rawUrl: String, onResult: (String?) -> Unit) {
        post { mutating = true }
        executor.execute {
            ensureInitialized()
            var error: String? = null
            try {
                error = addCustomListOnExecutor(rawUrl)
            } catch (e: Exception) {
                error = e.message ?: text(R.string.adblock_error)
            }
            post {
                mutating = false
                if (error != null) applyStatus(error, true)
                onResult(error)
            }
        }
    }

    private fun addCustomListOnExecutor(rawUrl: String): String? {
        val existing = activeConfig.customLists.map { it.url }.toSet()
        val validated = when (val result = CustomListValidator.validate(rawUrl, existing)) {
            is CustomListUrlResult.Invalid -> return customListError(result.reason)
            is CustomListUrlResult.Valid -> result
        }
        val fetched = when (
            val result = AdblockFetch.fetchHttps(
                context = appContext,
                url = validated.url,
                etag = null,
                lastModified = null,
                maxBytes = CustomListValidator.MAX_LIST_BYTES,
                userAgent = UPDATE_USER_AGENT,
            )
        ) {
            is FetchResult.Ok -> result
            FetchResult.NotModified -> return text(R.string.adblock_custom_not_modified)
            is FetchResult.Error -> return text(R.string.adblock_custom_failed, result.message)
        }
        val id = "custom-${UUID.randomUUID()}"
        store.writeLastGoodText(id, fetched.text)
        val now = System.currentTimeMillis()
        val revs = store.loadListRevs().toMutableMap()
        revs[id] = now
        store.saveListRevs(revs)
        val meta = store.loadHttpMeta().toMutableMap()
        meta[id] = AdblockStore.HttpMeta(fetched.etag, fetched.lastModified)
        store.saveHttpMeta(meta)

        val candidate = activeConfig.withCustomAdded(
            CustomListConfig(
                id = id,
                title = validated.title,
                url = validated.url,
                enabled = true,
            ),
        )
        val error = applyCandidate(candidate, text(R.string.adblock_custom_added))
        if (error != null) {
            store.deleteLastGoodText(id)
            revs.remove(id)
            store.saveListRevs(revs)
            meta.remove(id)
            store.saveHttpMeta(meta)
        }
        return error
    }

    private fun customListError(reason: CustomListUrlError): String = when (reason) {
        CustomListUrlError.EMPTY -> text(R.string.adblock_url_empty)
        CustomListUrlError.NOT_HTTPS -> text(R.string.adblock_url_not_https)
        CustomListUrlError.MALFORMED -> text(R.string.adblock_url_invalid)
        CustomListUrlError.DUPLICATE -> text(R.string.adblock_url_duplicate)
    }

    fun removeCustomList(id: String) {
        startMutation {
            val candidate = activeConfig.withCustomRemoved(id)
            val error = applyCandidate(candidate, text(R.string.adblock_custom_removed))
            if (error == null) {
                store.deleteLastGoodText(id)
                val revs = store.loadListRevs().toMutableMap()
                revs.remove(id)
                store.saveListRevs(revs)
                val meta = store.loadHttpMeta().toMutableMap()
                meta.remove(id)
                store.saveHttpMeta(meta)
            }
            error
        }
    }

    // ---- Updates ---------------------------------------------------------------

    fun requestUpdate() {
        if (updating) return
        updating = true
        executor.execute {
            try {
                ensureInitialized()
                performUpdate()
            } catch (e: Exception) {
                val message = text(R.string.adblock_update_failed, e.message ?: text(R.string.adblock_unknown_error))
                store.saveUpdateState(System.currentTimeMillis(), message, true)
                post {
                    lastChecked = System.currentTimeMillis()
                    statusMessage = message
                    statusError = true
                }
            } finally {
                post { updating = false }
            }
        }
    }

    fun updateFromWorker(): Boolean {
        post { updating = true }
        return try {
            val task = executor.submit(Callable {
                ensureInitialized()
                performUpdate()
            })
            task.get(180, TimeUnit.SECONDS)
            true
        } catch (e: Exception) {
            val message = text(R.string.adblock_update_failed, e.message ?: text(R.string.adblock_unknown_error))
            store.saveUpdateState(System.currentTimeMillis(), message, true)
            post {
                lastChecked = System.currentTimeMillis()
                statusMessage = message
                statusError = true
            }
            false
        } finally {
            post { updating = false }
        }
    }

    private fun performUpdate() {
        val cfg = activeConfig
        val enabledCustom = cfg.customLists.filter { it.enabled }
        val metaMap = store.loadHttpMeta().toMutableMap()
        val revs = store.loadListRevs().toMutableMap()
        val currentTexts = LinkedHashMap<String, String>()
        val urls = LinkedHashMap<String, String>()

        for (spec in activeCatalog) {
            currentTexts[spec.id] =
                store.readLastGoodText(spec.id) ?: store.readAssetText(spec.asset) ?: ""
            // Pov's own list ships with the app and has no download address.
            if (spec.url.isNotEmpty()) urls[spec.id] = spec.url
        }
        for (list in enabledCustom) {
            val text = store.readLastGoodText(list.id)
            currentTexts[list.id] = text ?: ""
            urls[list.id] = list.url
        }

        val outcomes = LinkedHashMap<String, ListFetchOutcome>()
        for (id in currentTexts.keys - urls.keys) outcomes[id] = ListFetchOutcome.NotModified
        for ((id, url) in urls) {
            val current = currentTexts[id]
            val meta = if (current.isNullOrEmpty() && id.startsWith("custom-")) null else metaMap[id]
            outcomes[id] = when (
                val result = AdblockFetch.fetchHttps(
                    context = appContext,
                    url = url,
                    etag = meta?.etag,
                    lastModified = meta?.lastModified,
                    maxBytes = CustomListValidator.MAX_LIST_BYTES,
                    userAgent = UPDATE_USER_AGENT,
                )
            ) {
                is FetchResult.Ok -> ListFetchOutcome.Updated(
                    text = result.text,
                    etag = result.etag,
                    lastModified = result.lastModified,
                )
                FetchResult.NotModified -> ListFetchOutcome.NotModified
                is FetchResult.Error -> ListFetchOutcome.Failed(result.message)
            }
        }

        val plan = AdblockUpdatePlanner.plan(currentTexts, outcomes)
        val now = System.currentTimeMillis()
        var message: String
        var isError = false

        if (plan.hasRuleChanges) {
            val bytes = compile(plan.textsById)
            if (bytes == null) {
                message = text(R.string.adblock_compile_failed_filters)
                isError = true
            } else {
                for ((id, outcome) in outcomes) {
                    if (outcome is ListFetchOutcome.Updated) {
                        metaMap[id] = AdblockStore.HttpMeta(outcome.etag, outcome.lastModified)
                        if (id in plan.changedIds) {
                            store.writeLastGoodText(id, outcome.text)
                            revs[id] = now
                        }
                    }
                }
                store.saveListRevs(revs)
                store.saveHttpMeta(metaMap)
                store.writeEngineCache(bytes)
                store.saveCacheKey(cacheKey(cfg))
                markReady()
                post { ready = true }
                val updatedCount = plan.changedIds.size
                val failedCount = plan.failedIds.size
                message = if (failedCount == 0) {
                    text(R.string.adblock_updated, updatedCount)
                } else {
                    text(R.string.adblock_updated_partly, updatedCount, failedCount)
                }
                isError = failedCount > 0
            }
        } else {
            for ((id, outcome) in outcomes) {
                if (outcome is ListFetchOutcome.Updated) {
                    metaMap[id] = AdblockStore.HttpMeta(outcome.etag, outcome.lastModified)
                }
            }
            store.saveHttpMeta(metaMap)
            val failedCount = plan.failedIds.size
            val activeCount = currentTexts.size
            message = when {
                activeCount == 0 -> text(R.string.adblock_no_lists)
                failedCount == activeCount ->
                    text(R.string.adblock_all_failed, failedCount)
                failedCount > 0 -> text(R.string.adblock_some_failed, failedCount)
                else -> text(R.string.adblock_up_to_date, activeCount)
            }
            isError = failedCount > 0
        }

        store.saveUpdateState(now, message, isError)
        post {
            lastChecked = now
            statusMessage = message
            statusError = isError
        }
    }

    // ---- Request + document helpers -------------------------------------------

    /**
     * Blocks a WebView background thread until the engine has loaded, so requests made
     * right after launch are filtered too. Must not be called on the main thread.
     */
    fun awaitReady(): Boolean {
        if (!readySnapshot) bootstrapped.await(BOOTSTRAP_WAIT_SECONDS, TimeUnit.SECONDS)
        return readySnapshot
    }

    fun isSkipCountdownEnabled(): Boolean = skipCountdownSnapshot

    fun updateSkipCountdown(enabled: Boolean) {
        skipCountdownSnapshot = enabled
        skipCountdown = enabled
        store.saveSkipCountdown(enabled)
    }

    private fun markReady() {
        engineRevision++
        readySnapshot = true
    }

    /**
     * Scriptlets to register for the origin of [url]; [callback] runs on the main thread, right after
     * launch only once the engine has loaded.
     */
    fun getScriptlets(url: String, callback: (String) -> Unit) {
        lookupExecutor.execute {
            val script = try {
                if (awaitReady()) AdblockContentScript.withTokens(PovCore.nativeScriptlets(url)) else ""
            } catch (_: Throwable) {
                ""
            }
            post { callback(script) }
        }
    }

    private fun text(id: Int, vararg args: Any): String = appContext.getString(id, *args)

    private fun applyStatus(message: String, error: Boolean) {
        statusMessage = message
        statusError = error
        store.saveUpdateState(lastChecked, message, error)
    }

    private fun post(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    companion object {
        private const val BOOTSTRAP_WAIT_SECONDS = 20L
        private const val UPDATE_USER_AGENT = "PovBrowser/1.0 (Android; adblock filter update)"

        @Volatile private var instance: AdblockManager? = null

        fun getInstance(context: Context): AdblockManager =
            instance ?: synchronized(this) {
                instance ?: AdblockManager(context.applicationContext).also { instance = it }
            }
    }
}
