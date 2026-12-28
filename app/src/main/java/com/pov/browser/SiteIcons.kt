package com.pov.browser

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.mutableStateMapOf
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

/** The icons of sites, by host. Those of a profile that [keeps] them are saved in [folder]. */
class SiteIcons(private val activity: Activity, private val keeps: Boolean, private val folder: () -> File) {
    private val icons = mutableStateMapOf<String, Bitmap>()
    private val requested = mutableSetOf<String>()
    private val saved = Executors.newSingleThreadExecutor()

    /** Apart from [saved], so that a slow site does not hold up the saved icons. */
    private val fetcher = Executors.newFixedThreadPool(3)
    @Volatile private var disposed = false
    private var cacheVersionChecked = false

    fun iconFor(url: String): Bitmap? = siteHost(url)?.let { icons[it] }

    /** Loads the saved icon of a site; with [fetch] a missing one is asked from the site itself. */
    fun request(url: String, fetch: Boolean = true) {
        // Incognito keeps only icons the page itself provides; no network fetch, no disk cache.
        if (!keeps) return
        val host = siteHost(url) ?: return
        if (icons.containsKey(host) || !requested.add(host)) return
        val submitted = submit {
            ensureCache()
            val icon = runCatching { BitmapFactory.decodeFile(iconFile(host).path) }.getOrNull()
            if (icon == null && fetch) {
                runCatching { fetcher.execute { fetchIcon(host) } }
                return@submit
            }
            activity.runOnUiThread {
                if (disposed) return@runOnUiThread
                if (icon != null) icons[host] = icon else requested.remove(host)
            }
        }
        if (!submitted) requested.remove(host)
    }

    fun record(url: String?, icon: Bitmap) {
        val host = siteHost(url ?: return) ?: return
        if (icons[host] === icon) return
        icons[host] = icon
        if (keeps) submit { save(host, icon) }
    }

    private fun submit(task: () -> Unit): Boolean = runCatching {
        saved.execute(task)
    }.isSuccess

    private fun save(host: String, icon: Bitmap) {
        runCatching {
            ensureCache()
            val dir = folder()
            dir.mkdirs()
            FileOutputStream(iconFile(host)).use { out ->
                icon.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
        }
    }

    /** Older builds saved previous pages' icons under the wrong hosts: drop those files once. */
    private fun ensureCache() {
        if (cacheVersionChecked) return
        cacheVersionChecked = true
        runCatching {
            val dir = folder()
            dir.mkdirs()
            val marker = File(dir, CACHE_VERSION_FILE)
            val version = runCatching { marker.readText() }.getOrNull()
            if (version != CACHE_VERSION) {
                dir.listFiles()?.forEach { it.delete() }
                marker.writeText(CACHE_VERSION)
            }
        }
    }

    private fun fetchIcon(host: String) {
        val icon = runCatching {
            val bytes = loadBytes("https://$host/favicon.ico", MAX_ICON_BYTES) { mapOf("User-Agent" to "Mozilla/5.0") } ?: return
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            options.inJustDecodeBounds = false
            options.inSampleSize = (minOf(options.outWidth, options.outHeight) / ICON_PX).coerceAtLeast(1)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        }.getOrNull() ?: return
        activity.runOnUiThread {
            // The page itself may have given one in the meantime.
            if (disposed || icons.containsKey(host)) return@runOnUiThread
            icons[host] = icon
            submit { save(host, icon) }
        }
    }

    private fun iconFile(host: String): File =
        File(folder(), host.replace(Regex("[^a-z0-9.-]"), "_") + ".png")

    private fun siteHost(url: String): String? = runCatching { Uri.parse(url).host }
        .getOrNull()
        ?.lowercase()
        ?.removePrefix("www.")
        ?.takeIf { it.isNotEmpty() }

    fun clear() {
        icons.clear()
        requested.clear()
    }

    fun dispose() {
        disposed = true
        clear()
        saved.shutdownNow()
        fetcher.shutdownNow()
    }

    private companion object {
        const val MAX_ICON_BYTES = 256 shl 10
        const val ICON_PX = 64
        const val CACHE_VERSION = "2"
        const val CACHE_VERSION_FILE = ".cache-version"
    }
}
