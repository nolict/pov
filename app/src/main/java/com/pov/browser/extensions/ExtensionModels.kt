package com.pov.browser.extensions

import java.net.URI
import java.security.MessageDigest

data class ExtensionContentScript(
    val matches: List<String>,
    val excludeMatches: List<String>,
    val js: List<String>,
    val css: List<String>,
    val runAt: String,
    val allFrames: Boolean,
)

data class InstalledExtension(
    val id: String,
    val name: String,
    val version: String,
    val description: String,
    val enabled: Boolean,
    val scripts: List<ExtensionContentScript>,
    val permissions: List<String>,
    val hasBackground: Boolean,
    val sourceUrl: String?,
    val installedAt: Long,
    val backgroundScripts: List<String> = emptyList(),
    val popupPath: String? = null,
    val optionsPath: String? = null,
    val sidePanelPath: String? = null,
) {
    val unsupportedPermissions: List<String>
        get() = permissions.filter { it !in SUPPORTED_PERMISSIONS }

    val hasContentScripts: Boolean
        get() = scripts.any { it.js.isNotEmpty() || it.css.isNotEmpty() }

    companion object {
        val SUPPORTED_PERMISSIONS = setOf(
            "storage",
            "activeTab",
            "contextMenus",
            "downloads",
            "tabs",
            "scripting",
            "alarms",
            "sidePanel",
            "clipboardWrite",
            "clipboardRead",
            "commands",
            "declarativeNetRequest",
            "declarativeNetRequestWithHostAccess",
        )
    }
}

/** Chrome match patterns, CRX framing and Chrome Web Store ids, kept free of Android types. */
internal object ExtensionPatterns {
    private val ID_PATTERN = Regex("[a-p]{32}")
    private val MESSAGE_PATTERN = Regex("^__MSG_(.+?)__$")

    fun matches(pattern: String, rawUrl: String): Boolean {
        val schemeEnd = pattern.indexOf("://")
        if (schemeEnd <= 0) return false
        val scheme = pattern.substring(0, schemeEnd)
        val rest = pattern.substring(schemeEnd + 3)
        val hostEnd = rest.indexOf('/')
        val host = if (hostEnd < 0) rest else rest.substring(0, hostEnd)
        val path = if (hostEnd < 0) "/*" else rest.substring(hostEnd)
        if (host.isEmpty()) return false
        val url = rawUrl.substringBefore('#')
        val schemePart = when (scheme) {
            "*" -> "https?"
            else -> regexLiteral(scheme)
        }
        val hostPart = when {
            host == "*" -> "[^/]+"
            host.startsWith("*.") -> "([^/]+\\.)?" + regexLiteral(host.removePrefix("*."))
            else -> regexLiteral(host)
        }
        val wildcard = '*' in path
        val pathPart = glob(path) + if (wildcard) "" else "(\\?.*)?"
        val regex = Regex("^$schemePart://$hostPart(:\\d+)?$pathPart$", RegexOption.IGNORE_CASE)
        return regex.matches(url)
    }

    fun matchesAny(patterns: List<String>, url: String): Boolean = patterns.any { matches(it, url) }

    fun matchesScript(script: ExtensionContentScript, url: String): Boolean =
        matchesAny(script.matches, url) && !matchesAny(script.excludeMatches, url)

    fun messageKey(value: String): String? =
        MESSAGE_PATTERN.matchEntire(value)?.groupValues?.getOrNull(1)

    /** The 32-character extension id in a Chrome Web Store link or a bare id. */
    fun cwsId(input: String): String? {
        val trimmed = input.trim()
        if (ID_PATTERN.matches(trimmed)) return trimmed
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        val host = uri.host?.lowercase() ?: return null
        if (host != "chromewebstore.google.com" && host != "chrome.google.com") return null
        uri.path.orEmpty().split('/').firstOrNull { ID_PATTERN.matches(it) }?.let { return it }
        uri.rawQuery.orEmpty().split('&').forEach { part ->
            val value = part.substringAfter('=', "")
            if (ID_PATTERN.matches(value)) return value
        }
        return null
    }

    /** A Chrome-style id (letters a-p) derived from the package so reinstalling replaces the same row. */
    fun generateId(seed: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(seed)
        val out = StringBuilder(32)
        for (i in 0 until 16) {
            val byte = digest[i].toInt() and 0xff
            out.append(('a'.code + (byte shr 4)).toChar())
            out.append(('a'.code + (byte and 0x0f)).toChar())
        }
        return out.toString()
    }

    private fun regexLiteral(text: String): String = buildString {
        for (ch in text) {
            if (ch in "\\.^$|?*+()[]{}") append('\\')
            append(ch)
        }
    }

    private fun glob(pattern: String): String = buildString {
        for (ch in pattern) {
            when (ch) {
                '*' -> append(".*")
                '?' -> append('.')
                else -> {
                    if (ch in "\\.^$|+()[]{}") append('\\')
                    append(ch)
                }
            }
        }
    }
}

internal object Crx {
    const val MAX_PACKAGE_BYTES = 32 * 1024 * 1024

    /** Returns the ZIP inside a CRX2/CRX3 package, or the input itself when it is already a ZIP. */
    fun toZip(bytes: ByteArray): ByteArray {
        if (bytes.size >= 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) {
            return bytes
        }
        require(bytes.size >= 12 && String(bytes, 0, 4, Charsets.US_ASCII) == "Cr24") {
            "Not a CRX or ZIP file"
        }
        val version = readUInt32(bytes, 4)
        val start = when (version) {
            3L -> 12L + readUInt32(bytes, 8)
            2L -> 16L + readUInt32(bytes, 8) + readUInt32(bytes, 12)
            else -> throw IllegalArgumentException("Unsupported CRX version $version")
        }
        require(start >= 0 && start < bytes.size) { "Broken CRX header" }
        return bytes.copyOfRange(start.toInt(), bytes.size)
    }

    private fun readUInt32(bytes: ByteArray, offset: Int): Long {
        require(offset + 4 <= bytes.size) { "Broken CRX header" }
        return (bytes[offset].toLong() and 0xff) or
            ((bytes[offset + 1].toLong() and 0xff) shl 8) or
            ((bytes[offset + 2].toLong() and 0xff) shl 16) or
            ((bytes[offset + 3].toLong() and 0xff) shl 24)
    }
}
