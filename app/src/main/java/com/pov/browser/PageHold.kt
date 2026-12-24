package com.pov.browser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.util.Base64
import java.util.concurrent.CompletableFuture

/** What the user holds on a page: a link, an image, or an image inside a link. */
class PageHold(
    val tabId: Long,
    val pageUrl: String?,
    val linkUrl: String?,
    val linkText: String,
    val imageUrl: String?,
    /** Loads once, for the picture in the sheet as well as for copying and sharing; null when it fails. */
    val image: CompletableFuture<HeldImage?>?,
)

class HeldImage(val mimeType: String, val bytes: ByteArray, val preview: Bitmap?)

class LinkInfo(val mimeType: String?, val disposition: String?, val size: Long)

private const val MAX_IMAGE_BYTES = 32 shl 20
private const val MAX_REDIRECTS = 5
private const val PREVIEW_PX = 256

/** A link that means something outside its page. */
internal fun holdableLink(url: String?): String? {
    val scheme = url.orEmpty().trim().substringBefore(':', "").lowercase()
    return url?.trim()?.takeIf { scheme.isNotEmpty() && scheme !in setOf("javascript", "data", "blob", "about") }
}

internal fun holdableImage(url: String?): String? = url?.takeIf {
    it.startsWith("https://") || it.startsWith("http://") || it.startsWith("data:image/", ignoreCase = true)
}

/** The type and content of a `data:` image. */
internal fun decodeDataImage(url: String): Pair<String, ByteArray>? {
    val comma = url.indexOf(',')
    if (comma < 0) return null
    val header = url.substring(0, comma).lowercase()
    val mimeType = header.removePrefix("data:").substringBefore(';')
    if (!mimeType.startsWith("image/")) return null
    return runCatching {
        // The decoder is meant for forms, where a plus is a space.
        val body = URLDecoder.decode(url.substring(comma + 1).replace("+", "%2B"), "UTF-8")
        mimeType to if (header.endsWith(";base64")) Base64.getMimeDecoder().decode(body) else body.toByteArray()
    }.getOrNull()
}

/** Where a tab opened from [opener] goes: beside it, after the ones it opened before. */
internal fun childIndex(ids: List<Long>, openers: Map<Long, Long>, opener: Long): Int {
    val at = ids.indexOf(opener)
    if (at < 0) return ids.size
    var index = at + 1
    while (index < ids.size && openers[ids[index]] == opener) index++
    return index
}

/** Follows redirects itself, because [headers] such as cookies differ per address. */
private fun <T> request(url: String, method: String, headers: (String) -> Map<String, String>, read: (HttpURLConnection) -> T?): T? {
    var target = url
    repeat(MAX_REDIRECTS) {
        if (!target.startsWith("https://")) return null
        val connection = URL(target).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 5_000
            connection.readTimeout = 10_000
            connection.instanceFollowRedirects = false
            headers(target).forEach(connection::setRequestProperty)
            val code = connection.responseCode
            if (code !in 300..399) return if (code in 200..299) read(connection) else null
            target = URL(URL(target), connection.getHeaderField("Location") ?: return null).toString()
        } finally {
            connection.disconnect()
        }
    }
    return null
}

/** Null when there is more than [limit]. */
private fun HttpURLConnection.readLimited(limit: Int): ByteArray? {
    val out = ByteArrayOutputStream()
    inputStream.use { input ->
        val buffer = ByteArray(16 shl 10)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) return out.toByteArray()
            if (out.size() + read > limit) return null
            out.write(buffer, 0, read)
        }
    }
}

internal fun loadBytes(url: String, limit: Int, headers: (String) -> Map<String, String>): ByteArray? =
    request(url, "GET", headers) { it.readLimited(limit) }

internal fun loadHeldImage(url: String, headers: (String) -> Map<String, String>): HeldImage? {
    val (type, bytes) = if (url.startsWith("data:", ignoreCase = true)) {
        decodeDataImage(url)
    } else {
        request(url, "GET", headers) { connection ->
            val bytes = connection.readLimited(MAX_IMAGE_BYTES) ?: return@request null
            connection.contentType.orEmpty().substringBefore(';').trim().lowercase() to bytes
        }
    } ?: return null
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    // Servers get the type wrong more often than the content. SVG is an image Android cannot read.
    val mimeType = options.outMimeType ?: type.takeIf { it.startsWith("image/") } ?: return null
    options.inJustDecodeBounds = false
    options.inSampleSize = (minOf(options.outWidth, options.outHeight) / PREVIEW_PX).coerceAtLeast(1)
    return HeldImage(mimeType, bytes, BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options))
}

internal fun describeLink(url: String, headers: (String) -> Map<String, String>): LinkInfo? =
    request(url, "HEAD", { headers(it) + ("Accept-Encoding" to "identity") }) {
        LinkInfo(it.contentType?.substringBefore(';')?.trim(), it.getHeaderField("Content-Disposition"), it.contentLengthLong)
    }

/** Copied and shared images, which other apps read from here. */
object SharedImages {
    fun clear(context: Context) {
        root(context).deleteRecursively()
    }

    fun clearIncognito(context: Context) {
        folder(context, incognito = true).deleteRecursively()
    }

    /** Replaces the image from before. */
    fun save(context: Context, image: HeldImage, incognito: Boolean): Uri {
        val folder = folder(context, incognito)
        folder.deleteRecursively()
        folder.mkdirs()
        val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(image.mimeType) ?: "img"
        val file = File(folder, "${System.currentTimeMillis()}.$extension")
        file.writeBytes(image.bytes)
        return FileProvider.getUriForFile(context, "${context.packageName}.images", file)
    }

    private fun root(context: Context) = File(context.cacheDir, "images")

    private fun folder(context: Context, incognito: Boolean) = File(root(context), if (incognito) "incognito" else "normal")
}
