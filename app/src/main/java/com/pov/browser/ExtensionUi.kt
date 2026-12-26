package com.pov.browser

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import com.pov.browser.extensions.CapturedPage
import com.pov.browser.extensions.ExtensionHost
import com.pov.browser.extensions.ExtensionOffer
import com.pov.browser.extensions.ExtensionPanel
import com.pov.browser.extensions.InstalledExtension
import com.pov.browser.extensions.PageCapture
import com.pov.browser.extensions.decodeIcon

/** The extensions of the profile, and the way to add more. */
@Composable
fun ExtensionsPanel(extensions: ExtensionHost, onClose: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    var repo by remember { mutableStateOf("") }
    var removing by remember { mutableStateOf<InstalledExtension?>(null) }
    DisposableEffect(extensions) { onDispose { extensions.forgetProblem() } }
    Column(Modifier.fillMaxSize()) {
        PanelHeader(title = stringResource(R.string.extensions), onClose = onClose)
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(if (extensions.supported) R.string.extensions_desc else R.string.extensions_unsupported),
                modifier = Modifier.padding(horizontal = 4.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
            )
            if (extensions.supported) {
                val problem = extensions.problem
                val add = { if (repo.isNotBlank()) extensions.look(repo) }
                OutlinedTextField(
                    value = repo,
                    onValueChange = {
                        repo = it
                        extensions.forgetProblem()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(stringResource(R.string.extension_repo)) },
                    placeholder = { Text("owner/repository") },
                    isError = problem != null,
                    supportingText = if (problem == null) null else ({ Text(problem, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Go,
                    ),
                    keyboardActions = KeyboardActions(onGo = { add() }),
                    shape = SmallShape,
                )
                Button(onClick = add, enabled = repo.isNotBlank() && !extensions.busy, modifier = Modifier.fillMaxWidth()) {
                    if (extensions.busy) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                    }
                    Text(stringResource(R.string.extension_add))
                }
            }
            for (extension in extensions.installed) {
                val manifest = extension.manifest
                SettingGroup {
                    val on = extension.enabled && extensions.supported
                    SettingRowFrame(
                        Modifier.toggleable(on, enabled = extensions.supported, role = Role.Switch) { extensions.setEnabled(extension, it) },
                    ) {
                        ExtensionIcon(extensions.iconOf(extension), 32.dp, tint = scheme.onSurfaceVariant)
                        Spacer(Modifier.width(16.dp))
                        SettingText(
                            title = manifest.name,
                            value = listOf("${manifest.version} · ${extension.repo}", manifest.description).filter { it.isNotEmpty() }.joinToString("\n"),
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(12.dp))
                        PovSwitch(on, onCheckedChange = null, enabled = extensions.supported)
                    }
                    if (on && manifest.settings != null) {
                        ActionRow(R.drawable.ic_settings, stringResource(R.string.settings), enabled = true) { extensions.openSettings(extension) }
                    }
                    extension.latest?.let { latest ->
                        ActionRow(R.drawable.ic_download, stringResource(R.string.extension_update, latest), enabled = !extensions.busy && extensions.supported) {
                            extensions.look(extension.repo)
                        }
                    }
                    ActionRow(R.drawable.ic_delete, stringResource(R.string.extension_remove), enabled = !extensions.busy) { removing = extension }
                }
            }
        }
    }
    extensions.offer?.let { OfferDialog(it, extensions::accept, extensions::decline) }
    removing?.let { extension ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.extension_remove_title, extension.manifest.name)) },
            text = { Text(stringResource(R.string.extension_remove_text)) },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    extensions.remove(extension)
                }) { Text(stringResource(R.string.extension_remove), color = scheme.error) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun ActionRow(icon: Int, label: String, enabled: Boolean, onClick: () -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    SettingRowFrame(Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)) {
        Icon(painterResource(icon), contentDescription = null, tint = primary, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = primary)
    }
}

/** The picture of an extension in its own colors, or the [fallback] in [tint]. */
@Composable
internal fun ExtensionIcon(image: ImageBitmap?, size: Dp, @DrawableRes fallback: Int = R.drawable.ic_extension, tint: Color = LocalContentColor.current) {
    if (image == null) {
        Icon(painterResource(fallback), contentDescription = null, modifier = Modifier.size(size), tint = tint)
    } else {
        Image(image, contentDescription = null, modifier = Modifier.size(size), filterQuality = FilterQuality.Medium)
    }
}

/** What the user agrees to. */
@Composable
private fun OfferDialog(offer: ExtensionOffer, onAccept: () -> Unit, onDecline: () -> Unit) {
    val manifest = offer.extension.manifest
    val sites = when {
        manifest.matches.isEmpty() -> null
        manifest.everySite -> stringResource(R.string.extension_every_site)
        else -> stringResource(R.string.extension_some_sites, manifest.matches.joinToString { it.text })
    }
    val icon = remember(offer) { manifest.icon?.let(offer.extension.files::get)?.let(::decodeIcon) }
    AlertDialog(
        onDismissRequest = onDecline,
        icon = { ExtensionIcon(icon, 40.dp) },
        title = { Text(stringResource(if (offer.old == null) R.string.extension_install_title else R.string.extension_update_title, manifest.name)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.extension_from, manifest.version, offer.extension.repo))
                if (manifest.description.isNotEmpty()) Text(manifest.description)
                if (sites != null || manifest.permissions.isNotEmpty()) Text(stringResource(R.string.extension_can), style = MaterialTheme.typography.titleMedium)
                if (sites != null) Text("- $sites", color = MaterialTheme.colorScheme.error)
                for (permission in manifest.permissions) Text("- " + stringResource(permission.label))
            }
        },
        confirmButton = { TextButton(onClick = onAccept) { Text(stringResource(R.string.extension_add)) } },
        dismissButton = { TextButton(onClick = onDecline) { Text(stringResource(R.string.cancel)) } },
    )
}

/** One page of an extension. */
@Composable
internal fun ExtensionPagePanel(extensions: ExtensionHost, panel: ExtensionPanel) {
    Column(Modifier.fillMaxSize()) {
        PanelHeader(title = panel.extension.manifest.name, onClose = extensions::closePanel)
        AndroidView(
            modifier = Modifier.fillMaxWidth().weight(1f),
            factory = { extensions.createPanelView(panel) },
            onRelease = { it.destroy() },
        )
    }
}

/** What covers the browser while a page is captured, and the picture afterwards. */
@Composable
internal fun CaptureScreens(capture: PageCapture) {
    if (capture.scrolling) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(2f)
                .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.6f))
                .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } },
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Surface(shape = GroupShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Column(Modifier.padding(24.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Text(stringResource(R.string.capture_running), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = capture::cancel) { Text(stringResource(R.string.cancel)) }
                }
            }
        }
    }
    BackHandler(enabled = capture.scrolling, onBack = capture::cancel)
    capture.result?.let { CapturePreview(capture, it) }
}

@Composable
private fun CapturePreview(capture: PageCapture, picture: CapturedPage) {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) capture.save() else context.toast(R.string.download_storage_denied)
    }
    BackHandler(onBack = capture::dismiss)
    Surface(modifier = Modifier.fillMaxSize().zIndex(2f), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            PanelHeader(title = stringResource(R.string.capture_preview), onClose = capture::dismiss)
            if (picture.truncated) {
                Text(
                    text = stringResource(R.string.capture_truncated),
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                val width = with(LocalDensity.current) { picture.width.toDp() }
                LazyColumn(modifier = Modifier.widthIn(max = width), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                    items(picture.strips) { strip ->
                        Image(strip.asImageBitmap(), contentDescription = null, Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(onClick = capture::dismiss) { Text(stringResource(R.string.cancel)) }
                OutlinedButton(onClick = capture::share, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.share)) }
                Button(
                    onClick = {
                        val storage = Manifest.permission.WRITE_EXTERNAL_STORAGE
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q || context.checkSelfPermission(storage) == PackageManager.PERMISSION_GRANTED) {
                            capture.save()
                        } else {
                            ask.launch(storage)
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.save)) }
            }
        }
    }
}
