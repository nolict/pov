package com.pov.browser.extensions

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipInputStream
import org.json.JSONArray
import org.json.JSONObject

internal object ExtensionPackage {
    private const val MAX_TOTAL_BYTES = 64L * 1024 * 1024
    private const val MAX_FILES = 4000
    private const val MAX_MANIFEST_BYTES = 1024 * 1024

    /** Extracts the ZIP entries under [dest], rejecting paths that would escape it. */
    fun extract(zipBytes: ByteArray, dest: File) {
        dest.mkdirs()
        val root = dest.canonicalFile
        var total = 0L
        var files = 0
        try {
            ZipInputStream(ByteArrayInputStream(zipBytes)).use { input ->
                while (true) {
                    val entry = input.nextEntry ?: break
                    if (entry.isDirectory) continue
                    files += 1
                    require(files <= MAX_FILES) { "Too many files in the extension" }
                    val name = entry.name.replace('\\', '/')
                    require(!name.startsWith("/") && name.split('/').none { it == ".." || it == "." }) {
                        "Unsafe path in the extension: $name"
                    }
                    val out = File(dest, name)
                    require(out.canonicalFile.startsWith(root)) { "Unsafe path in the extension: $name" }
                    out.parentFile?.mkdirs()
                    out.outputStream().use { output ->
                        val buffer = ByteArray(8192)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            total += read
                            require(total <= MAX_TOTAL_BYTES) { "The extension is too large" }
                            output.write(buffer, 0, read)
                        }
                    }
                }
            }
        } catch (error: IOException) {
            throw IllegalArgumentException("Broken or encrypted extension archive", error)
        }
    }

    /** Reads [manifest.json] from an extracted extension and builds its metadata. */
    fun parse(dir: File, id: String, sourceUrl: String?, installedAt: Long): InstalledExtension {
        val manifestFile = File(dir, "manifest.json")
        require(manifestFile.isFile && manifestFile.length() <= MAX_MANIFEST_BYTES) { "manifest.json is missing" }
        val manifest = runCatching { JSONObject(manifestFile.readText()) }.getOrElse {
            throw IllegalArgumentException("manifest.json is not valid JSON")
        }
        val manifestVersion = manifest.optInt("manifest_version", 0)
        require(manifestVersion == 2 || manifestVersion == 3) { "Unsupported manifest_version $manifestVersion" }

        val messages = loadMessages(dir, manifest.optString("default_locale"))
        fun resolve(value: String): String {
            val key = ExtensionPatterns.messageKey(value) ?: return value
            return messages[key.lowercase()] ?: value
        }

        val name = resolve(manifest.optString("name")).trim().ifBlank { id }
        val description = resolve(manifest.optString("description")).trim()
        val version = manifest.optString("version").trim().ifBlank { "0" }

        val scripts = mutableListOf<ExtensionContentScript>()
        val rawScripts = manifest.optJSONArray("content_scripts")
        if (rawScripts != null) {
            for (i in 0 until rawScripts.length()) {
                val item = rawScripts.optJSONObject(i) ?: continue
                val matches = strings(item, "matches")
                val js = strings(item, "js").filter { safePath(dir, it) != null }
                val css = strings(item, "css").filter { safePath(dir, it) != null }
                if (matches.isEmpty() || (js.isEmpty() && css.isEmpty())) continue
                val runAt = item.optString("run_at", "document_idle").takeIf {
                    it in setOf("document_start", "document_end", "document_idle")
                } ?: "document_idle"
                scripts.add(
                    ExtensionContentScript(
                        matches = matches,
                        excludeMatches = strings(item, "exclude_matches"),
                        js = js,
                        css = css,
                        runAt = runAt,
                        allFrames = item.optBoolean("all_frames", false),
                    ),
                )
            }
        }

        val permissions = strings(manifest, "permissions")
        val background = manifest.optJSONObject("background")
        val backgroundScripts = mutableListOf<String>()
        if (background != null) {
            background.optString("service_worker").takeIf { it.isNotBlank() && safePath(dir, it) != null }?.let(backgroundScripts::add)
            val rawBackground = background.optJSONArray("scripts")
            if (rawBackground != null) {
                for (i in 0 until rawBackground.length()) {
                    val path = rawBackground.optString(i)
                    if (path.isNotBlank() && safePath(dir, path) != null) backgroundScripts.add(path)
                }
            }
        }
        val action = manifest.optJSONObject("action") ?: manifest.optJSONObject("browser_action")
        val popupPath = entryPath(dir, action?.optString("default_popup"))
        val optionsPage = manifest.optJSONObject("options_ui")?.optString("page")
            ?.takeIf { it.isNotBlank() }
            ?: manifest.optString("options_page")
        val optionsPath = entryPath(dir, optionsPage)
        val sidePanelPath = entryPath(dir, manifest.optJSONObject("side_panel")?.optString("default_path"))
        val hasBackground = backgroundScripts.isNotEmpty()

        return InstalledExtension(
            id = id,
            name = name,
            version = version,
            description = description,
            enabled = true,
            scripts = scripts,
            permissions = permissions,
            hasBackground = hasBackground,
            sourceUrl = sourceUrl,
            installedAt = installedAt,
            backgroundScripts = backgroundScripts,
            popupPath = popupPath,
            optionsPath = optionsPath,
            sidePanelPath = sidePanelPath,
        )
    }

    /** A manifest entry ("page.html?mode") whose file part exists inside [dir]. */
    private fun entryPath(dir: File, raw: String?): String? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return null
        val file = value.substringBefore('?').substringBefore('#')
        return value.takeIf { safePath(dir, file) != null }
    }

    /** A file inside the extension, or null when the manifest names a path outside it. */
    fun safePath(dir: File, relative: String): File? {
        if (relative.isBlank()) return null
        val file = File(dir, relative.removePrefix("/").removePrefix("./"))
        return file.takeIf { it.canonicalFile.startsWith(dir.canonicalFile) && it.isFile }
    }

    private fun strings(obj: JSONObject, key: String): List<String> {
        val array = obj.optJSONArray(key) ?: return emptyList()
        val out = mutableListOf<String>()
        for (i in 0 until array.length()) {
            val value = array.optString(i).takeIf { it.isNotBlank() } ?: continue
            out.add(value)
        }
        return out
    }

    private fun loadMessages(dir: File, defaultLocale: String): Map<String, String> {
        val locales = buildList {
            defaultLocale.trim().takeIf { it.isNotEmpty() }?.let(::add)
            if ("en" !in this) add("en")
        }
        val messages = mutableMapOf<String, String>()
        for (locale in locales) {
            val file = File(dir, "_locales/$locale/messages.json")
            if (!file.isFile || file.length() > MAX_MANIFEST_BYTES) continue
            val json = runCatching { JSONObject(file.readText()) }.getOrNull() ?: continue
            val keys = json.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val text = json.optJSONObject(key)?.optString("message").orEmpty()
                if (text.isNotEmpty() && key.lowercase() !in messages) messages[key.lowercase()] = text
            }
            if (locale == defaultLocale && messages.isNotEmpty()) break
        }
        return messages
    }
}

internal object Cws {
    private const val MAX_RESPONSE = 32 * 1024 * 1024

    /** Downloads the public CRX for [id] through Chrome's update endpoint. */
    fun download(id: String): ByteArray {
        val address = "https://clients2.google.com/service/update2/crx?response=redirect" +
            "&prodversion=130.0&acceptformat=crx2,crx3&x=id%3D$id%26uc"
        val connection = runCatching { java.net.URL(address).openConnection() as java.net.HttpURLConnection }
            .getOrElse { throw IOException("Bad download address") }
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        connection.instanceFollowRedirects = true
        connection.setRequestProperty(
            "User-Agent",
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36",
        )
        try {
            val code = connection.responseCode
            if (code != 200) throw IOException("Chrome Web Store answered HTTP $code")
            val bytes = connection.inputStream.use { readLimited(it, MAX_RESPONSE) }
            if (bytes.size >= 4 && String(bytes, 0, 4, Charsets.US_ASCII) == "<?xm") {
                throw IOException("Extension not found on Chrome Web Store")
            }
            return bytes
        } finally {
            connection.disconnect()
        }
    }

    fun readLimited(input: InputStream, limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > limit) throw IOException("File is too large")
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }
}
