package com.pov.browser.adblock

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pov.browser.core.PovCore
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Callable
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
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var activeConfig: AdblockListConfig = store.loadConfig()
    @Volatile private var activeCatalog: List<BuiltinListSpec> = emptyList()
    @Volatile private var activeCatalogVersion: Int = 1
    @Volatile private var policySnapshot: AdblockPolicy =
        AdblockPolicy(store.loadGlobalEnabled(), store.loadExceptions())
    @Volatile private var readySnapshot: Boolean = false
    private var initialized = false
    private var initStarted = false

    var policy by mutableStateOf(policySnapshot)
        private set
    var config by mutableStateOf(activeConfig)
        private set
    var catalog by mutableStateOf<List<BuiltinListSpec>>(emptyList())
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
        executor.execute {
            try {
                ensureInitialized()
                bootstrapEngine()
            } catch (e: Exception) {
                val message = "Gagal memuat adblock: ${e.message ?: "kesalahan tidak diketahui"}"
                store.saveUpdateState(store.loadLastChecked(), message, true)
                post {
                    statusMessage = message
                    statusError = true
                }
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
        SiteKey.preload()
        val (version, lists) = store.loadCatalog()
        activeCatalog = lists
        activeCatalogVersion = version
        initialized = true
        post { catalog = lists }
        if (!resourcesOk) {
            val message = "Gagal memuat sumber daya filter"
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
                readySnapshot = true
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
            readySnapshot = true
            post { ready = true }
        } else {
            val message = "Gagal mengompilasi filter bawaan"
            store.saveUpdateState(store.loadLastChecked(), message, true)
            post {
                ready = false
                statusMessage = message
                statusError = true
            }
        }
    }

    private fun compileTexts(cfg: AdblockListConfig): ByteArray? {
        val texts = ArrayList<String>()
        for (id in cfg.enabledBuiltinIds(activeCatalog)) {
            val spec = activeCatalog.firstOrNull { it.id == id } ?: continue
            val text = store.readLastGoodText(id) ?: store.readAssetText(spec.asset) ?: continue
            texts.add(text)
        }
        for (list in cfg.customLists) {
            if (!list.enabled) continue
            val text = store.readLastGoodText(list.id) ?: continue
            texts.add(text)
        }
        val combined = buildString {
            for (text in texts) {
                append(text)
                if (!text.endsWith("\n")) append('\n')
            }
        }
        return try {
            PovCore.nativeCompileAdblock(combined)
        } catch (_: Throwable) {
            null
        }
    }

    private fun cacheKey(cfg: AdblockListConfig): String {
        val revs = store.loadListRevs()
        val ids = cfg.enabledBuiltinIds(activeCatalog) + cfg.enabledCustomIds()
        val entries = ids.joinToString(";") { "$it:${revs[it] ?: 0L}" }
        return "v2|cat$activeCatalogVersion|$entries"
    }

    private fun applyCandidate(candidate: AdblockListConfig, successMessage: String): String? {
        val bytes = compileTexts(candidate)
            ?: return "Gagal mengompilasi filter; konfigurasi lama dipertahankan"
        return try {
            store.writeEngineCache(bytes)
            store.saveCacheKey(cacheKey(candidate))
            store.saveConfig(candidate)
            activeConfig = candidate
            readySnapshot = true
            post {
                config = candidate
                ready = true
                applyStatus(successMessage, false)
            }
            null
        } catch (e: Exception) {
            "Gagal menyimpan konfigurasi: ${e.message ?: "kesalahan tidak diketahui"}"
        }
    }

    private fun startMutation(work: () -> String?) {
        post { mutating = true }
        executor.execute {
            ensureInitialized()
            val error = try {
                work()
            } catch (e: Exception) {
                e.message ?: "Terjadi kesalahan"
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

    // ---- List configuration ----------------------------------------------------

    fun setBuiltinEnabled(id: String, enabled: Boolean) {
        startMutation {
            val spec = activeCatalog.firstOrNull { it.id == id } ?: return@startMutation "Daftar tidak ditemukan"
            val candidate = activeConfig.withBuiltinEnabled(spec, enabled)
            applyCandidate(candidate, "Filter diterapkan")
        }
    }

    fun setCustomEnabled(id: String, enabled: Boolean) {
        startMutation {
            val list = activeConfig.customLists.firstOrNull { it.id == id }
                ?: return@startMutation "Daftar kustom tidak ditemukan"
            if (enabled && store.readLastGoodText(id) == null) {
                val result = AdblockFetch.fetchHttps(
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
                        return@startMutation "Gagal mengunduh daftar kustom: respons tidak termodifikasi"
                    is FetchResult.Error ->
                        return@startMutation "Gagal mengunduh daftar kustom: ${result.message}"
                }
            }
            val candidate = activeConfig.withCustomEnabled(id, enabled)
            applyCandidate(candidate, "Filter diterapkan")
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
                error = e.message ?: "Terjadi kesalahan"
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
                url = validated.url,
                etag = null,
                lastModified = null,
                maxBytes = CustomListValidator.MAX_LIST_BYTES,
                userAgent = UPDATE_USER_AGENT,
            )
        ) {
            is FetchResult.Ok -> result
            FetchResult.NotModified -> return "Gagal mengunduh daftar kustom: respons tidak termodifikasi"
            is FetchResult.Error -> return "Gagal mengunduh daftar kustom: ${result.message}"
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
        val error = applyCandidate(candidate, "Daftar kustom ditambahkan")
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
        CustomListUrlError.EMPTY -> "URL daftar tidak boleh kosong"
        CustomListUrlError.NOT_HTTPS -> "URL daftar harus menggunakan HTTPS"
        CustomListUrlError.MALFORMED -> "URL daftar tidak valid"
        CustomListUrlError.DUPLICATE -> "URL daftar sudah ditambahkan"
    }

    fun removeCustomList(id: String) {
        startMutation {
            val candidate = activeConfig.withCustomRemoved(id)
            val error = applyCandidate(candidate, "Daftar kustom dihapus")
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
                val message = "Pembaruan filter gagal: ${e.message ?: "kesalahan tidak diketahui"}"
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
            val message = "Pembaruan filter gagal: ${e.message ?: "kesalahan tidak diketahui"}"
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
        val enabledBuiltins = cfg.enabledBuiltinIds(activeCatalog)
        val enabledCustom = cfg.customLists.filter { it.enabled }
        val metaMap = store.loadHttpMeta().toMutableMap()
        val revs = store.loadListRevs().toMutableMap()
        val currentTexts = LinkedHashMap<String, String>()
        val urls = LinkedHashMap<String, String>()

        for (id in enabledBuiltins) {
            val spec = activeCatalog.firstOrNull { it.id == id } ?: continue
            val text = store.readLastGoodText(id) ?: store.readAssetText(spec.asset) ?: ""
            currentTexts[id] = text
            urls[id] = spec.url
        }
        for (list in enabledCustom) {
            val text = store.readLastGoodText(list.id)
            currentTexts[list.id] = text ?: ""
            urls[list.id] = list.url
        }

        val outcomes = LinkedHashMap<String, ListFetchOutcome>()
        for ((id, url) in urls) {
            val current = currentTexts[id]
            val meta = if (current.isNullOrEmpty() && id.startsWith("custom-")) null else metaMap[id]
            outcomes[id] = when (
                val result = AdblockFetch.fetchHttps(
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
            val combined = buildString {
                for (text in plan.textsById.values) {
                    append(text)
                    if (!text.endsWith("\n")) append('\n')
                }
            }
            val bytes = try {
                PovCore.nativeCompileAdblock(combined)
            } catch (_: Throwable) {
                null
            }
            if (bytes == null) {
                message = "Gagal mengompilasi filter; filter lama dipertahankan"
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
                readySnapshot = true
                post { ready = true }
                val updatedCount = plan.changedIds.size
                val failedCount = plan.failedIds.size
                message = if (failedCount == 0) {
                    "Filter diperbarui ($updatedCount daftar)"
                } else {
                    "Filter diperbarui ($updatedCount daftar), $failedCount daftar gagal"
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
                activeCount == 0 -> "Tidak ada daftar filter aktif"
                failedCount == activeCount ->
                    "Gagal memperbarui $failedCount daftar; filter lama dipertahankan"
                failedCount > 0 -> "Sebagian daftar gagal diperbarui ($failedCount)"
                else -> "Semua filter sudah terbaru ($activeCount daftar diperiksa)"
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

    // ---- Request + cosmetic helpers -------------------------------------------

    fun getCosmeticScript(url: String, callback: (String) -> Unit) {
        executor.execute {
            val script = try {
                PovCore.nativeCosmeticScript(url)
            } catch (_: Throwable) {
                ""
            }
            post { callback(script) }
        }
    }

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
        private const val UPDATE_USER_AGENT = "PovBrowser/1.0 (Android; adblock filter update)"

        @Volatile private var instance: AdblockManager? = null

        fun getInstance(context: Context): AdblockManager =
            instance ?: synchronized(this) {
                instance ?: AdblockManager(context.applicationContext).also { instance = it }
            }
    }
}
