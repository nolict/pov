package com.pov.browser.download

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Copies a finished file into the public Download folder. */
class DownloadPublisher(private val context: Context) {
    fun publish(source: File, name: String, mimeType: String?): Uri? {
        val type = mimeFor(name, mimeType)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            publishToMediaStore(source, name, type)
        } else {
            publishToFolder(source, name, type)
        }
    }

    /** The extension wins: MediaStore renames files whose type does not match it. */
    private fun mimeFor(name: String, mimeType: String?): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
            ?: mimeType?.substringBefore(';')?.trim()?.takeIf { it.contains('/') }
            ?: "application/octet-stream"

    private fun publishToMediaStore(source: File, name: String, type: String): Uri {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) throw IOException("MediaStore.Downloads needs API 29")
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, type)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Cannot create the file")
        try {
            val out = resolver.openOutputStream(uri) ?: throw IOException("Cannot open the file")
            out.use { target -> source.inputStream().use { it.copyTo(target, COPY_BUFFER) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            return uri
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw if (e is IOException) e else IOException(e)
        }
    }

    @Suppress("DEPRECATION")
    private fun publishToFolder(source: File, name: String, type: String): Uri? {
        val folder = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        folder.mkdirs()
        val base = name.substringBeforeLast('.')
        val extension = name.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
        val target = generateSequence(0) { it + 1 }
            .map { File(folder, if (it == 0) name else "$base ($it)$extension") }
            .first { it.createNewFile() }
        try {
            source.inputStream().use { input -> target.outputStream().use { input.copyTo(it, COPY_BUFFER) } }
        } catch (e: IOException) {
            target.delete()
            throw e
        }
        // Scanning gives a content URI other apps may open.
        var uri: Uri? = null
        val scanned = CountDownLatch(1)
        MediaScannerConnection.scanFile(context, arrayOf(target.path), arrayOf(type)) { _, result ->
            uri = result
            scanned.countDown()
        }
        scanned.await(10, TimeUnit.SECONDS)
        return uri
    }

    private companion object {
        const val COPY_BUFFER = 256 * 1024
    }
}
