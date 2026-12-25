package com.pov.browser.extensions

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.mutableStateListOf
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Installs Chrome extensions into app storage and answers the scripts to run for a page.
 * One instance per process, so every profile and panel sees the same list.
 */
class ExtensionManager private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("pov_extensions", Context.MODE_PRIVATE)
    private val storagePrefs = appContext.getSharedPreferences("pov_extension_storage", Context.MODE_PRIVATE)
    private val root = File(appContext.filesDir, "extensions")
    private val loadedContents = ConcurrentHashMap<String, Map<String, String>>()

    /** Installed extensions in install order. Compose observes this list. */
    val extensions = mutableStateListOf<InstalledExtension>()

    init {
        load()
    }

    suspend fun installFromUri(uri: Uri): Result<InstalledExtension> = runCatching {
        val bytes = withContext(Dispatchers.IO) {
            val stream = appContext.contentResolver.openInputStream(uri)
                ?: throw IOException("The file could not be opened")
            stream.use { Cws.readLimited(it, Crx.MAX_PACKAGE_BYTES) }
        }
        installBytes(bytes, cwsId = null, sourceUrl = uri.toString())
    }

    suspend fun installFromUrl(input: String): Result<InstalledExtension> = runCatching {
        val id = ExtensionPatterns.cwsId(input)
            ?: throw IllegalArgumentException("Not a Chrome Web Store link or extension id")
        val bytes = withContext(Dispatchers.IO) { Cws.download(id) }
        installBytes(bytes, cwsId = id, sourceUrl = "https://chromewebstore.google.com/detail/$id")
    }

    fun setEnabled(id: String, enabled: Boolean) {
        val index = extensions.indexOfFirst { it.id == id }
        if (index < 0) return
        extensions[index] = extensions[index].copy(enabled = enabled)
        persist()
    }

    fun remove(id: String) {
        val index = extensions.indexOfFirst { it.id == id }
        if (index >= 0) extensions.removeAt(index)
        loadedContents.remove(id)
        File(root, id).deleteRecursively()
        storagePrefs.edit().remove(id).apply()
        persist()
    }

    /** The JavaScript for [url] in the given page phase (document start, or the rest). */
    fun scriptFor(url: String, start: Boolean, token: String): String? {
        val installed = extensions.toList()
        if (installed.isEmpty()) return null
        val out = StringBuilder()
        for (extension in installed) {
            if (!extension.enabled) continue
            val parts = extension.scripts.filter { script ->
                ExtensionPatterns.matchesScript(script, url) &&
                    if (start) script.runAt == "document_start" else script.runAt != "document_start"
            }
            if (parts.isEmpty()) continue
            val files = contents(extension.id)
            val js = StringBuilder()
            val css = StringBuilder()
            for (part in parts) {
                for (path in part.js) {
                    val text = files[path] ?: continue
                    if (text.isNotBlank()) js.append(";\n").append(text)
                }
                for (path in part.css) {
                    val text = files[path] ?: continue
                    if (text.isNotBlank()) css.append(text).append('\n')
                }
            }
            if (js.isBlank() && css.isBlank()) continue
            out.append(ExtensionScripts.wrap(extension.id, token, js.toString(), css.toString()))
            out.append('\n')
        }
        return out.takeIf { it.isNotEmpty() }?.toString()
    }

    // ---- Extension storage bridge ----

    fun storageAll(id: String): String {
        if (extensions.none { it.id == id }) return "{}"
        return storagePrefs.getString(id, null) ?: "{}"
    }

    fun storageSet(id: String, valuesJson: String) {
        if (extensions.none { it.id == id } || valuesJson.length > MAX_STORAGE_BYTES) return
        runCatching {
            val current = JSONObject(storageAll(id))
            val incoming = JSONObject(valuesJson)
            val keys = incoming.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                current.put(key, incoming.get(key))
            }
            storagePrefs.edit().putString(id, current.toString()).apply()
        }
    }

    fun storageRemove(id: String, keysJson: String) {
        if (extensions.none { it.id == id }) return
        runCatching {
            val current = JSONObject(storageAll(id))
            val keys = JSONArray(keysJson)
            for (i in 0 until keys.length()) current.remove(keys.optString(i))
            storagePrefs.edit().putString(id, current.toString()).apply()
        }
    }

    // ---- Install and persistence ----

    private suspend fun installBytes(bytes: ByteArray, cwsId: String?, sourceUrl: String?): InstalledExtension {
        val extension = withContext(Dispatchers.IO) { doInstall(bytes, cwsId, sourceUrl) }
        val index = extensions.indexOfFirst { it.id == extension.id }
        if (index >= 0) extensions[index] = extension else extensions.add(extension)
        persist()
        return extension
    }

    private fun doInstall(bytes: ByteArray, cwsId: String?, sourceUrl: String?): InstalledExtension {
        require(bytes.size <= Crx.MAX_PACKAGE_BYTES) { "The extension is too large" }
        val zip = Crx.toZip(bytes)
        root.mkdirs()
        val temp = File(root, ".install-${System.nanoTime()}")
        try {
            ExtensionPackage.extract(zip, temp)
            val id = cwsId ?: ExtensionPatterns.generateId(bytes)
            val extension = ExtensionPackage.parse(temp, id, sourceUrl, System.currentTimeMillis())
            val dest = File(root, id)
            if (dest.exists()) dest.deleteRecursively()
            if (!temp.renameTo(dest)) {
                temp.copyRecursively(dest, overwrite = true)
                temp.deleteRecursively()
            }
            loadedContents.remove(id)
            return extension
        } finally {
            if (temp.exists()) temp.deleteRecursively()
        }
    }

    private fun contents(id: String): Map<String, String> = loadedContents.getOrPut(id) {
        val extension = extensions.firstOrNull { it.id == id } ?: return@getOrPut emptyMap()
        val dir = File(root, id)
        val map = mutableMapOf<String, String>()
        for (script in extension.scripts) {
            for (path in script.js + script.css) {
                if (path in map) continue
                val file = ExtensionPackage.safePath(dir, path) ?: continue
                if (file.length() > MAX_SCRIPT_BYTES) continue
                runCatching { map[path] = file.readText() }
            }
        }
        map
    }

    private fun persist() {
        val array = JSONArray()
        for (extension in extensions) array.put(toJson(extension))
        prefs.edit().putString(KEY_LIST, array.toString()).apply()
    }

    private fun load() {
        val raw = prefs.getString(KEY_LIST, null) ?: return
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val extension = runCatching { fromJson(obj) }.getOrNull() ?: continue
            if (File(root, extension.id).isDirectory) extensions.add(extension)
        }
    }

    private fun toJson(extension: InstalledExtension): JSONObject {
        val scripts = JSONArray()
        for (script in extension.scripts) {
            scripts.put(
                JSONObject()
                    .put("matches", JSONArray(script.matches))
                    .put("excludeMatches", JSONArray(script.excludeMatches))
                    .put("js", JSONArray(script.js))
                    .put("css", JSONArray(script.css))
                    .put("runAt", script.runAt)
                    .put("allFrames", script.allFrames),
            )
        }
        return JSONObject()
            .put("id", extension.id)
            .put("name", extension.name)
            .put("version", extension.version)
            .put("description", extension.description)
            .put("enabled", extension.enabled)
            .put("scripts", scripts)
            .put("permissions", JSONArray(extension.permissions))
            .put("hasBackground", extension.hasBackground)
            .put("sourceUrl", extension.sourceUrl ?: JSONObject.NULL)
            .put("installedAt", extension.installedAt)
    }

    private fun fromJson(obj: JSONObject): InstalledExtension {
        val scripts = mutableListOf<ExtensionContentScript>()
        val rawScripts = obj.optJSONArray("scripts") ?: JSONArray()
        for (i in 0 until rawScripts.length()) {
            val item = rawScripts.optJSONObject(i) ?: continue
            scripts.add(
                ExtensionContentScript(
                    matches = stringList(item.optJSONArray("matches")),
                    excludeMatches = stringList(item.optJSONArray("excludeMatches")),
                    js = stringList(item.optJSONArray("js")),
                    css = stringList(item.optJSONArray("css")),
                    runAt = item.optString("runAt", "document_idle"),
                    allFrames = item.optBoolean("allFrames", false),
                ),
            )
        }
        return InstalledExtension(
            id = obj.getString("id"),
            name = obj.optString("name"),
            version = obj.optString("version"),
            description = obj.optString("description"),
            enabled = obj.optBoolean("enabled", true),
            scripts = scripts,
            permissions = stringList(obj.optJSONArray("permissions")),
            hasBackground = obj.optBoolean("hasBackground", false),
            sourceUrl = if (obj.isNull("sourceUrl")) null else obj.optString("sourceUrl"),
            installedAt = obj.optLong("installedAt"),
        )
    }

    private fun stringList(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        val out = mutableListOf<String>()
        for (i in 0 until array.length()) {
            val value = array.optString(i)
            if (value.isNotEmpty()) out.add(value)
        }
        return out
    }

    companion object {
        private const val KEY_LIST = "installed"
        private const val MAX_STORAGE_BYTES = 256 * 1024
        private const val MAX_SCRIPT_BYTES = 2L * 1024 * 1024

        @Volatile
        private var instance: ExtensionManager? = null

        fun getInstance(context: Context): ExtensionManager =
            instance ?: synchronized(this) {
                instance ?: ExtensionManager(context.applicationContext).also { instance = it }
            }
    }
}

/** Bridge exposed to extension scripts; every call must carry the token of the tab. */
class ExtensionBridge(private val manager: ExtensionManager, private val token: String) {
    @android.webkit.JavascriptInterface
    fun storageAll(token: String, id: String): String =
        if (token == this.token) manager.storageAll(id) else "{}"

    @android.webkit.JavascriptInterface
    fun storageSet(token: String, id: String, valuesJson: String) {
        if (token == this.token) manager.storageSet(id, valuesJson)
    }

    @android.webkit.JavascriptInterface
    fun storageRemove(token: String, id: String, keysJson: String) {
        if (token == this.token) manager.storageRemove(id, keysJson)
    }

    @android.webkit.JavascriptInterface
    fun log(token: String, id: String, message: String) {
        if (token == this.token) Log.w("PovExtensions", "$id: ${message.take(500)}")
    }
}
