package com.pov.browser.external

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.net.URISyntaxException

data class InstalledApp(val packageName: String, val label: String)

/** A link from a page that another app would open. [app] is null when several could. */
data class ExternalLink(val intent: Intent, val app: InstalledApp?, val allowed: Boolean)

/** Apps the user lets web pages open, and the lookup of which app a link belongs to. */
class ExternalApps(private val context: Context) {
    private val packages: PackageManager = context.packageManager
    private val prefs = context.getSharedPreferences("pov_external_apps", Context.MODE_PRIVATE)

    var allowed by mutableStateOf(prefs.getStringSet("allowed", null)?.toSet().orEmpty())
        private set

    fun allow(packageName: String) = save(allowed + packageName)

    fun disallow(packageName: String) = save(allowed - packageName)

    private fun save(value: Set<String>) {
        allowed = value
        prefs.edit().putStringSet("allowed", value).apply()
    }

    fun describe(packageName: String): InstalledApp {
        val label = try {
            packages.getApplicationInfo(packageName, 0).loadLabel(packages).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            packageName
        }
        return InstalledApp(packageName, label)
    }

    /** Every app with a launcher icon. Slow; call off the main thread. */
    fun installed(): List<InstalledApp> =
        packages.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { InstalledApp(it.activityInfo.packageName, it.loadLabel(packages).toString()) }
            .filter { it.packageName != context.packageName }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }

    /** Finds the app behind `intent:`, `market:`, `tel:` and similar links, or null when there is none. */
    fun resolve(url: String): ExternalLink? {
        val intent = parse(url) ?: return null
        val named = intent.`package`
        val candidates = handlers(intent)
        // The named app may be missing or disabled while an allowed app opens the same link.
        val allowedApp = if (named != null && candidates.isNotEmpty()) named.takeIf { it in allowed } else allowedFor(intent)
        val target = allowedApp ?: candidates.singleOrNull()
        return when {
            target != null -> ExternalLink(intent.setPackage(target), describe(target), target == allowedApp)
            candidates.isEmpty() -> null
            else -> ExternalLink(intent, null, false)
        }
    }

    /** The intent for an ordinary web link that an allowed app claims, such as a YouTube video. */
    fun resolveWeb(url: String): Intent? {
        val intent = viewIntent(Uri.parse(url))
        return allowedFor(intent)?.let(intent::setPackage)
    }

    /**
     * Asks each allowed app by name: since Android 12 a general query for a web address leaves out
     * apps that are not verified for that site.
     */
    private fun allowedFor(intent: Intent): String? = allowed.firstOrNull { app ->
        // A browser claims every address; allowing one must not send it all of them.
        handlers(Intent(intent).setPackage(app)).isNotEmpty() &&
            handlers(viewIntent(Uri.parse(UNCLAIMED_URL)).setPackage(app)).isEmpty()
    }

    private fun handlers(intent: Intent): List<String> =
        packages.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
            .map { it.activityInfo.packageName }
            .filter { it != context.packageName }
            .distinct()

    private fun viewIntent(data: Uri): Intent = Intent(Intent.ACTION_VIEW, data)
        .addCategory(Intent.CATEGORY_BROWSABLE)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Builds an intent that can only do what a tapped link may do; a page controls every part of [url]. */
    private fun parse(url: String): Intent? {
        val parsed = try {
            Intent.parseUri(url, if (url.startsWith("intent:", ignoreCase = true)) Intent.URI_INTENT_SCHEME else 0)
        } catch (_: URISyntaxException) {
            return null
        }
        val data = parsed.data ?: return null
        val scheme = data.scheme?.lowercase()
        if (scheme == null || scheme in FORBIDDEN_DATA) return null
        // Copy only the parts a link needs: no component, selector, extras or permission grants.
        val intent = if (scheme == "tel") {
            Intent(Intent.ACTION_DIAL, data).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            viewIntent(data)
        }
        return intent.setPackage(parsed.`package`)
    }

    private companion object {
        const val UNCLAIMED_URL = "https://unclaimed.invalid/"
        val FORBIDDEN_DATA = setOf("file", "content", "javascript", "data", "about", "blob")
    }
}
