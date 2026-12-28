package com.pov.browser

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import org.json.JSONObject

data class AppUpdate(
    /** Version without the leading v, e.g. "0.1.2". */
    val version: String,
    val downloadUrl: String,
    val fileName: String,
) {
    val tag: String get() = "v$version"
}

internal const val UPDATE_APK_MIME = "application/vnd.android.package-archive"
private const val UPDATE_ENDPOINT = "https://api.github.com/repos/nolict/pov/releases/latest"
private const val UPDATE_PREVIEW_KEY = "update_preview"
private const val UPDATE_TIMEOUT_MS = 10_000

/** Latest stable release from GitHub, fetched once per process. */
class AppUpdates private constructor(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("pov_settings", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var checked = false

    var preview by mutableStateOf(prefs.getBoolean(UPDATE_PREVIEW_KEY, false))
        private set
    var release by mutableStateOf<AppUpdate?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set

    /** Temporary switch under Settings > About, to see the banner before a newer release exists. */
    fun enablePreview(enabled: Boolean) {
        preview = enabled
        prefs.edit().putBoolean(UPDATE_PREVIEW_KEY, enabled).apply()
        if (enabled && !loading) refresh()
    }

    fun check() {
        if (checked || loading) return
        refresh()
    }

    fun refresh() {
        if (loading) return
        loading = true
        failed = false
        worker.execute {
            val latest = runCatching { fetchLatestRelease() }.getOrNull()
            main.post {
                loading = false
                failed = latest == null
                if (latest != null) {
                    release = latest
                    checked = true
                }
            }
        }
    }

    companion object {
        @Volatile
        private var instance: AppUpdates? = null

        fun get(context: Context): AppUpdates = instance ?: synchronized(this) {
            instance ?: AppUpdates(context).also { instance = it }
        }
    }
}

private fun fetchLatestRelease(): AppUpdate? {
    val connection = URL(UPDATE_ENDPOINT).openConnection() as HttpURLConnection
    return try {
        connection.connectTimeout = UPDATE_TIMEOUT_MS
        connection.readTimeout = UPDATE_TIMEOUT_MS
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("User-Agent", "PovBrowser")
        if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
        val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        parseRelease(body)
    } finally {
        connection.disconnect()
    }
}

/** `/releases/latest` already skips pre-releases; the flags and asset checks guard against surprises. */
internal fun parseRelease(json: String): AppUpdate? {
    val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
    if (root.optBoolean("draft", false) || root.optBoolean("prerelease", false)) return null
    val tag = root.optString("tag_name").trim()
    if (tag.isEmpty()) return null
    val assets = root.optJSONArray("assets") ?: return null
    var fallback: String? = null
    var apk: String? = null
    for (i in 0 until assets.length()) {
        val asset = assets.optJSONObject(i) ?: continue
        val name = asset.optString("name")
        val url = asset.optString("browser_download_url")
        if (!url.startsWith("https://")) continue
        if (name.equals("app-release.apk", ignoreCase = true)) {
            apk = url
            break
        }
        if (fallback == null && name.endsWith(".apk", ignoreCase = true)) fallback = url
    }
    val downloadUrl = apk ?: fallback ?: return null
    val version = tag.removePrefix("v")
    return AppUpdate(version, downloadUrl, sanitizeFileName("pov-browser-$tag.apk"))
}

/** Compares major.minor.patch as numbers; suffixes such as nightly or build metadata do not count. */
internal fun isNewerVersion(latest: String, current: String): Boolean {
    val remote = versionNumbers(latest)
    val local = versionNumbers(current)
    for (index in 0 until 3) {
        val a = remote.getOrElse(index) { 0 }
        val b = local.getOrElse(index) { 0 }
        if (a != b) return a > b
    }
    return false
}

private fun versionNumbers(value: String): List<Int> =
    value.trim().removePrefix("v").substringBefore('-').split('.').map { part ->
        part.takeWhile(Char::isDigit).toIntOrNull() ?: 0
    }
