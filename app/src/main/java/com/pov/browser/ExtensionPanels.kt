package com.pov.browser

import android.content.Intent
import android.net.Uri
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.pov.browser.extensions.ExtensionHostBridge
import com.pov.browser.extensions.ExtensionManager
import com.pov.browser.extensions.ExtensionScripts
import com.pov.browser.extensions.PovExtension
import com.pov.browser.extensions.StoreEntry
import com.pov.browser.extensions.serveExtensionAsset
import java.util.UUID
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable
fun ExtensionsPanel(controller: BrowserController, onClose: () -> Unit) {
    val manager = controller.extensions
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        if (manager.storeFetchedAt == 0L && !manager.storeLoading) manager.refreshStore()
    }

    Column(Modifier.fillMaxSize()) {
        PanelHeader(
            title = stringResource(R.string.extensions_title),
            onClose = onClose,
            action = {
                TextButton(
                    onClick = {
                        scope.launch {
                            manager.refreshStore()
                            val updated = manager.checkUpdates()
                            controller.pageExtensions.reload()
                            status = if (updated > 0) {
                                context.getString(R.string.extensions_updated, updated)
                            } else {
                                context.getString(R.string.extensions_up_to_date)
                            }
                        }
                    },
                    enabled = !manager.storeLoading,
                ) {
                    Text(stringResource(R.string.extensions_refresh))
                }
            },
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "note") {
                Text(
                    text = stringResource(R.string.extensions_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            status?.let { text ->
                item(key = "status") {
                    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
            when {
                manager.storeLoading && manager.store.isEmpty() -> item(key = "loading") {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                manager.storeError != null -> item(key = "error") {
                    Text(
                        text = stringResource(R.string.extensions_store_error, manager.storeError.orEmpty()),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            item(key = "store-title") {
                Text(
                    stringResource(R.string.extensions_store),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(manager.store, key = { "store-${it.id}" }) { entry ->
                StoreRow(
                    entry = entry,
                    installed = manager.extension(entry.id),
                    installing = manager.installing[entry.id] == true,
                    onInstall = {
                        scope.launch {
                            val result = manager.install(entry)
                            status = if (result.isSuccess) {
                                context.getString(R.string.extensions_installed, entry.name)
                            } else {
                                context.getString(
                                    R.string.extensions_install_failed_detail,
                                    result.exceptionOrNull()?.message ?: "",
                                )
                            }
                            controller.pageExtensions.reload()
                        }
                    },
                )
            }
            item(key = "installed-title") {
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.extensions_installed_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (manager.installed.isEmpty()) {
                item(key = "empty") {
                    Text(
                        stringResource(R.string.extensions_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(manager.installed, key = { "installed-${it.id}" }) { extension ->
                    InstalledRow(
                        extension = extension,
                        onToggle = { enabled ->
                            manager.setEnabled(extension.id, enabled)
                            controller.pageExtensions.reload()
                        },
                        onPopup = { controller.pageExtensions.openPopup(extension) },
                        onOptions = { controller.pageExtensions.openOptions(extension) },
                        onSidePanel = { controller.pageExtensions.openSidePanel(extension) },
                        onRemove = {
                            manager.remove(extension.id)
                            controller.pageExtensions.reload()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun StoreRow(
    entry: StoreEntry,
    installed: PovExtension?,
    installing: Boolean,
    onInstall: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(entry.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull(entry.author.takeIf { it.isNotBlank() }, entry.version)
                            .joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                when {
                    installing -> CircularProgressIndicator(Modifier.padding(12.dp))
                    installed == null -> Button(onClick = onInstall) {
                        Text(stringResource(R.string.extensions_install))
                    }
                    ExtensionManager.compareVersions(entry.version, installed.version) > 0 -> Button(onClick = onInstall) {
                        Text(stringResource(R.string.extensions_update))
                    }
                    else -> Text(
                        stringResource(R.string.extensions_installed_short),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            if (entry.description.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    entry.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun InstalledRow(
    extension: PovExtension,
    onToggle: (Boolean) -> Unit,
    onPopup: () -> Unit,
    onOptions: () -> Unit,
    onSidePanel: () -> Unit,
    onRemove: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(extension.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull(extension.author.takeIf { it.isNotBlank() }, extension.version)
                            .joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = extension.enabled, onCheckedChange = onToggle)
            }
            if (extension.description.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    extension.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (extension.popup != null) {
                    OutlinedButton(onClick = onPopup) { Text(stringResource(R.string.extensions_open_popup)) }
                }
                if (extension.options != null) {
                    OutlinedButton(onClick = onOptions) { Text(stringResource(R.string.extensions_open_options)) }
                }
                if (extension.sidePanel != null) {
                    OutlinedButton(onClick = onSidePanel) { Text(stringResource(R.string.extensions_open_side_panel)) }
                }
            }
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = onRemove) { Text(stringResource(R.string.extensions_remove)) }
        }
    }
}

@Composable
fun ExtensionPageDialog(
    manager: ExtensionManager,
    extensionId: String,
    title: String,
    path: String,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val token = remember(extensionId) { UUID.randomUUID().toString().replace("-", "") }
    val baseUrl = remember(extensionId) { ExtensionScripts.baseUrl(extensionId) }
    Dialog(onDismissRequest = onClose) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.fillMaxWidth().height(560.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onClose) {
                        Icon(
                            painterResource(R.drawable.ic_close),
                            contentDescription = stringResource(R.string.close),
                        )
                    }
                }
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            val webViewRef = this
                            addJavascriptInterface(
                                ExtensionHostBridge(
                                    manager = manager,
                                    extensionId = extensionId,
                                    token = token,
                                    deliver = { requestId, responseJson ->
                                        webViewRef.post {
                                            webViewRef.evaluateJavascript(
                                                "window.__povDeliverReply&&window.__povDeliverReply(${JSONObject.quote(requestId)},${JSONObject.quote(responseJson)})",
                                                null,
                                            )
                                        }
                                    },
                                    tabDeliver = { requestId, encoded ->
                                        webViewRef.post {
                                            webViewRef.evaluateJavascript(
                                                "window.__povDeliverTabReply&&window.__povDeliverTabReply(${JSONObject.quote(requestId)},${JSONObject.quote(encoded)})",
                                                null,
                                            )
                                        }
                                    },
                                ),
                                ExtensionScripts.HOST_BRIDGE,
                            )
                            webChromeClient = object : WebChromeClient() {
                                override fun onConsoleMessage(consoleMessage: android.webkit.ConsoleMessage): Boolean {
                                    android.util.Log.w(
                                        "PovExtensions",
                                        "page $extensionId: ${consoleMessage.message()} (${consoleMessage.sourceId()}:${consoleMessage.lineNumber()})",
                                    )
                                    return true
                                }
                            }
                            webViewClient = object : WebViewClient() {
                                override fun shouldInterceptRequest(
                                    view: WebView,
                                    request: WebResourceRequest,
                                ): WebResourceResponse? = serveExtensionAsset(manager, request.url.toString())

                                override fun shouldOverrideUrlLoading(
                                    view: WebView,
                                    request: WebResourceRequest,
                                ): Boolean {
                                    val url = request.url?.toString() ?: return false
                                    if (url.startsWith("http://") || url.startsWith("https://")) return false
                                    return runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                        )
                                        onClose()
                                        true
                                    }.getOrDefault(false)
                                }
                            }
                            val queryLess = path.substringBefore('?').substringBefore('#').removePrefix("/")
                            val htmlFile = manager.extensionFile(extensionId, queryLess)
                            val html = if (htmlFile != null && htmlFile.isFile && htmlFile.extension.lowercase() in setOf("html", "htm")) {
                                htmlFile.readText()
                            } else {
                                null
                            }
                            val fullUrl = if (path.startsWith("http")) path else baseUrl + path.removePrefix("/")
                            if (html != null) {
                                val shimScript = "<script>" + ExtensionScripts.hostShim(extensionId, token, baseUrl) + "</script>"
                                val headTag = Regex("<head[^>]*>", RegexOption.IGNORE_CASE)
                                val head = headTag.find(html)
                                val injected = if (head != null) {
                                    html.substring(0, head.range.last + 1) + shimScript + html.substring(head.range.last + 1)
                                } else {
                                    shimScript + html
                                }
                                loadDataWithBaseURL(fullUrl, injected, "text/html", "utf-8", null)
                            } else {
                                loadUrl(fullUrl)
                            }
                        }
                    },
                    onRelease = { webView ->
                        webView.removeJavascriptInterface(ExtensionScripts.HOST_BRIDGE)
                        webView.destroy()
                    },
                )
            }
        }
    }
}
