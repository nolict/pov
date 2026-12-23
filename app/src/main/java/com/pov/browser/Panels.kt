package com.pov.browser

import android.app.DownloadManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
fun PanelHeader(
    title: String,
    onClose: () -> Unit,
    action: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.weight(1f),
        )
        action?.invoke()
        IconButton(onClick = onClose) {
            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.close))
        }
    }
}

@Composable
fun TabsPanel(controller: BrowserController, onClose: () -> Unit, onSelect: (Long) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        PanelHeader(
            title = stringResource(R.string.tabs),
            onClose = onClose,
            action = {
                TextButton(
                    onClick = {
                        controller.newTab()
                        onClose()
                    },
                ) {
                    Text(stringResource(R.string.new_tab))
                }
            },
        )
        LazyColumn(Modifier.fillMaxSize()) {
            items(controller.tabs, key = { it.id }) { tab ->
                val active = tab.id == controller.activeTabId
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (active) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                        )
                        .clickable { onSelect(tab.id) }
                        .padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = tab.title.ifBlank { stringResource(R.string.untitled_tab) },
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = tab.url,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = { controller.closeTab(tab.id) }) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.close))
                    }
                }
            }
        }
    }
}

@Composable
fun DownloadsPanel(controller: BrowserController, onClose: () -> Unit) {
    var downloads by remember { mutableStateOf(controller.listDownloads()) }

    Column(Modifier.fillMaxSize()) {
        PanelHeader(
            title = stringResource(R.string.downloads),
            onClose = onClose,
            action = {
                TextButton(onClick = { downloads = controller.listDownloads() }) {
                    Text(stringResource(R.string.reload))
                }
            },
        )
        if (downloads.isEmpty()) {
            EmptyHint(stringResource(R.string.downloads_empty))
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(downloads, key = { it.id }) { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = downloadStatusText(item.status),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (item.status == DownloadManager.STATUS_RUNNING && item.progress >= 0) {
                                LinearProgressIndicator(
                                    progress = { item.progress / 100f },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 6.dp),
                                )
                            }
                        }
                        if (item.status == DownloadManager.STATUS_SUCCESSFUL) {
                            TextButton(onClick = { controller.openDownload(item) }) {
                                Text(stringResource(R.string.open))
                            }
                        }
                        IconButton(
                            onClick = {
                                controller.removeDownload(item.id)
                                downloads = controller.listDownloads()
                            },
                        ) {
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = stringResource(R.string.delete),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun HistoryPanel(controller: BrowserController, onClose: () -> Unit, onOpen: (String) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        PanelHeader(
            title = stringResource(R.string.history),
            onClose = onClose,
            action = {
                if (controller.history.isNotEmpty()) {
                    TextButton(onClick = { controller.clearHistory() }) {
                        Text(stringResource(R.string.clear_all))
                    }
                }
            },
        )
        if (controller.history.isEmpty()) {
            EmptyHint(stringResource(R.string.history_empty))
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(controller.history, key = { it.url }) { entry ->
                    UrlRow(
                        title = entry.title.ifBlank { entry.url },
                        url = entry.url,
                        onClick = { onOpen(entry.url) },
                    )
                }
            }
        }
    }
}

@Composable
fun BookmarksPanel(controller: BrowserController, onClose: () -> Unit, onOpen: (String) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        PanelHeader(title = stringResource(R.string.bookmarks), onClose = onClose)
        if (controller.bookmarks.isEmpty()) {
            EmptyHint(stringResource(R.string.bookmarks_empty))
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(controller.bookmarks, key = { it.url }) { bookmark ->
                    UrlRow(
                        title = bookmark.title.ifBlank { bookmark.url },
                        url = bookmark.url,
                        onClick = { onOpen(bookmark.url) },
                        onDelete = { controller.removeBookmark(bookmark.url) },
                    )
                }
            }
        }
    }
}

@Composable
private fun UrlRow(
    title: String,
    url: String,
    onClick: () -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = url,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (onDelete != null) {
            IconButton(onClick = onDelete) {
                Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.delete))
            }
        }
    }
}

@Composable
private fun EmptyHint(text: String) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun downloadStatusText(status: Int): String = when (status) {
    DownloadManager.STATUS_PENDING -> stringResource(R.string.download_status_pending)
    DownloadManager.STATUS_RUNNING -> stringResource(R.string.download_status_running)
    DownloadManager.STATUS_PAUSED -> stringResource(R.string.download_status_paused)
    DownloadManager.STATUS_SUCCESSFUL -> stringResource(R.string.download_status_successful)
    DownloadManager.STATUS_FAILED -> stringResource(R.string.download_status_failed)
    else -> stringResource(R.string.download_status_failed)
}
