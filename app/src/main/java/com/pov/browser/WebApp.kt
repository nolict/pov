package com.pov.browser

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Icon
import android.net.Uri
import java.net.URI
import java.util.concurrent.CompletableFuture
import org.json.JSONObject

/** A site that runs in a window of its own. Everything about it is in its home screen icon; Pov keeps no list. */
data class WebApp(val profileId: String, val name: String, val startUrl: String, val scope: String) {
    val shortcutId get() = shortcutId(profileId, startUrl)

    fun contains(url: String): Boolean = inScope(url, scope)

    fun intent(context: Context): Intent = Intent(Intent.ACTION_VIEW)
        .setComponent(ComponentName(context, WebAppActivity::class.java))
        // Android gives every address its own window and finds it again by this.
        .setData(Uri.fromParts("pov-app", shortcutId, null))
        .putExtra(EXTRA_PROFILE, profileId)
        .putExtra(EXTRA_NAME, name)
        .putExtra(EXTRA_START, startUrl)
        .putExtra(EXTRA_SCOPE, scope)

    companion object {
        private const val EXTRA_PROFILE = "profile"
        private const val EXTRA_NAME = "name"
        private const val EXTRA_START = "start"
        private const val EXTRA_SCOPE = "scope"

        fun of(intent: Intent): WebApp? = WebApp(
            profileId = intent.getStringExtra(EXTRA_PROFILE) ?: return null,
            name = intent.getStringExtra(EXTRA_NAME).orEmpty(),
            startUrl = intent.getStringExtra(EXTRA_START) ?: return null,
            scope = intent.getStringExtra(EXTRA_SCOPE) ?: return null,
        )

        fun shortcutId(profileId: String, url: String) = "${shortcutPrefix(profileId)}$url"

        fun shortcutPrefix(profileId: String) = "app:$profileId:"
    }
}

/** What the user asked to put on the home screen; [offer] is loaded only then, never while browsing. */
class InstallRequest(val pageUrl: String, val offer: CompletableFuture<InstallOffer>)

/** [scope] is null when the site is no app; its icon then opens a tab in Pov. */
class InstallOffer(val name: String, val startUrl: String, val scope: String?, val icon: Bitmap?, val maskable: Boolean)

internal class ManifestIcon(val url: String, val size: Int, val maskable: Boolean)

private fun origin(url: String): String? = runCatching {
    val uri = URI(url)
    val port = uri.port.takeIf { it != -1 && it != 443 }
    uri.host?.takeIf { uri.scheme == "https" }?.lowercase()?.let { if (port == null) it else "$it:$port" }
}.getOrNull()

private fun path(url: String): String = runCatching { URI(url).rawPath }.getOrNull().orEmpty().ifEmpty { "/" }

internal fun inScope(url: String, scope: String): Boolean {
    val home = origin(scope) ?: return false
    // Addresses may hold characters that Java's parser refuses; only the part before the query matters.
    val address = url.substringBefore('#').substringBefore('?')
    return origin(address) == home && path(address).startsWith(path(scope))
}

private fun resolve(base: String, relative: String?): String? =
    relative?.takeIf { it.isNotBlank() }?.let { runCatching { URI(base).resolve(it.trim()).toString() }.getOrNull() }

/** The start address and scope; what a manifest says about other sites does not count. */
internal fun appAddresses(pageUrl: String, manifestUrl: String, start: String?, scope: String?): Pair<String, String> {
    val startUrl = resolve(manifestUrl, start)?.takeIf { origin(it) != null && origin(it) == origin(pageUrl) } ?: pageUrl
    val wanted = resolve(manifestUrl, scope)?.takeIf { inScope(startUrl, it) }
    // By default the folder of the start address.
    return startUrl to (wanted ?: "https://${origin(startUrl)}${path(startUrl.substringBefore('#').substringBefore('?')).substringBeforeLast('/')}/")
}

/** The smallest icon that is sharp enough, or else the largest; one made for Android's shapes comes first. */
internal fun bestIcon(icons: List<ManifestIcon>): ManifestIcon? {
    val (sharp, small) = icons.partition { it.size >= ICON_PX }
    return sharp.minWithOrNull(compareBy({ !it.maskable }, { it.size })) ?: small.maxByOrNull { it.size }
}

private const val ICON_PX = 192
private const val MAX_MANIFEST_BYTES = 1 shl 20

/** Asks the page itself, as it may have added its manifest with a script. */
internal const val FIND_MANIFEST_JS = """
    (function () {
      function link(rel) { var el = document.querySelector('link[rel~="' + rel + '"]'); return el ? el.href : ''; }
      return { manifest: link('manifest'), icon: link('apple-touch-icon') || link('apple-touch-icon-precomposed') };
    })()
"""

/** Reads the manifest and one icon over the network. [found] is what [FIND_MANIFEST_JS] returned. */
internal fun loadInstallOffer(
    pageUrl: String,
    title: String,
    found: String?,
    fallbackIcon: Bitmap?,
    headers: (String) -> Map<String, String>,
): InstallOffer {
    val links = runCatching { JSONObject(found.orEmpty()) }.getOrDefault(JSONObject())
    val manifestUrl = links.optString("manifest")
    val manifest = runCatching { loadBytes(manifestUrl, MAX_MANIFEST_BYTES, headers)?.let { JSONObject(String(it)) } }.getOrNull()
    val (startUrl, scope) = appAddresses(
        pageUrl,
        manifestUrl.ifEmpty { pageUrl },
        manifest?.optString("start_url"),
        manifest?.optString("scope"),
    )
    val isApp = manifest?.optString("display") in setOf("standalone", "fullscreen", "minimal-ui")
    val best = manifest?.let { bestIcon(iconsOf(it, manifestUrl)) }
    val picture = best?.let { runCatching { loadHeldImage(it.url, headers)?.preview }.getOrNull() }
    val touchIcon = links.optString("icon").takeIf { picture == null && it.isNotEmpty() }
        ?.let { runCatching { loadHeldImage(it, headers)?.preview }.getOrNull() }
    return InstallOffer(
        name = manifest?.run { optString("short_name").ifBlank { optString("name") } }?.trim().orEmpty().ifEmpty { title }.take(60),
        startUrl = if (isApp) startUrl else pageUrl,
        scope = scope.takeIf { isApp },
        icon = picture ?: touchIcon ?: fallbackIcon,
        maskable = picture != null && best.maskable,
    )
}

private fun iconsOf(manifest: JSONObject, manifestUrl: String): List<ManifestIcon> {
    val array = manifest.optJSONArray("icons") ?: return emptyList()
    return (0 until array.length()).mapNotNull { index ->
        val icon = array.optJSONObject(index) ?: return@mapNotNull null
        val url = resolve(manifestUrl, icon.optString("src")) ?: return@mapNotNull null
        // Android cannot read SVG, and a one-color icon is only for notifications.
        if (icon.optString("type").contains("svg") || url.substringBefore('?').endsWith(".svg")) return@mapNotNull null
        val purposes = icon.optString("purpose").ifBlank { "any" }.split(' ')
        if ("any" !in purposes && "maskable" !in purposes) return@mapNotNull null
        val size = icon.optString("sizes").split(' ').maxOfOrNull { it.lowercase().substringBefore('x').toIntOrNull() ?: 0 } ?: 0
        ManifestIcon(url, size, "maskable" in purposes)
    }
}

/** The launcher shows the middle two thirds in a shape of its own. */
private fun launcherIcon(offer: InstallOffer, name: String, size: Int): Icon {
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val picture = offer.icon
    if (picture == null) {
        canvas.drawColor(Color.rgb(0x1F, 0x4E, 0x9E))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = size * 0.36f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(name.trim().take(1).uppercase(), size / 2f, size / 2f - (paint.ascent() + paint.descent()) / 2, paint)
        return Icon.createWithAdaptiveBitmap(bitmap)
    }
    // A picture that fills its square goes on in its own color, one with a clear edge stands on white.
    val edge = picture.getPixel(picture.width / 2, 0)
    canvas.drawColor(if (Color.alpha(edge) == 255) edge else Color.WHITE)
    val inset = if (offer.maskable) size / 6f else size * 0.26f
    canvas.drawBitmap(picture, null, RectF(inset, inset, size - inset, size - inset), Paint(Paint.FILTER_BITMAP_FLAG))
    return Icon.createWithAdaptiveBitmap(bitmap)
}

/** The home screen icon for [offer], under the name the user chose. */
internal fun installShortcut(context: Context, profileId: String, offer: InstallOffer, name: String, iconSize: Int): ShortcutInfo {
    val intent = if (offer.scope != null) {
        WebApp(profileId, name, offer.startUrl, offer.scope).intent(context)
    } else {
        Intent(Intent.ACTION_VIEW, Uri.parse(offer.startUrl)).setComponent(ComponentName(context, MainActivity::class.java))
    }
    return ShortcutInfo.Builder(context, WebApp.shortcutId(profileId, offer.startUrl))
        .setShortLabel(name)
        .setIcon(launcherIcon(offer, name, iconSize))
        .setIntent(intent)
        .build()
}
