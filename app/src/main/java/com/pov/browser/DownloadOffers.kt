package com.pov.browser

import android.app.Activity
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import android.webkit.WebView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pov.browser.download.DownloadNotifications
import com.pov.browser.download.DownloadRecord
import com.pov.browser.download.DownloadState
import com.pov.browser.download.Downloads
import com.pov.browser.download.HttpRules
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Downloads the user still has to confirm, and what can be done with the finished ones. */
class DownloadOffers(private val activity: Activity, private val profileId: String, private val downloads: Downloads) {
    var offered by mutableStateOf<PendingDownload?>(null)
        private set

    /** The file the page is handing over. */
    @Volatile internal var pageFile: PageFile? = null
        private set

    /** The unfinished download whose page was opened for a new link. */
    var renewingId: Long? = null
    private var disposed = false

    /** One at a time: another offer has to wait for the answer to the first. */
    fun offer(download: PendingDownload) {
        if (!disposed && offered == null) offered = download
    }

    fun renewed(): DownloadRecord? =
        downloads.items.firstOrNull { it.id == renewingId && !it.isActive && it.state != DownloadState.COMPLETED }

    /** Only the page can read it, so it is copied before the user is asked; the page may be gone by then. */
    fun takePageFile(view: WebView, url: String) {
        if (offered != null) return
        pageFile?.file?.delete()
        val page = PageFile(downloads.newPageFile())
        pageFile = page
        view.evaluateJavascript(sendPageFileJs(page.token, url), null)
    }

    internal fun onPageFile(page: PageFile, pageUrl: String?, name: String, mimeType: String, complete: Boolean) {
        if (pageFile !== page) return
        pageFile = null
        // An empty file was never written.
        val exists = complete && runCatching { page.file.createNewFile() }.isSuccess
        if (!exists || disposed || offered != null) {
            page.file.delete()
            if (!complete && !disposed) activity.toast(R.string.download_unsupported)
            return
        }
        offered = PendingDownload(
            url = "blob:",
            pageUrl = pageUrl,
            fileName = if (name.isBlank()) fileNameOf("", null, mimeType) else sanitizeFileName(name),
            mimeType = mimeType.ifBlank { null },
            userAgent = null,
            size = page.file.length(),
            continues = null,
            file = page.file,
        )
    }

    /** A file an extension made. The user confirms it like any other. */
    suspend fun offerBytes(name: String, bytes: ByteArray, mimeType: String, pageUrl: String?): Boolean {
        if (offered != null) return false
        val file = downloads.newPageFile()
        val written = withContext(Dispatchers.IO) { runCatching { file.writeBytes(bytes) }.isSuccess }
        if (!written || disposed || offered != null) {
            file.delete()
            return false
        }
        offered = PendingDownload(
            url = "blob:",
            pageUrl = pageUrl,
            fileName = if (name.isBlank()) fileNameOf("", null, mimeType) else sanitizeFileName(name),
            mimeType = mimeType.substringBefore(';').ifBlank { null },
            userAgent = null,
            size = file.length(),
            continues = null,
            file = file,
        )
        return true
    }

    fun start(pending: PendingDownload, name: String) {
        offered = null
        val fileName = sanitizeFileName(name)
        if (pending.file != null) {
            downloads.addFile(profileId, pending.pageUrl, fileName, pending.mimeType, pending.file)
        } else {
            downloads.add(profileId, pending.url, pending.pageUrl, fileName, pending.mimeType, pending.userAgent)
        }
        activity.toast(activity.getString(R.string.download_started, fileName))
    }

    fun continueOld(old: DownloadRecord, pending: PendingDownload) {
        offered = null
        renewingId = null
        downloads.replaceLink(old.id, profileId, pending.url, pending.userAgent)
        activity.toast(activity.getString(R.string.download_started, old.fileName))
    }

    fun dismiss() {
        offered?.file?.delete()
        offered = null
    }

    fun onStorageDenied() {
        dismiss()
        activity.toast(R.string.download_storage_denied)
    }

    fun open(record: DownloadRecord) {
        val uri = record.contentUri?.let(Uri::parse)
        val exists = uri != null && runCatching {
            activity.contentResolver.openFileDescriptor(uri, "r")?.close()
        }.isSuccess
        if (uri == null || !exists) {
            activity.toast(R.string.download_file_missing)
            return
        }
        try {
            activity.startActivity(DownloadNotifications.viewIntent(activity, uri, record.mimeType))
        } catch (_: ActivityNotFoundException) {
            activity.toast(R.string.download_open_failed)
        }
    }

    /** Files from the system downloader, which Pov used before it had its own. Asks the system, so not for the main thread. */
    fun listSystem(): List<DownloadItem> {
        val manager = activity.getSystemService(DownloadManager::class.java) ?: return emptyList()
        val cursor = manager.query(DownloadManager.Query()) ?: return emptyList()
        return cursor.use { c ->
            val idCol = c.getColumnIndex(DownloadManager.COLUMN_ID)
            val titleCol = c.getColumnIndex(DownloadManager.COLUMN_TITLE)
            val statusCol = c.getColumnIndex(DownloadManager.COLUMN_STATUS)
            val mimeCol = c.getColumnIndex(DownloadManager.COLUMN_MEDIA_TYPE)
            buildList {
                while (c.moveToNext()) {
                    val status = c.getInt(statusCol)
                    val id = c.getLong(idCol)
                    add(
                        DownloadItem(
                            id = id,
                            title = c.getString(titleCol).orEmpty().ifBlank {
                                activity.getString(R.string.downloads)
                            },
                            status = status,
                            mimeType = c.getString(mimeCol),
                            contentUri = if (status == DownloadManager.STATUS_SUCCESSFUL) {
                                manager.getUriForDownloadedFile(id)?.toString()
                            } else {
                                null
                            },
                        ),
                    )
                }
            }
        }.sortedByDescending { it.id }
    }

    fun open(item: DownloadItem) {
        val manager = activity.getSystemService(DownloadManager::class.java) ?: return
        val uri = manager.getUriForDownloadedFile(item.id)
        if (uri == null) {
            activity.toast(R.string.download_file_missing)
            return
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, item.mimeType?.takeIf { it.isNotBlank() } ?: "*/*")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            activity.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            activity.toast(R.string.download_open_failed)
        }
    }

    fun removeSystem(id: Long) {
        val manager = activity.getSystemService(DownloadManager::class.java) ?: return
        manager.remove(id)
    }

    fun dispose() {
        disposed = true
        pageFile?.file?.delete()
        offered?.file?.delete()
    }
}

internal fun fileNameOf(url: String, disposition: String?, mimeType: String?): String =
    sanitizeFileName(HttpRules.fileName(url, disposition, mimeType, MimeTypeMap.getSingleton()::getExtensionFromMimeType))

internal fun sanitizeFileName(name: String): String {
    val cleaned = name.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_").trim().trim('.')
    return cleaned.ifEmpty { "download.bin" }.take(120)
}
