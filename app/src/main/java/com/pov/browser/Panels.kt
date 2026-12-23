package com.pov.browser

import android.app.DownloadManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.res.painterResource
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
            .padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.weight(1f),
        )
        action?.invoke()
        IconButton(
            onClick = onClose,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            Icon(
                Icons.Filled.Close,
                contentDescription = stringResource(R.string.close),
                modifier = Modifier.size(20.dp),
            )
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
                IconButton(
                    onClick = { controller.toggleTabGridMode() },
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        painter = painterResource(
                            if (controller.tabGridMode) R.drawable.ic_view_list else R.drawable.ic_view_grid,
                        ),
                        contentDescription = stringResource(
                            if (controller.tabGridMode) R.string.tab_view_list else R.string.tab_view_grid,
                        ),
                        modifier = Modifier.size(20.dp),
                    )
                }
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
        if (controller.tabGridMode) {
            TabsGrid(controller, onSelect)
        } else {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(controller.tabs, key = { it.id }) { tab ->
                val active = tab.id == controller.activeTabId
                val isHome = tab.url == HOME_PAGE
                val title = if (isHome) {
                    stringResource(R.string.home_title)
                } else {
                    tab.title.ifBlank { stringResource(R.string.untitled_tab) }
                }
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .clickable { onSelect(tab.id) },
                    shape = RoundedCornerShape(20.dp),
                    color = if (active) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    },
                    border = if (active) {
                        BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
                    } else {
                        null
                    },
                    tonalElevation = 1.dp,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = title.trim()
                                    .take(1)
                                    .uppercase()
                                    .ifEmpty { "?" },
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (isHome) {
                                    stringResource(R.string.app_name)
                                } else {
                                    tab.url
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(onClick = { controller.closeTab(tab.id) }) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = stringResource(R.string.close),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun TabsGrid(controller: BrowserController, onSelect: (Long) -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(controller.tabs, key = { it.id }) { tab ->
            val active = tab.id == controller.activeTabId
            val isHome = tab.url == HOME_PAGE
            val title = if (isHome) {
                stringResource(R.string.home_title)
            } else {
                tab.title.ifBlank { stringResource(R.string.untitled_tab) }
            }
            val scheme = MaterialTheme.colorScheme
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .clickable { onSelect(tab.id) },
                shape = RoundedCornerShape(18.dp),
                color = if (active) scheme.secondaryContainer else scheme.surfaceContainer,
                border = if (active) {
                    BorderStroke(1.dp, scheme.primary.copy(alpha = 0.5f))
                } else {
                    null
                },
                tonalElevation = 1.dp,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 12.dp, top = 12.dp, end = 8.dp, bottom = 10.dp),
                ) {
                    Column(Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(scheme.surfaceContainerHigh),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = title.trim().take(1).uppercase().ifEmpty { "?" },
                                style = MaterialTheme.typography.titleSmall,
                                color = scheme.primary,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(end = 22.dp),
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = if (isHome) stringResource(R.string.app_name) else tab.url,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(
                        onClick = { controller.closeTab(tab.id) },
                        modifier = Modifier
                            .size(28.dp)
                            .align(Alignment.TopEnd),
                    ) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = stringResource(R.string.close),
                            modifier = Modifier.size(16.dp),
                        )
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
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(downloads, key = { it.id }) { item ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        tonalElevation = 1.dp,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(2.dp))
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
                                            .padding(top = 8.dp)
                                            .height(4.dp)
                                            .clip(RoundedCornerShape(2.dp)),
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
                                    modifier = Modifier.size(20.dp),
                                )
                            }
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
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(controller.history, key = { it.url }) { entry ->
                    UrlCard(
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
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(controller.bookmarks, key = { it.url }) { bookmark ->
                    UrlCard(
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
private fun UrlCard(
    title: String,
    url: String,
    onClick: () -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 1.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = 16.dp,
                    top = 12.dp,
                    bottom = 12.dp,
                    end = if (onDelete != null) 6.dp else 16.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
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
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = stringResource(R.string.delete),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyHint(text: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
