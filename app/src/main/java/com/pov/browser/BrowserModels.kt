package com.pov.browser

import android.content.Intent
import android.graphics.Bitmap
import com.pov.browser.download.DownloadRecord
import java.io.File

const val HOME_PAGE = "pov://home"

/** Height of the floating bottom bar, in dp, without the navigation bar. */
const val BOTTOM_BAR_DP = 68

data class BrowserTab(
    val id: Long,
    val url: String,
    val title: String = "",
    val loading: Boolean = false,
    val progress: Int = 0,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val pinned: Boolean = false,
    /** The tab this one was opened from; it may be closed by now. */
    val openerId: Long? = null,
    /** The first page of this tab was opened from its home page, which is not in the WebView's history. */
    val fromHome: Boolean = false,
)

internal enum class BackStep { PAGE, HOME, OPENER, LEAVE }

/** Where the back button leads from [tab]; LEAVE lets Android close the app. */
internal fun backStep(tab: BrowserTab, tabs: List<BrowserTab>): BackStep = when {
    tab.canGoBack -> BackStep.PAGE
    tab.fromHome -> BackStep.HOME
    tabs.any { it.id == tab.openerId } -> BackStep.OPENER
    else -> BackStep.LEAVE
}

/** Tabs closed in the deck in that order, kept for undo; [placeholderId] is the home tab opened in their place. */
data class ClosedTabs(
    val tabs: List<IndexedValue<BrowserTab>>,
    val activeId: Long,
    val pictures: Map<Long, Bitmap> = emptyMap(),
    val placeholderId: Long? = null,
)

/** Puts [closed] back in reverse, so that every index is right again when it is used. */
internal fun <T> reinsertClosed(tabs: MutableList<T>, closed: List<IndexedValue<T>>) {
    for ((index, tab) in closed.asReversed()) tabs.add(index.coerceAtMost(tabs.size), tab)
}

/** A popup held back until the user chooses to open it. */
data class BlockedPopup(val id: Long, val url: String)

/** An extension page shown over the browser: its popup, options page or side panel. */
data class ExtensionPage(val extensionId: String, val title: String, val path: String)

/** A link to another app that was stopped; [label] names the app when it is known. */
data class BlockedAppLink(val id: Long, val intent: Intent, val label: String?)

/** A download waiting for the user to confirm it. */
data class PendingDownload(
    val url: String,
    val pageUrl: String?,
    val fileName: String,
    val mimeType: String?,
    val userAgent: String?,
    val size: Long,
    /** An unfinished download this link may continue. */
    val continues: DownloadRecord?,
    /** Already here, because the page made the file itself. */
    val file: File? = null,
)

data class DownloadItem(
    val id: Long,
    val title: String,
    val status: Int,
    val mimeType: String?,
    val contentUri: String?,
)
