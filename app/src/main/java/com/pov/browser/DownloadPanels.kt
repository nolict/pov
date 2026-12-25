package com.pov.browser

import android.Manifest
import android.app.DownloadManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.text.format.DateFormat
import android.util.LruCache
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pov.browser.adblock.SiteKey
import com.pov.browser.download.DownloadError
import com.pov.browser.download.DownloadNotifications.Companion.formatBytes
import com.pov.browser.download.DownloadRecord
import com.pov.browser.download.DownloadState
import com.pov.browser.download.Downloads
import com.pov.browser.download.mimeFor
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun DownloadsPanel(controller: BrowserController, onClose: () -> Unit) {
    val context = LocalContext.current
    val downloads = controller.downloads
    // Null until the system has answered.
    var older by remember { mutableStateOf<List<DownloadItem>?>(null) }
    var olderChanges by remember { mutableIntStateOf(0) }
    LaunchedEffect(olderChanges) { older = withContext(Dispatchers.IO) { controller.downloadOffers.listSystem() } }
    var settings by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<DownloadRecord?>(null) }
    val previews = remember { DownloadPreviews(context) }
    val timeFormat = remember(context, appLocale()) { DateFormat.getTimeFormat(context) }
    // The id is the time at which the download was added.
    val days = remember(downloads.items) { downloads.items.groupBy { dateOf(it.id, ZoneId.systemDefault()) } }
    val olderItems = older.orEmpty()

    Column(Modifier.fillMaxSize()) {
        PanelHeader(
            title = stringResource(R.string.downloads),
            onClose = onClose,
            action = {
                TextButton(onClick = { settings = !settings }) {
                    Text(stringResource(R.string.download_settings))
                }
            },
        )
        // Outside the list, which would add it above the visible rows and out of sight.
        AnimatedVisibility(settings) {
            Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp)) { DownloadSettings(downloads) }
        }
        if (days.isEmpty() && olderItems.isEmpty()) {
            if (older != null) EmptyHint(stringResource(R.string.downloads_empty))
            return@Column
        }
        PageList {
            for ((day, records) in days) {
                stickyHeader(key = day.toEpochDay(), contentType = "header") { DayHeader(day) }
                itemsIndexed(records, key = { _, record -> record.id }, contentType = { _, _ -> "download" }) { index, record ->
                    DownloadRow(
                        record = record,
                        previews = previews,
                        time = timeFormat.format(Date(record.id)),
                        first = index == 0,
                        last = index == records.lastIndex,
                        onPause = { downloads.pause(record.id) },
                        onResume = { downloads.resume(record.id) },
                        onOpen = { controller.downloadOffers.open(record) },
                        onRenew = {
                            controller.renewLink(record)
                            onClose()
                        },
                        onDelete = {
                            if (record.state == DownloadState.COMPLETED) {
                                deleting = record
                            } else {
                                downloads.remove(record.id, deleteFile = false)
                            }
                        },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
            // Files fetched by the system downloader before Pov had its own.
            if (olderItems.isNotEmpty()) {
                stickyHeader(key = "older", contentType = "header") { ListHeader(stringResource(R.string.downloads_older)) }
            }
            itemsIndexed(olderItems, key = { _, item -> "system-${item.id}" }, contentType = { _, _ -> "download" }) { index, item ->
                FileRow(
                    name = item.title,
                    status = olderStatusText(item.status),
                    failed = item.status == DownloadManager.STATUS_FAILED,
                    time = null,
                    first = index == 0,
                    last = index == olderItems.lastIndex,
                    onOpen = if (item.status == DownloadManager.STATUS_SUCCESSFUL) {
                        { controller.downloadOffers.open(item) }
                    } else {
                        null
                    },
                    deleteLabel = R.string.delete,
                    onDelete = {
                        controller.downloadOffers.removeSystem(item.id)
                        olderChanges++
                    },
                    preview = { FilePreview(previews, item.title, item.mimeType, item.contentUri) },
                    modifier = Modifier.animateItem(),
                )
            }
        }
    }

    deleting?.let { record ->
        fun remove(deleteFile: Boolean) {
            downloads.remove(record.id, deleteFile)
            deleting = null
        }
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.download_delete_title)) },
            text = { Text(record.fileName) },
            confirmButton = {
                TextButton(onClick = { remove(true) }) { Text(stringResource(R.string.download_delete_file)) }
            },
            dismissButton = {
                TextButton(onClick = { remove(false) }) { Text(stringResource(R.string.download_delete_entry)) }
            },
        )
    }
}

@Composable
private fun DownloadSettings(downloads: Downloads) {
    SettingGroup {
        SettingRowFrame(Modifier) {
            Column {
                Text(stringResource(R.string.download_max_files), style = MaterialTheme.typography.bodyLarge)
                Choices((1..5).toList(), downloads.maxFiles, downloads::changeMaxFiles)
            }
        }
        SettingRow(
            title = stringResource(R.string.download_wifi_only),
            value = stringResource(R.string.download_wifi_only_desc),
            checked = downloads.wifiOnly,
            enabled = true,
            onCheckedChange = downloads::changeWifiOnly,
        )
    }
}

@Composable
private fun Choices(values: List<Int>, selected: Int, onSelect: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (value in values) {
            FilterChip(
                selected = value == selected,
                onClick = { onSelect(value) },
                label = { Text(value.toString()) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                ),
            )
        }
    }
}

@Composable
private fun DownloadRow(
    record: DownloadRecord,
    previews: DownloadPreviews,
    time: String,
    first: Boolean,
    last: Boolean,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onOpen: () -> Unit,
    onRenew: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val completed = record.state == DownloadState.COMPLETED
    val stopped = record.state == DownloadState.PAUSED || record.state == DownloadState.FAILED
    FileRow(
        name = record.fileName,
        status = statusText(LocalContext.current, record),
        failed = record.state == DownloadState.FAILED,
        time = time.takeIf { completed },
        first = first,
        last = last,
        onOpen = onOpen.takeIf { completed },
        deleteLabel = if (completed) R.string.delete else R.string.cancel,
        onDelete = onDelete.takeIf { record.state != DownloadState.SAVING },
        preview = { FilePreview(previews, record.fileName, record.mimeType, record.contentUri) },
        modifier = modifier,
        action = {
            when (record.state) {
                DownloadState.QUEUED, DownloadState.RUNNING, DownloadState.WAITING_NETWORK -> IconButton(onClick = onPause) {
                    Icon(painterResource(R.drawable.ic_pause), stringResource(R.string.download_pause))
                }
                DownloadState.PAUSED, DownloadState.FAILED -> IconButton(onClick = onResume) {
                    Icon(Icons.Filled.PlayArrow, stringResource(R.string.download_resume))
                }
                DownloadState.SAVING, DownloadState.COMPLETED -> Unit
            }
        },
    ) {
        val bar = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
        val fraction = record.fraction
        when {
            completed -> Unit
            record.state == DownloadState.SAVING || (fraction == null && record.state == DownloadState.RUNNING) ->
                LinearProgressIndicator(bar)
            fraction != null -> LinearProgressIndicator(progress = { fraction }, modifier = bar)
        }
        if (stopped && record.pageUrl != null) {
            TextButton(onClick = onRenew, contentPadding = PaddingValues(0.dp)) {
                Text(stringResource(R.string.download_renew_link))
            }
        }
    }
}

/** Looks like the rows of the history and the bookmarks. */
@Composable
private fun FileRow(
    name: String,
    status: String,
    failed: Boolean,
    time: String?,
    first: Boolean,
    last: Boolean,
    onOpen: (() -> Unit)?,
    deleteLabel: Int,
    onDelete: (() -> Unit)?,
    preview: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    action: @Composable () -> Unit = {},
    details: @Composable () -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    Surface(modifier = modifier.fillMaxWidth(), shape = rowShape(first, last), color = scheme.surfaceContainerHigh) {
        Row(
            modifier = Modifier
                .then(if (onOpen == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onOpen))
                .heightIn(min = 68.dp)
                .padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            preview()
            Column(Modifier.weight(1f).padding(start = 14.dp, end = 8.dp)) {
                Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                Text(status, style = MaterialTheme.typography.bodySmall, color = if (failed) scheme.error else scheme.onSurfaceVariant)
                details()
            }
            if (time != null) Text(time, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
            action()
            if (onDelete != null) {
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "${stringResource(deleteLabel)}: $name",
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

/** Small pictures of finished files, made and kept on disk by Android. In memory only while the list is open. */
private class DownloadPreviews(private val context: Context) {
    private val loaded = object : LruCache<String, Bitmap>(4 shl 20) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    // Two at a time, so a fast scroll does not flood the system; rows that are gone again never start.
    private val loader = Dispatchers.IO.limitedParallelism(2)

    fun cached(uri: String?): Bitmap? = uri?.let(loaded::get)

    /** Null when Android cannot show the file or it is gone. */
    suspend fun load(uri: String, pixels: Int): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return withContext(loader) {
            runCatching { context.contentResolver.loadThumbnail(Uri.parse(uri), Size(pixels, pixels), null) }.getOrNull()
        }?.also { loaded.put(uri, it) }
    }
}

/** The text on files without a picture. */
internal fun fileLabel(name: String): String? =
    name.substringAfterLast('.', "").takeIf { it.length in 1..4 && it.all(Char::isLetterOrDigit) }?.uppercase(Locale.ROOT)

@Composable
private fun FilePreview(previews: DownloadPreviews, name: String, mimeType: String?, contentUri: String?) {
    val size = 48.dp
    val pixels = with(LocalDensity.current) { size.roundToPx() }
    val source = remember(name, mimeType, contentUri) {
        contentUri?.takeIf { mimeFor(name, mimeType).let { type -> type.startsWith("image/") || type.startsWith("video/") } }
    }
    val picture by produceState(previews.cached(source), source) {
        if (source != null && value == null) value = previews.load(source, pixels)
    }
    Box(
        modifier = Modifier
            .size(size)
            .clip(SmallShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        val shown = picture
        val label = fileLabel(name)
        val tint = MaterialTheme.colorScheme.onSurfaceVariant
        when {
            shown != null -> Image(shown.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            // The name beside it already says this.
            label != null -> Text(label, Modifier.clearAndSetSemantics {}, tint, style = MaterialTheme.typography.labelMedium, maxLines = 1)
            else -> Icon(painterResource(R.drawable.ic_download), null, tint = tint)
        }
    }
}

@Composable
private fun statusText(context: Context, record: DownloadRecord): String {
    val size = when {
        record.state == DownloadState.COMPLETED -> formatBytes(context, record.downloaded)
        record.total > 0 -> stringResource(
            R.string.download_progress,
            formatBytes(context, record.downloaded),
            formatBytes(context, record.total),
        )
        record.downloaded > 0 -> formatBytes(context, record.downloaded)
        else -> null
    }
    val state = when (record.state) {
        DownloadState.QUEUED -> stringResource(R.string.download_status_pending)
        DownloadState.RUNNING -> stringResource(R.string.download_speed, formatBytes(context, record.bytesPerSecond))
        DownloadState.WAITING_NETWORK -> stringResource(R.string.download_status_waiting_network)
        DownloadState.SAVING -> stringResource(R.string.download_status_saving)
        DownloadState.PAUSED -> stringResource(R.string.download_status_paused)
        DownloadState.COMPLETED -> stringResource(R.string.download_status_successful)
        DownloadState.FAILED -> stringResource(
            when (record.error) {
                DownloadError.LINK_REJECTED -> R.string.download_error_link
                DownloadError.NO_SPACE -> R.string.download_error_space
                DownloadError.STORAGE -> R.string.download_error_storage
                DownloadError.INSECURE -> R.string.download_error_insecure
                DownloadError.NETWORK, null -> R.string.download_error_network
            },
        )
    }
    val lines = if (record.state == DownloadState.RUNNING && record.activeConnections > 0) {
        pluralStringResource(
            R.plurals.download_connection_count,
            record.activeConnections,
            record.activeConnections,
        )
    } else {
        null
    }
    return listOfNotNull(state, size, lines).joinToString(" · ")
}

@Composable
private fun olderStatusText(status: Int): String = stringResource(
    when (status) {
        DownloadManager.STATUS_PENDING -> R.string.download_status_pending
        DownloadManager.STATUS_RUNNING -> R.string.download_status_running
        DownloadManager.STATUS_PAUSED -> R.string.download_status_paused
        DownloadManager.STATUS_SUCCESSFUL -> R.string.download_status_successful
        else -> R.string.download_status_failed
    },
)

/** Asks before anything is saved, so a page cannot drop files on the phone by itself. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadSheet(controller: BrowserController, pending: PendingDownload) {
    val context = LocalContext.current
    val name = remember(pending) { TextFieldState(pending.fileName) }
    var resumeOld by remember(pending) { mutableStateOf(false) }

    fun start() {
        val old = pending.continues
        if (resumeOld && old != null) {
            controller.downloadOffers.continueOld(old, pending)
        } else {
            controller.downloadOffers.start(pending, name.text.toString())
        }
    }

    val permission = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> Manifest.permission.POST_NOTIFICATIONS
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q -> Manifest.permission.WRITE_EXTERNAL_STORAGE
        else -> null
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // Without notifications a download still works; without storage access it cannot be saved.
        if (granted || permission != Manifest.permission.WRITE_EXTERNAL_STORAGE) {
            start()
        } else {
            controller.downloadOffers.onStorageDenied()
        }
    }

    fun confirm(old: Boolean) {
        resumeOld = old
        if (permission == null || context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) {
            start()
        } else {
            ask.launch(permission)
        }
    }

    ModalBottomSheet(
        onDismissRequest = controller.downloadOffers::dismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.download_confirm_title), style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                state = name,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.download_file_name)) },
                // Long names wrap, so every part can be seen and reached with the cursor handle.
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            )
            Text(
                text = listOfNotNull(
                    if (pending.size > 0) formatBytes(context, pending.size) else stringResource(R.string.download_size_unknown),
                    SiteKey.hostFromUrl(pending.url) ?: pending.pageUrl?.let(SiteKey::hostFromUrl),
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            pending.continues?.let { old ->
                OutlinedButton(onClick = { confirm(true) }, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = stringResource(R.string.download_continue_old, old.fileName),
                        maxLines = 1,
                        overflow = TextOverflow.MiddleEllipsis,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = controller.downloadOffers::dismiss) { Text(stringResource(R.string.cancel)) }
                Button(onClick = { confirm(false) }, enabled = name.text.isNotBlank()) {
                    Text(stringResource(R.string.download_start))
                }
            }
        }
    }
}
