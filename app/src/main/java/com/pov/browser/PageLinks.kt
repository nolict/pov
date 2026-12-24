package com.pov.browser

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.view.textclassifier.TextClassifier

private val WEB_LINK = Regex("""https?://[^\s<>"]+""", RegexOption.IGNORE_CASE)

/** The link in [text], also when words surround it. [resolve] turns "example.com" into an address. */
internal fun linkIn(text: String, resolve: (String) -> String): String? {
    WEB_LINK.find(text)?.let { return it.value.trimEnd('.', ',', ';', ')', ']', '\'') }
    val word = text.trim()
    if (word.isEmpty() || word.any { it.isWhitespace() }) return null
    return resolve(word).takeIf { SearchEngine.queryOf(it) == null }
}

/** Copies, shares and offers links. The content of the clipboard is read only when the user asks for it. */
class PageLinks(private val context: Context) {
    private val clipboard = context.getSystemService(ClipboardManager::class.java)
    private var copiedUrl: String? = null
    private var copiedAt = 0L

    fun copy(url: String) {
        clipboard.setPrimaryClip(ClipData.newPlainText(url, url))
        copiedUrl = url
        copiedAt = clipboard.primaryClipDescription?.timestamp ?: 0L
    }

    fun copyText(text: String) = clipboard.setPrimaryClip(ClipData.newPlainText(null, text))

    // Not ClipData.newUri: that also marks the image as a link, which the address bar would then offer.
    fun copyImage(image: Uri, mimeType: String) =
        clipboard.setPrimaryClip(ClipData(null, arrayOf(mimeType), ClipData.Item(image)))

    fun shareImage(image: Uri, mimeType: String) {
        val send = Intent(Intent.ACTION_SEND)
            .setType(mimeType)
            .putExtra(Intent.EXTRA_STREAM, image)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData(null, arrayOf(mimeType), ClipData.Item(image))
        context.startActivity(Intent.createChooser(send, null))
    }

    fun share(url: String, title: String) {
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, url)
            .putExtra(Intent.EXTRA_SUBJECT, title)
            .putExtra(Intent.EXTRA_TITLE, title)
        context.startActivity(Intent.createChooser(send, null))
    }

    /** Whether the clipboard holds a link, except the one just copied from [currentUrl]. */
    fun offersLink(currentUrl: String): Boolean {
        val clip = clipboard.primaryClipDescription ?: return false
        if (currentUrl == copiedUrl && clip.timestamp == copiedAt) return false
        if (clip.hasMimeType(ClipDescription.MIMETYPE_TEXT_URILIST)) return true
        if (!clip.hasMimeType("text/*")) return false
        // Reading shows a system message since Android 12, but the system tells what kind of text it is.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return clip.classificationStatus == ClipDescription.CLASSIFICATION_COMPLETE &&
                clip.getConfidenceScore(TextClassifier.TYPE_URL) > 0.5f
        }
        return linkIn(read()) { SearchEngine.GOOGLE.searchUrl(it) } != null
    }

    fun read(): String {
        val item = clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0) ?: return ""
        return (item.text ?: item.uri?.toString() ?: "").toString()
    }
}
