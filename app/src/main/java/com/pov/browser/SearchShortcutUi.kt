package com.pov.browser

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The words that search one site from the address bar. */
@Composable
fun SearchShortcutsPanel(controller: BrowserController, onClose: () -> Unit) {
    val search = controller.searchSuggestions
    var editing by remember { mutableStateOf<SearchShortcut?>(null) }
    var adding by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize()) {
        PanelHeader(title = stringResource(R.string.search_shortcuts), onClose = onClose)
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.search_shortcuts_desc, search.engine.label),
                modifier = Modifier.padding(horizontal = 4.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
            )
            SettingGroup {
                for (shortcut in search.shortcuts) {
                    SettingRowFrame(
                        Modifier.clickable(role = Role.Button, onClickLabel = stringResource(R.string.search_shortcut_edit)) { editing = shortcut },
                    ) {
                        SiteSearchIcon(controller, shortcut.template, shortcut.name, 24.dp)
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(shortcut.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                text = shortcut.prefix,
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(onClick = { search.saveShortcuts(search.shortcuts - shortcut) }) {
                            Icon(
                                painterResource(R.drawable.ic_delete),
                                contentDescription = stringResource(R.string.search_shortcut_delete, shortcut.name),
                                tint = scheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
                SettingRowFrame(Modifier.clickable(role = Role.Button) { adding = true }) {
                    Icon(painterResource(R.drawable.ic_add), contentDescription = null, tint = scheme.primary, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.width(16.dp))
                    Text(stringResource(R.string.search_shortcut_add), style = MaterialTheme.typography.bodyLarge, color = scheme.primary)
                }
            }
        }
    }
    if (adding || editing != null) {
        val old = editing
        ShortcutDialog(
            old = old,
            taken = search.shortcuts.filter { it != old }.map { it.prefix },
            onSave = { new ->
                search.saveShortcuts(if (old == null) search.shortcuts + new else search.shortcuts.map { if (it == old) new else it })
                adding = false
                editing = null
            },
            onDismiss = {
                adding = false
                editing = null
            },
        )
    }
}

@Composable
private fun ShortcutDialog(old: SearchShortcut?, taken: List<String>, onSave: (SearchShortcut) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(old?.name.orEmpty()) }
    var prefix by remember { mutableStateOf(old?.prefix.orEmpty()) }
    var address by remember { mutableStateOf(old?.template.orEmpty()) }
    val template = searchTemplate(address)
    val used = taken.any { it.equals(prefix, ignoreCase = true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (old == null) R.string.search_shortcut_add else R.string.search_shortcut_edit)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(stringResource(R.string.search_shortcut_name)) },
                    placeholder = { Text("Wikipedia") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
                    shape = SmallShape,
                )
                OutlinedTextField(
                    value = prefix,
                    // A space ends the prefix in the address bar.
                    onValueChange = { typed -> prefix = typed.filterNot { it.isWhitespace() }.take(20) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(stringResource(R.string.search_shortcut_prefix)) },
                    placeholder = { Text("w") },
                    isError = used,
                    supportingText = if (used) {
                        { Text(stringResource(R.string.search_shortcut_taken)) }
                    } else {
                        null
                    },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Next,
                    ),
                    shape = SmallShape,
                )
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.search_shortcut_address)) },
                    placeholder = { Text("https://en.wikipedia.org/w/index.php?search=%s") },
                    isError = address.isNotBlank() && template == null,
                    supportingText = { Text(stringResource(R.string.search_shortcut_address_desc)) },
                    maxLines = 3,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    shape = SmallShape,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { template?.let { onSave(SearchShortcut(prefix, name.trim(), it)) } },
                enabled = name.isNotBlank() && prefix.isNotEmpty() && !used && template != null,
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** The icon of the site at [url]; asked from the site itself when there is none yet. */
@Composable
internal fun SiteSearchIcon(controller: BrowserController, url: String, name: String, size: Dp) {
    if (shortAddress(url).startsWith("youtube.com/")) {
        // The one YouTube offers is only 16 pixels wide.
        Image(painterResource(R.drawable.ic_youtube), contentDescription = null, modifier = Modifier.size(size))
        return
    }
    LaunchedEffect(url) { controller.requestSiteIcon(url) }
    TabFavicon(controller.siteIconFor(url), isHome = false, title = name, size = size)
}
