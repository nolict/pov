package com.pov.browser.adblock

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

class AdblockStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val assets = appContext.assets
    private val rootDir = File(appContext.filesDir, "adblock")
    private val listsDir = File(rootDir, "lists")
    private var resourcesCache: String? = null
    private var catalogCache: Pair<Int, List<BuiltinListSpec>>? = null

    data class HttpMeta(val etag: String? = null, val lastModified: String? = null)

    @Synchronized
    fun loadCatalog(): Pair<Int, List<BuiltinListSpec>> {
        catalogCache?.let { return it }
        val raw = assets.open(CATALOG_ASSET).bufferedReader(Charsets.UTF_8).use { it.readText() }
        val obj = JSONObject(raw)
        val version = obj.optInt("version", 1)
        val array = obj.getJSONArray("lists")
        val lists = buildList {
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                add(
                    BuiltinListSpec(
                        id = item.getString("id"),
                        title = item.getString("title"),
                        url = item.getString("url"),
                        asset = item.getString("asset"),
                        defaultEnabled = item.optBoolean("defaultEnabled", true),
                        source = item.optString("source"),
                    ),
                )
            }
        }
        val loaded = version to lists
        catalogCache = loaded
        return loaded
    }

    fun loadConfig(): AdblockListConfig {
        val raw = prefs.getString(KEY_LIST_CONFIG, null) ?: return AdblockListConfig()
        return runCatching {
            val obj = JSONObject(raw)
            val overrides = LinkedHashMap<String, Boolean>()
            obj.optJSONObject("builtinOverrides")?.let { map ->
                val keys = map.keys()
                while (keys.hasNext()) {
                    val id = keys.next()
                    overrides[id] = map.optBoolean(id)
                }
            }
            val customLists = buildList {
                val array = obj.optJSONArray("customLists") ?: JSONArray()
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val id = item.optString("id")
                    val url = item.optString("url")
                    if (id.isEmpty() || url.isEmpty()) continue
                    add(
                        CustomListConfig(
                            id = id,
                            title = item.optString("title").ifEmpty { url },
                            url = url,
                            enabled = item.optBoolean("enabled", true),
                        ),
                    )
                }
            }
            AdblockListConfig(overrides, customLists)
        }.getOrDefault(AdblockListConfig())
    }

    fun saveConfig(config: AdblockListConfig) {
        val obj = JSONObject()
        val overridesObj = JSONObject()
        for ((id, enabled) in config.builtinOverrides) {
            overridesObj.put(id, enabled)
        }
        obj.put("builtinOverrides", overridesObj)
        val customArray = JSONArray()
        for (list in config.customLists) {
            customArray.put(
                JSONObject()
                    .put("id", list.id)
                    .put("title", list.title)
                    .put("url", list.url)
                    .put("enabled", list.enabled),
            )
        }
        obj.put("customLists", customArray)
        prefs.edit().putString(KEY_LIST_CONFIG, obj.toString()).apply()
    }

    fun loadGlobalEnabled(): Boolean = prefs.getBoolean(KEY_GLOBAL_ENABLED, true)

    fun saveGlobalEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_GLOBAL_ENABLED, enabled).apply()
    }

    fun loadExceptions(): Set<String> {
        val raw = prefs.getString(KEY_EXCEPTIONS, null) ?: return emptySet()
        return runCatching {
            val array = JSONArray(raw)
            buildSet {
                for (i in 0 until array.length()) {
                    val site = array.optString(i).trim()
                    if (site.isNotEmpty()) add(site)
                }
            }
        }.getOrDefault(emptySet())
    }

    fun saveExceptions(exceptions: Set<String>) {
        val array = JSONArray()
        for (site in exceptions) array.put(site)
        prefs.edit().putString(KEY_EXCEPTIONS, array.toString()).apply()
    }

    fun loadHttpMeta(): Map<String, HttpMeta> {
        val raw = prefs.getString(KEY_HTTP_META, null) ?: return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val result = LinkedHashMap<String, HttpMeta>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                val item = obj.optJSONObject(id) ?: continue
                result[id] = HttpMeta(
                    etag = item.optString("etag").takeIf { it.isNotEmpty() },
                    lastModified = item.optString("lastModified").takeIf { it.isNotEmpty() },
                )
            }
            result
        }.getOrDefault(emptyMap())
    }

    fun saveHttpMeta(meta: Map<String, HttpMeta>) {
        val obj = JSONObject()
        for ((id, item) in meta) {
            val entry = JSONObject()
            item.etag?.let { entry.put("etag", it) }
            item.lastModified?.let { entry.put("lastModified", it) }
            obj.put(id, entry)
        }
        prefs.edit().putString(KEY_HTTP_META, obj.toString()).apply()
    }

    fun loadListRevs(): Map<String, Long> {
        val raw = prefs.getString(KEY_LIST_REVS, null) ?: return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val result = LinkedHashMap<String, Long>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                result[id] = obj.optLong(id, 0L)
            }
            result
        }.getOrDefault(emptyMap())
    }

    fun saveListRevs(revs: Map<String, Long>) {
        val obj = JSONObject()
        for ((id, rev) in revs) obj.put(id, rev)
        prefs.edit().putString(KEY_LIST_REVS, obj.toString()).apply()
    }

    fun loadLastChecked(): Long = prefs.getLong(KEY_LAST_CHECKED, 0L)

    fun loadLastMessage(): String? = prefs.getString(KEY_LAST_MESSAGE, null)

    fun loadLastError(): Boolean = prefs.getBoolean(KEY_LAST_ERROR, false)

    fun saveUpdateState(lastChecked: Long, message: String?, error: Boolean) {
        prefs.edit()
            .putLong(KEY_LAST_CHECKED, lastChecked)
            .putString(KEY_LAST_MESSAGE, message)
            .putBoolean(KEY_LAST_ERROR, error)
            .apply()
    }

    fun loadCacheKey(): String? = prefs.getString(KEY_CACHE_KEY, null)

    fun saveCacheKey(key: String) {
        prefs.edit().putString(KEY_CACHE_KEY, key).apply()
    }

    fun readEngineCache(): ByteArray? {
        val file = File(rootDir, CACHE_FILE)
        if (!file.isFile) return null
        return runCatching { file.readBytes() }.getOrNull()
    }

    fun writeEngineCache(bytes: ByteArray) {
        writeAtomically(File(rootDir, CACHE_FILE), bytes)
    }

    fun deleteEngineCache() {
        runCatching { File(rootDir, CACHE_FILE).delete() }
    }

    fun readLastGoodText(id: String): String? {
        val file = File(listsDir, "${safeFileName(id)}.txt")
        if (!file.isFile) return null
        return runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
    }

    fun writeLastGoodText(id: String, text: String) {
        writeAtomically(File(listsDir, "${safeFileName(id)}.txt"), text.toByteArray(Charsets.UTF_8))
    }

    fun deleteLastGoodText(id: String) {
        runCatching { File(listsDir, "${safeFileName(id)}.txt").delete() }
    }

    fun readAssetText(assetPath: String): String? {
        return runCatching {
            assets.open(assetPath).bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrNull()
    }

    @Synchronized
    fun readResourcesJson(): String {
        resourcesCache?.let { return it }
        val raw = assets.open(RESOURCES_ASSET).bufferedReader(Charsets.UTF_8).use { it.readText() }
        resourcesCache = raw
        return raw
    }

    private fun writeAtomically(target: File, bytes: ByteArray) {
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, "${target.name}.tmp")
        temp.writeBytes(bytes)
        try {
            Files.move(
                temp.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } catch (_: Exception) {
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
        }
    }

    private fun safeFileName(id: String): String =
        id.map { if (it.isLetterOrDigit() || it == '-' || it == '_') it else '_' }.joinToString("")

    private companion object {
        const val PREFS_NAME = "pov_adblock"
        const val CATALOG_ASSET = "adblock/catalog.json"
        const val RESOURCES_ASSET = "adblock/resources.json"
        const val CACHE_FILE = "cache.dat"
        const val KEY_GLOBAL_ENABLED = "global_enabled"
        const val KEY_EXCEPTIONS = "site_exceptions"
        const val KEY_LIST_CONFIG = "list_config"
        const val KEY_HTTP_META = "http_meta"
        const val KEY_LIST_REVS = "list_revs"
        const val KEY_LAST_CHECKED = "last_checked"
        const val KEY_LAST_MESSAGE = "last_message"
        const val KEY_LAST_ERROR = "last_error"
        const val KEY_CACHE_KEY = "engine_cache_key"
    }
}
