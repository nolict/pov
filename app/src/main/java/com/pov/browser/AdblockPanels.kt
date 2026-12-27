package com.pov.browser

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pov.browser.adblock.BlockedSiteError
import com.pov.browser.adblock.SiteKey
import com.pov.browser.external.ExternalApps
import com.pov.browser.external.InstalledApp
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun SiteSettingsPanel(controller: BrowserController, onClearData: (String) -> Unit, onClose: () -> Unit) {
    val manager = controller.adblock
    val policy = manager.policy
    val currentUrl = controller.activeTab?.url
    val site = remember(currentUrl) { SiteKey.fromUrl(currentUrl) }

    Column(Modifier.fillMaxSize()) {
        PanelHeader(
            title = stringResource(R.string.site_settings),
            onClose = onClose,
        )
        if (site == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = stringResource(R.string.site_unknown),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = GroupShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            text = site,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = currentUrl.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = GroupShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.site_filter_switch),
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    text = stringResource(
                                        if (policy.isSiteExcepted(site)) {
                                            R.string.site_protection_off
                                        } else {
                                            R.string.site_protection_on
                                        },
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            PovSwitch(
                                checked = !policy.isSiteExcepted(site),
                                onCheckedChange = { enabled ->
                                    controller.setSiteAdblockEnabled(site, enabled)
                                },
                                enabled = policy.globalEnabled,
                            )
                        }
                        if (!policy.globalEnabled) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = stringResource(R.string.site_global_off_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = stringResource(R.string.site_protection_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                SiteKey.originRule(currentUrl)?.let { SitePermissionRows(controller, it) }
                controller.clearableSite()?.let { clearable ->
                    Box(Modifier.clip(GroupShape)) {
                        MenuRow(R.drawable.ic_delete, stringResource(R.string.clear_site_data), { onClearData(clearable) })
                    }
                }
            }
        }
    }
}

@Composable
fun AdblockPanel(controller: BrowserController, onClose: () -> Unit) {
    val manager = controller.adblock
    val policy = manager.policy
    val config = manager.config
    val mutating = manager.mutating
    val updating = manager.updating
    var pickingApp by remember { mutableStateOf(false) }
    val allowedApps = remember(controller.externalApps.allowed) {
        controller.externalApps.allowed.map(controller.externalApps::describe).sortedBy { it.label.lowercase() }
    }
    var customUrl by remember { mutableStateOf("") }
    var customError by remember { mutableStateOf<String?>(null) }
    var blockedInput by remember { mutableStateOf("") }
    var blockedError by remember { mutableStateOf<String?>(null) }
    val blockedSites = remember(policy.blockedSites) { policy.blockedSites.sorted() }
    val exceptions = remember(policy.siteExceptions) { policy.siteExceptions.sorted() }
    val locale = appLocale()
    val emptyUrl = stringResource(R.string.adblock_url_empty)
    val blockedEmpty = stringResource(R.string.adblock_blocked_empty_site)
    val blockedInvalid = stringResource(R.string.adblock_blocked_invalid)
    val blockedDuplicate = stringResource(R.string.adblock_blocked_duplicate)
    val lastCheckedText = remember(manager.lastChecked, locale) {
        if (manager.lastChecked <= 0L) {
            null
        } else {
            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale)
                .format(Date(manager.lastChecked))
        }
    }

    Column(Modifier.fillMaxSize()) {
        PanelHeader(
            title = stringResource(R.string.adblock_title),
            onClose = onClose,
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(GROUP_GAP),
        ) {
            item(key = "global") {
                SwitchCard(
                    title = stringResource(R.string.adblock_global),
                    description = stringResource(R.string.adblock_global_desc),
                    checked = policy.globalEnabled,
                    onCheckedChange = { controller.setGlobalAdblockEnabled(it) },
                    shape = rowShape(first = true, last = false),
                )
            }
            item(key = "countdown") {
                SwitchCard(
                    title = stringResource(R.string.skip_countdown),
                    description = stringResource(R.string.skip_countdown_desc),
                    checked = manager.skipCountdown,
                    enabled = policy.globalEnabled,
                    onCheckedChange = { controller.setSkipCountdownEnabled(it) },
                    shape = InnerShape,
                )
            }
            item(key = "update") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = rowShape(first = false, last = true),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = if (lastCheckedText != null) {
                                        stringResource(R.string.adblock_last_checked, lastCheckedText)
                                    } else {
                                        stringResource(R.string.adblock_never_checked)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                val status = manager.statusMessage
                                if (status != null) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = status,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (manager.statusError) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                    )
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            Button(
                                onClick = { manager.requestUpdate() },
                                enabled = !updating,
                            ) {
                                Text(
                                    stringResource(
                                        if (updating) R.string.adblock_updating else R.string.adblock_update,
                                    ),
                                )
                            }
                        }
                        if (updating) {
                            Spacer(Modifier.height(10.dp))
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp)),
                            )
                        }
                        if (mutating) {
                            Spacer(Modifier.height(10.dp))
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp)),
                            )
                        }
                    }
                }
            }
            item(key = "blocked_header") {
                SectionTitle(stringResource(R.string.adblock_blocked_sites), Modifier.padding(vertical = 8.dp))
            }
            item(key = "blocked_hint") {
                HintRow(stringResource(R.string.adblock_blocked_sites_desc))
            }
            item(key = "blocked_add") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = rowShape(first = true, last = blockedSites.isEmpty()),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Column(Modifier.padding(16.dp)) {
                        OutlinedTextField(
                            value = blockedInput,
                            onValueChange = {
                                blockedInput = it
                                blockedError = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            placeholder = { Text(stringResource(R.string.adblock_blocked_hint)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            shape = SmallShape,
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (blockedError != null) {
                                Text(
                                    text = blockedError.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.weight(1f),
                                )
                            } else {
                                Spacer(Modifier.weight(1f))
                            }
                            Spacer(Modifier.width(8.dp))
                            Button(
                                onClick = {
                                    when (controller.addBlockedSite(blockedInput)) {
                                        null -> {
                                            blockedInput = ""
                                            blockedError = null
                                        }
                                        BlockedSiteError.EMPTY -> blockedError = blockedEmpty
                                        BlockedSiteError.INVALID -> blockedError = blockedInvalid
                                        BlockedSiteError.DUPLICATE -> blockedError = blockedDuplicate
                                    }
                                },
                                enabled = blockedInput.isNotBlank(),
                            ) {
                                Text(stringResource(R.string.adblock_blocked_add))
                            }
                        }
                    }
                }
            }
            if (blockedSites.isEmpty()) {
                item(key = "blocked_empty") {
                    HintRow(stringResource(R.string.adblock_blocked_empty))
                }
            } else {
                itemsIndexed(blockedSites, key = { _, site -> "blocked_$site" }) { index, site ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = rowShape(first = false, last = index == blockedSites.lastIndex),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = site,
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            IconButton(onClick = {
                                controller.removeBlockedSite(site)
                                blockedError = null
                            }) {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = stringResource(R.string.adblock_unblock_site, site),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }
            item(key = "custom_header") {
                SectionTitle(stringResource(R.string.adblock_custom_lists), Modifier.padding(vertical = 8.dp))
            }
            item(key = "custom_add") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = rowShape(first = true, last = config.customLists.isEmpty()),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Column(Modifier.padding(16.dp)) {
                        OutlinedTextField(
                            value = customUrl,
                            onValueChange = {
                                customUrl = it
                                customError = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            enabled = !mutating,
                            placeholder = { Text(stringResource(R.string.adblock_custom_hint)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            shape = SmallShape,
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (customError != null) {
                                Text(
                                    text = customError.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.weight(1f),
                                )
                            } else {
                                Spacer(Modifier.weight(1f))
                            }
                            Spacer(Modifier.width(8.dp))
                            Button(
                                onClick = {
                                    val url = customUrl.trim()
                                    if (url.isEmpty()) {
                                        customError = emptyUrl
                                    } else {
                                        manager.addCustomList(url) { error ->
                                            if (error == null) {
                                                customUrl = ""
                                                customError = null
                                            } else {
                                                customError = error
                                            }
                                        }
                                    }
                                },
                                enabled = !mutating && customUrl.isNotBlank(),
                            ) {
                                Text(stringResource(R.string.adblock_add))
                            }
                        }
                    }
                }
            }
            if (config.customLists.isEmpty()) {
                item(key = "custom_empty") {
                    HintRow(stringResource(R.string.adblock_custom_empty))
                }
            } else {
                itemsIndexed(config.customLists, key = { _, list -> list.id }) { index, list ->
                    FilterListRow(
                        title = list.title,
                        subtitle = list.url,
                        checked = list.enabled,
                        enabled = !mutating,
                        onCheckedChange = { enabled -> manager.setCustomEnabled(list.id, enabled) },
                        onDelete = { manager.removeCustomList(list.id) },
                        shape = rowShape(first = false, last = index == config.customLists.lastIndex),
                    )
                }
            }
            item(key = "apps_header") {
                SectionTitle(stringResource(R.string.external_apps), Modifier.padding(vertical = 8.dp))
            }
            item(key = "apps_hint") {
                HintRow(stringResource(R.string.external_apps_desc))
            }
            itemsIndexed(allowedApps, key = { _, app -> "app_${app.packageName}" }) { index, app ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = rowShape(index == 0, index == allowedApps.lastIndex),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppName(app, Modifier.weight(1f))
                        IconButton(onClick = { controller.externalApps.disallow(app.packageName) }) {
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = stringResource(R.string.delete),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
            item(key = "apps_add") {
                Button(onClick = { pickingApp = true }, modifier = Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.external_apps_add)) }
            }
            item(key = "exceptions_header") {
                SectionTitle(stringResource(R.string.adblock_exceptions), Modifier.padding(vertical = 8.dp))
            }
            if (exceptions.isEmpty()) {
                item(key = "exceptions_empty") {
                    HintRow(stringResource(R.string.adblock_exceptions_empty))
                }
            } else {
                itemsIndexed(exceptions, key = { _, site -> "exception_$site" }) { index, site ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = rowShape(index == 0, index == exceptions.lastIndex),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = site,
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            IconButton(onClick = { controller.removeAdblockException(site) }) {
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

    if (pickingApp) AppPicker(controller.externalApps) { pickingApp = false }
}

@Composable
private fun AppName(app: InstalledApp, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(
            text = app.label,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        // Several apps can share a name, so show which one this is.
        Text(
            text = app.packageName,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AppPicker(apps: ExternalApps, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val installed by produceState<List<InstalledApp>?>(null) {
        value = withContext(Dispatchers.IO) { apps.installed() }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.external_apps_add)) },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.external_apps_search)) },
                    shape = SmallShape,
                )
                Spacer(Modifier.height(8.dp))
                val list = installed
                if (list == null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else {
                    val shown = list.filter {
                        it.packageName !in apps.allowed &&
                            (it.label.contains(query.trim(), true) || it.packageName.contains(query.trim(), true))
                    }
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(shown, key = { it.packageName }) { app ->
                            AppName(
                                app = app,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        apps.allow(app.packageName)
                                        onDismiss()
                                    }
                                    .padding(vertical = 10.dp, horizontal = 4.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
    )
}

@Composable
fun SwitchCard(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    shape: Shape,
    enabled: Boolean = true,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            PovSwitch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
        }
    }
}

@Composable
internal fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(top = 8.dp, start = 4.dp),
    )
}

@Composable
private fun HintRow(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
    )
}

@Composable
private fun FilterListRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    shape: Shape,
    onDelete: (() -> Unit)? = null,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = if (onDelete != null) 4.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            PovSwitch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                enabled = enabled,
            )
            if (onDelete != null) {
                IconButton(onClick = onDelete, enabled = enabled) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = stringResource(R.string.adblock_remove_list),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}
