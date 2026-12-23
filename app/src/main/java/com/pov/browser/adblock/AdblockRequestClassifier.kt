package com.pov.browser.adblock

import java.util.Locale

/** Approximates the request type and initiator, which WebView does not expose. */
object AdblockRequestClassifier {
    fun chooseSourceUrl(pageUrl: String?, referer: String?, requestUrl: String): String {
        // The referrer identifies the initiating frame, like Brave's request initiator.
        if (isHttpUrl(referer)) return referer!!
        if (isHttpUrl(pageUrl)) return pageUrl!!
        return ""
    }

    /** Returns one type, or comma-separated candidates when the request is ambiguous. */
    fun classify(
        url: String,
        accept: String? = null,
        secFetchDest: String? = null,
        method: String? = null,
        isLinkPing: Boolean = false,
    ): String {
        if (isLinkPing) return "ping"
        val dest = secFetchDest?.trim()?.lowercase(Locale.ROOT).orEmpty()
        when (dest) {
            "script", "worker", "sharedworker", "serviceworker" -> return "script"
            "style" -> return "stylesheet"
            "img", "image" -> return "image"
            "iframe", "frame", "document" -> return "subdocument"
            "font" -> return "font"
            "video", "audio", "track" -> return "media"
            "empty" -> return "xmlhttprequest"
            "object", "embed" -> return "object"
        }

        // A HEAD subresource request checks metadata without loading an HTML document.
        if (method.equals("HEAD", ignoreCase = true)) return "xmlhttprequest"

        val acceptLower = accept?.lowercase(Locale.ROOT).orEmpty()
        if (acceptLower.isNotEmpty()) {
            when {
                acceptLower.contains("text/css") -> return "stylesheet"
                acceptLower.contains("image/") -> return "image"
                acceptLower.contains("text/html") || acceptLower.contains("application/xhtml") ->
                    return "subdocument"
                acceptLower.contains("font/") ||
                    acceptLower.contains("application/font") ||
                    acceptLower.contains("application/vnd.ms-fontobject") ||
                    acceptLower.contains("application/x-font") -> return "font"
                acceptLower.contains("video/") || acceptLower.contains("audio/") -> return "media"
                acceptLower.contains("javascript") || acceptLower.contains("ecmascript") ->
                    return "script"
                acceptLower.contains("application/json") ||
                    acceptLower.contains("text/plain") ||
                    acceptLower.contains("application/xml") ||
                    acceptLower.contains("text/xml") -> return "xmlhttprequest"
            }
        }

        val extension = extensionOf(url)
        return when (extension) {
            "js", "mjs" -> "script"
            "css" -> "stylesheet"
            "png", "jpg", "jpeg", "gif", "webp", "svg", "ico", "bmp", "avif" -> "image"
            "woff", "woff2", "ttf", "otf", "eot" -> "font"
            "mp4", "webm", "mp3", "ogg", "wav", "m4a", "m4v", "mov", "ts" -> "media"
            "html", "htm" -> "subdocument"
            "json", "xml", "txt" -> "xmlhttprequest"
            // Script tags and fetch both send `Accept: */*`; only scripts are always GET.
            // A beacon looks the same as a fetch POST. Guessing "ping" would let EasyPrivacy's
            // `*$ping,third-party` block every cross-site POST, such as YouTube's video stream.
            else -> if (method.equals("POST", ignoreCase = true)) "xmlhttprequest" else "script,xmlhttprequest"
        }
    }

    private fun extensionOf(url: String): String {
        val withoutFragment = url.substringBefore('#')
        val withoutQuery = withoutFragment.substringBefore('?')
        val schemeEnd = withoutQuery.indexOf("://")
        val path = if (schemeEnd >= 0) {
            val slash = withoutQuery.indexOf('/', schemeEnd + 3)
            if (slash >= 0) withoutQuery.substring(slash) else ""
        } else {
            withoutQuery
        }
        val segment = path.substringAfterLast('/', "")
        val dot = segment.lastIndexOf('.')
        if (dot < 0 || dot == segment.lastIndex) return ""
        return segment.substring(dot + 1).lowercase(Locale.ROOT)
    }

    private fun isHttpUrl(url: String?): Boolean =
        url != null && (url.startsWith("http://") || url.startsWith("https://"))
}
