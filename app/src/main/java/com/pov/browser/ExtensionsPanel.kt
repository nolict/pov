package com.pov.browser

import android.content.ActivityNotFoundException
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pov.browser.extensions.InstalledExtension
import kotlinx.coroutines.launch

@Composable
fun ExtensionsPanel(controller: BrowserController, onClose: () -> Unit) {
    val context = LocalContext.current
    val manager = controller.extensions
    val installed = manager.extensions
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }

    fun start(action: suspend () -> Result<InstalledExtension>) {
        if (busy) return
        busy = true
        failed = false
        status = context.getString(R.string.extensions_installing)
        scope.launch {
            val result = action()
            busy = false
            result.onSuccess { extension ->
                status = context.getString(R.string.extensions_installed, extension.name)
                failed = false
                input = ""
                controller.reloadForExtensions()
            }.onFailure { error ->
                status = error.message?.takeIf { it.isNotBlank() }
                    ?: context.getString(R.string.extensions_install_failed)
                failed = true
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) start { manager.installFromUri(uri) }
    }
    fun openPicker() {
        try {
            picker.launch(arrayOf("*/*"))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, R.string.file_picker_missing, Toast.LENGTH_SHORT).show()
        }
    }

    Column(Modifier.fillMaxSize()) {
        PanelHeader(
            title = stringResource(R.string.extensions_title),
            onClose = onClose,
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(GROUP_GAP),
        ) {
            item(key = "install") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = rowShape(first = true, last = installed.isEmpty()),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Column(Modifier.padding(16.dp)) {
                        OutlinedTextField(
                            value = input,
                            onValueChange = { input = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            enabled = !busy,
                            placeholder = { Text(stringResource(R.string.extensions_url_hint)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            shape = SmallShape,
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Button(
                                onClick = { start { manager.installFromUrl(input) } },
                                enabled = !busy && input.isNotBlank(),
                            ) {
                                Text(stringResource(R.string.extensions_install))
                            }
                            Spacer(Modifier.width(8.dp))
                            OutlinedButton(
                                onClick = ::openPicker,
                                enabled = !busy,
                            ) {
                                Text(stringResource(R.string.extensions_install_file))
                            }
                        }
                        if (busy) {
                            Spacer(Modifier.height(10.dp))
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp)),
                            )
                        }
                        status?.let { text ->
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = text,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (failed) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                }
            }
            if (installed.isNotEmpty()) {
                item(key = "header") {
                    SectionTitle(stringResource(R.string.extensions_installed_title), Modifier.padding(vertical = 8.dp))
                }
                itemsIndexed(installed, key = { _, extension -> extension.id }) { index, extension ->
                    ExtensionRow(
                        extension = extension,
                        shape = rowShape(first = index == 0, last = index == installed.lastIndex),
                        onToggle = { enabled ->
                            manager.setEnabled(extension.id, enabled)
                            controller.reloadForExtensions()
                        },
                        onRemove = {
                            manager.remove(extension.id)
                            controller.reloadForExtensions()
                        },
                    )
                }
            } else if (!busy) {
                item(key = "empty") {
                    Text(
                        text = stringResource(R.string.extensions_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 12.dp),
                    )
                }
            }
            item(key = "note") {
                Text(
                    text = stringResource(R.string.extensions_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun ExtensionRow(
    extension: InstalledExtension,
    shape: androidx.compose.ui.graphics.Shape,
    onToggle: (Boolean) -> Unit,
    onRemove: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val unsupported = extension.unsupportedPermissions
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = scheme.surfaceContainerHigh,
    ) {
        Column(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = extension.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(R.string.extensions_version, extension.version),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onRemove) {
                    Icon(
                        painter = painterResource(R.drawable.ic_delete),
                        contentDescription = stringResource(R.string.extensions_remove, extension.name),
                    )
                }
            }
            if (extension.description.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = extension.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(end = 12.dp),
                )
            }
            val backgroundNote = if (extension.hasBackground) stringResource(R.string.extensions_background_unsupported) else null
            val unsupportedNote = if (unsupported.isNotEmpty()) {
                stringResource(R.string.extensions_unsupported, unsupported.joinToString(", "))
            } else {
                null
            }
            val scriptsNote = if (!extension.hasContentScripts) stringResource(R.string.extensions_no_scripts) else null
            val notes = listOfNotNull(backgroundNote, unsupportedNote, scriptsNote)
            if (notes.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = notes.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.error,
                    modifier = Modifier.padding(end = 12.dp),
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.extensions_enabled),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                PovSwitch(checked = extension.enabled, onCheckedChange = onToggle)
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}
