package com.pov.browser

import android.Manifest
import android.app.DownloadManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pov.browser.adblock.SiteKey
import com.pov.browser.download.DownloadError
import com.pov.browser.download.DownloadNotifications.Companion.formatBytes
import com.pov.browser.download.DownloadRecord
import com.pov.browser.download.DownloadState
import com.pov.browser.download.Downloads

@Composable
fun DownloadsPanel(controller: BrowserController, onClose: () -> Unit) {
    val downloads = controller.downloads
    var older by remember { mutableStateOf(controller.listDownloads()) }
    var settings by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<DownloadRecord?>(null) }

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
        if (!settings && downloads.items.isEmpty() && older.isEmpty()) {
            EmptyHint(stringResource(R.string.downloads_empty))
            return@Column
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (settings) item(key = "settings") { DownloadSettings(downloads) }
            items(downloads.items, key = { it.id }) { record ->
                DownloadCard(
                    record = record,
                    onPause = { downloads.pause(record.id) },
                    onResume = { downloads.resume(record.id) },
                    onOpen = { controller.openDownload(record) },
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
                )
            }
            // Files fetched by the system downloader before Pov had its own.
            items(older, key = { "system-${it.id}" }) { item ->
                OlderDownloadCard(
                    item = item,
                    onOpen = { controller.openDownload(item) },
                    onDelete = {
                        controller.removeDownload(item.id)
                        older = controller.listDownloads()
                    },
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
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Card {
            Text(stringResource(R.string.download_max_files), style = MaterialTheme.typography.titleMedium)
            Choices((1..5).toList(), downloads.maxFiles, downloads::changeMaxFiles)
        }
        SwitchCard(
            title = stringResource(R.string.download_wifi_only),
            description = stringResource(R.string.download_wifi_only_desc),
            checked = downloads.wifiOnly,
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
private fun Card(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 1.dp,
    ) {
        Column(Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 8.dp)) { content() }
    }
}

@Composable
private fun DownloadCard(
    record: DownloadRecord,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onOpen: () -> Unit,
    onRenew: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    Card {
        Text(
            text = record.fileName,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.MiddleEllipsis,
        )
        Text(
            text = statusText(context, record),
            style = MaterialTheme.typography.bodySmall,
            color = if (record.state == DownloadState.FAILED) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
        val bar = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
        val fraction = record.fraction
        when {
            record.state == DownloadState.COMPLETED -> Unit
            record.state == DownloadState.SAVING || (fraction == null && record.state == DownloadState.RUNNING) ->
                LinearProgressIndicator(bar)
            fraction != null -> LinearProgressIndicator(progress = { fraction }, modifier = bar)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            when (record.state) {
                DownloadState.QUEUED, DownloadState.RUNNING, DownloadState.WAITING_NETWORK ->
                    TextButton(onClick = onPause) { Text(stringResource(R.string.download_pause)) }
                DownloadState.PAUSED, DownloadState.FAILED -> {
                    if (record.pageUrl != null) {
                        TextButton(onClick = onRenew) { Text(stringResource(R.string.download_renew_link)) }
                    }
                    TextButton(onClick = onResume) { Text(stringResource(R.string.download_resume)) }
                }
                DownloadState.COMPLETED -> TextButton(onClick = onOpen) { Text(stringResource(R.string.open)) }
                DownloadState.SAVING -> Unit
            }
            if (record.state != DownloadState.SAVING) {
                TextButton(onClick = onDelete) {
                    Text(stringResource(if (record.state == DownloadState.COMPLETED) R.string.delete else R.string.cancel))
                }
            }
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
private fun OlderDownloadCard(item: DownloadItem, onOpen: () -> Unit, onDelete: () -> Unit) {
    Card {
        Text(
            text = item.title,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.MiddleEllipsis,
        )
        Text(
            text = olderStatusText(item.status),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            if (item.status == DownloadManager.STATUS_SUCCESSFUL) {
                TextButton(onClick = onOpen) { Text(stringResource(R.string.open)) }
            }
            TextButton(onClick = onDelete) { Text(stringResource(R.string.delete)) }
        }
    }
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
            controller.continueDownload(old, pending)
        } else {
            controller.startDownload(pending, name.text.toString())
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
            controller.onStorageDenied()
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
        onDismissRequest = controller::dismissDownload,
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
                    SiteKey.hostFromUrl(pending.url),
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
                TextButton(onClick = controller::dismissDownload) { Text(stringResource(R.string.cancel)) }
                Button(onClick = { confirm(false) }, enabled = name.text.isNotBlank()) {
                    Text(stringResource(R.string.download_start))
                }
            }
        }
    }
}
