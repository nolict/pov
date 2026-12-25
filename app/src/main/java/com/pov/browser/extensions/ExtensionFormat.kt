package com.pov.browser.extensions

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/** One content script block from a .povx manifest. */
data class PovContentScript(
    val matches: List<String>,
    val excludeMatches: List<String>,
    val js: List<String>,
    val css: List<String>,
    val runAt: String,
)

/** An installed Pov extension. The package is a plain directory plus manifest.json. */
data class PovExtension(
    val id: String,
    val name: String,
    val version: String,
    val description: String,
    val author: String,
    val minEngineVersion: Int,
    val permissions: List<String>,
    val background: String?,
    val backgroundModule: Boolean,
    val popup: String?,
    val options: String?,
    val sidePanel: String?,
    val defaultLocale: String?,
    val contentScripts: List<PovContentScript>,
    val enabled: Boolean = true,
)

/** One entry of the remote extension store. */
data class StoreEntry(
    val id: String,
    val name: String,
    val version: String,
    val description: String,
    val author: String,
    val packageUrl: String,
    val sha256: String,
    val minEngineVersion: Int,
    val premium: Boolean,
)

object PovExtensionFormat {
    const val ENGINE_VERSION = 1
    const val MANIFEST = "manifest.json"
    const val MAX_PACKAGE_BYTES = 64L * 1024 * 1024
    const val MAX_FILE_BYTES = 8 * 1024 * 1024
    private const val MAX_FILES = 2000

    fun parse(dir: File, enabled: Boolean): PovExtension? {
        val manifestFile = safePath(dir, MANIFEST) ?: return null
        val manifest = runCatching { JSONObject(manifestFile.readText()) }.getOrNull() ?: return null
        val id = manifest.optString("id").trim()
        val name = manifest.optString("name").trim()
        val version = manifest.optString("version").trim()
        if (id.isEmpty() || name.isEmpty() || version.isEmpty() || !ID_PATTERN.matches(id)) return null
        val contentScripts = mutableListOf<PovContentScript>()
        val scripts = manifest.optJSONArray("contentScripts")
        if (scripts != null) {
            for (i in 0 until scripts.length()) {
                val obj = scripts.optJSONObject(i) ?: continue
                val js = existingFiles(dir, strings(obj, "js"))
                val css = existingFiles(dir, strings(obj, "css"))
                if (js.isEmpty() && css.isEmpty()) continue
                contentScripts.add(
                    PovContentScript(
                        matches = strings(obj, "matches").ifEmpty { listOf("<all_urls>") },
                        excludeMatches = strings(obj, "excludeMatches"),
                        js = js,
                        css = css,
                        runAt = obj.optString("runAt").ifBlank { "document_end" },
                    ),
                )
            }
        }
        return PovExtension(
            id = id,
            name = name,
            version = version,
            description = manifest.optString("description"),
            author = manifest.optString("author"),
            minEngineVersion = manifest.optInt("minEngineVersion", 1),
            permissions = strings(manifest, "permissions"),
            background = entryPath(dir, manifest.optString("background")),
            backgroundModule = manifest.optString("backgroundType", "classic") == "module",
            popup = entryPath(dir, manifest.optString("popup")),
            options = entryPath(dir, manifest.optString("options")),
            sidePanel = entryPath(dir, manifest.optString("sidePanel")),
            defaultLocale = manifest.optString("defaultLocale").takeIf { it.isNotBlank() },
            contentScripts = contentScripts,
            enabled = enabled,
        )
    }

    /** Extracts a .povx zip into [target], rejecting path traversal and oversized packages. */
    fun unzip(bytes: ByteArray, target: File): Result<Unit> = runCatching {
        target.deleteRecursively()
        target.mkdirs()
        val base = target.canonicalFile
        var total = 0L
        var count = 0
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (++count > MAX_FILES) error("too many files")
                val name = entry.name.replace('\\', '/').trimStart('/')
                if (name.isEmpty() || name.contains("..")) continue
                val out = File(base, name).canonicalFile
                if (!out.path.startsWith(base.path + File.separator) && out != base) continue
                if (entry.isDirectory) {
                    out.mkdirs()
                    continue
                }
                out.parentFile?.mkdirs()
                val buffer = ByteArrayOutputStream()
                val chunk = ByteArray(16 * 1024)
                while (true) {
                    val read = zip.read(chunk)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_PACKAGE_BYTES || buffer.size() + read > MAX_FILE_BYTES) error("package too large")
                    buffer.write(chunk, 0, read)
                }
                out.writeBytes(buffer.toByteArray())
            }
        }
    }

    fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    fun safePath(dir: File, relative: String): File? {
        val clean = relative.trim().removePrefix("/").removePrefix("./")
        if (clean.isEmpty()) return null
        val base = dir.canonicalFile
        val file = File(base, clean).canonicalFile
        if (!file.path.startsWith(base.path + File.separator)) return null
        return file.takeIf { it.isFile }
    }

    fun matches(pattern: String, url: String): Boolean {
        if (pattern == "<all_urls>") return url.startsWith("http://") || url.startsWith("https://")
        val scheme = url.substringBefore("://", "")
        val rest = url.substringAfter("://", "")
        val hostPath = rest.substringBefore("#").substringBefore("?")
        val slash = hostPath.indexOf('/')
        val host = if (slash >= 0) hostPath.substring(0, slash) else hostPath
        val path = if (slash >= 0) hostPath.substring(slash) else "/"
        val pScheme = pattern.substringBefore("://", "")
        val pRest = pattern.substringAfter("://", "")
        val pSlash = pRest.indexOf('/')
        val pHost = if (pSlash >= 0) pRest.substring(0, pSlash) else pRest
        val pPath = if (pSlash >= 0) pRest.substring(pSlash) else "/*"
        if (pScheme != "*" && !pScheme.equals(scheme, ignoreCase = true)) return false
        if (pHost != "*") {
            val hostRegex = Regex(
                "^" + Regex.escape(pHost).replace("\\*", ".*") + "$",
                RegexOption.IGNORE_CASE,
            )
            if (!hostRegex.matches(host)) return false
        }
        val pathRegex = Regex("^" + Regex.escape(pPath).replace("\\*", ".*") + "$")
        return pathRegex.matches(path)
    }

    private fun entryPath(dir: File, raw: String): String? {
        val value = raw.trim()
        if (value.isEmpty()) return null
        val file = value.substringBefore('?').substringBefore('#')
        return value.takeIf { safePath(dir, file) != null }
    }

    private fun existingFiles(dir: File, paths: List<String>): List<String> =
        paths.filter { safePath(dir, it) != null }

    private fun strings(obj: JSONObject, key: String): List<String> {
        val array: JSONArray = obj.optJSONArray(key) ?: return emptyList()
        val out = mutableListOf<String>()
        for (i in 0 until array.length()) {
            val value = array.optString(i).trim()
            if (value.isNotEmpty()) out.add(value)
        }
        return out
    }

    private val ID_PATTERN = Regex("[a-z0-9][a-z0-9._-]{1,63}")
}
