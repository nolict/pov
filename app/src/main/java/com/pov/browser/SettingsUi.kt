package com.pov.browser

import android.app.LocaleConfig
import android.app.LocaleManager
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.LocaleList
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.util.Locale

@Composable
fun SettingsPanel(
    controller: BrowserController,
    onSearchShortcuts: () -> Unit,
    onAdblock: () -> Unit,
    onSitePermissions: () -> Unit,
    onClearData: () -> Unit,
    onLicenses: () -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val search = controller.searchSuggestions
    var pickingEngine by remember { mutableStateOf(false) }
    // These belong to Android and may have changed whenever the user comes back.
    var visits by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        visits++
        onPauseOrDispose { }
    }
    val defaultBrowser = remember(visits) { defaultBrowserName(context) }
    val dns = remember(visits) { privateDns(context) }
    val askDefault = rememberDefaultBrowserRequest(context)
    val updates = remember { AppUpdates.get(context) }
    val release = updates.release
    val previewText = when {
        !updates.preview -> stringResource(R.string.update_preview_desc)
        updates.loading -> stringResource(R.string.update_preview_loading)
        updates.failed -> stringResource(R.string.update_preview_failed)
        release != null -> stringResource(R.string.update_preview_on, release.tag)
        else -> stringResource(R.string.update_preview_desc)
    }

    Column(Modifier.fillMaxSize()) {
        PanelHeader(title = stringResource(R.string.settings), onClose = onClose)
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionTitle(stringResource(R.string.settings_general))
            SettingGroup {
                SettingRow(stringResource(R.string.default_browser), defaultBrowser ?: stringResource(R.string.default_browser_none), askDefault)
                SettingRow(stringResource(R.string.search_engine), search.engine.label, { pickingEngine = true })
                SettingRow(
                    stringResource(R.string.search_shortcuts),
                    search.shortcuts.joinToString { "${it.prefix} (${it.name})" }.ifEmpty { stringResource(R.string.search_shortcuts_none) },
                    onSearchShortcuts,
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) LanguageRow(visits)
            }
            SectionTitle(stringResource(R.string.settings_privacy))
            SettingGroup {
                SettingRow(
                    stringResource(R.string.adblock_title),
                    stringResource(if (controller.adblock.policy.globalEnabled) R.string.active else R.string.inactive),
                    onAdblock,
                )
                SettingRow(stringResource(R.string.site_permissions), stringResource(R.string.site_permissions_desc), onSitePermissions)
                SettingRow(
                    title = stringResource(R.string.search_suggestions),
                    value = if (search.available) {
                        stringResource(R.string.search_suggestions_desc, search.engine.label)
                    } else {
                        stringResource(R.string.search_suggestions_unavailable, search.engine.label)
                    },
                    checked = search.enabled && search.available,
                    enabled = search.available,
                    onCheckedChange = search::enable,
                )
                SettingRow(
                    stringResource(R.string.dns),
                    when (dns) {
                        null -> stringResource(R.string.dns_network)
                        "" -> stringResource(R.string.dns_automatic)
                        else -> dns
                    },
                    { open(context, Settings.ACTION_WIRELESS_SETTINGS) },
                )
                SettingRow(stringResource(R.string.clear_data), stringResource(R.string.clear_data_desc), onClearData)
            }
            SectionTitle(stringResource(R.string.settings_passwords))
            PasswordSettings(controller, visits)
            SectionTitle(stringResource(R.string.settings_about))
            SettingGroup {
                SettingRow(stringResource(R.string.version), remember { appVersion(context) }, onClick = null)
                SettingRow(
                    title = stringResource(R.string.update_preview),
                    value = previewText,
                    checked = updates.preview,
                    enabled = true,
                    onCheckedChange = updates::enablePreview,
                )
                SettingRow(stringResource(R.string.licenses), stringResource(R.string.licenses_desc), onLicenses)
            }
        }
    }
    if (pickingEngine) {
        ChoicePicker(
            title = stringResource(R.string.search_engine),
            choices = SearchEngine.entries.map { it to it.label },
            current = search.engine,
            onPick = { search.pick(it); pickingEngine = false },
            onDismiss = { pickingEngine = false },
        )
    }
}

/** The password manager is chosen in Android; [visits] changes when the user comes back from there. */
@Composable
private fun PasswordSettings(controller: BrowserController, visits: Int) {
    val context = LocalContext.current
    val managers = remember { PasswordManagers.get(context) }
    val app = remember(visits) { PasswordManagers.chosenApp(context) }
    SettingGroup {
        SettingRow(
            stringResource(R.string.password_manager),
            when (app) {
                null -> stringResource(R.string.password_manager_none)
                "" -> stringResource(R.string.password_manager_choose)
                else -> app
            },
            { open(context, Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE, Uri.parse("package:${context.packageName}"))) },
        )
        SettingRow(
            title = stringResource(R.string.fill_passwords),
            value = stringResource(R.string.fill_passwords_desc),
            checked = managers.fillPasswords,
            enabled = true,
            onCheckedChange = { managers.enableFill(it); controller.applyPasswordManagers() },
        )
        SettingRow(
            title = stringResource(R.string.passkeys),
            value = stringResource(if (managers.passkeysSupported) R.string.passkeys_desc else R.string.passkeys_unsupported),
            checked = managers.passkeys && managers.passkeysSupported,
            enabled = managers.passkeysSupported,
            onCheckedChange = { managers.enablePasskeys(it); controller.applyPasswordManagers() },
        )
    }
}

/** Android keeps the choice and offers the same one in its own settings; [visits] changes when the user comes back from there. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun LanguageRow(visits: Int) {
    val context = LocalContext.current
    val manager = remember { context.getSystemService(LocaleManager::class.java) }
    var picking by remember { mutableStateOf(false) }
    val chosen = remember(visits, picking) { manager.applicationLocales.takeUnless { it.isEmpty }?.get(0)?.language }
    val languages = remember {
        val supported = LocaleConfig(context).supportedLocales ?: LocaleList.getEmptyLocaleList()
        List(supported.size()) { supported[it] }
    }
    // Every language under its own name, so that it can be found from any other.
    val choices = listOf(null to stringResource(R.string.language_system)) +
        languages.map { it.language to it.getDisplayLanguage(it).replaceFirstChar { first -> first.titlecase(it) } }
    SettingRow(
        stringResource(R.string.language),
        choices.firstOrNull { it.first == chosen }?.second ?: Locale.forLanguageTag(chosen.orEmpty()).displayLanguage,
        { picking = true },
    )
    if (picking) {
        ChoicePicker(
            title = stringResource(R.string.language),
            choices = choices,
            current = chosen,
            onPick = { language ->
                manager.applicationLocales =
                    languages.firstOrNull { it.language == language }?.let { LocaleList(it) } ?: LocaleList.getEmptyLocaleList()
                picking = false
            },
            onDismiss = { picking = false },
        )
    }
}

/** Asks Android to make Pov the default browser; opens the system settings when it cannot ask. */
@Composable
internal fun rememberDefaultBrowserRequest(context: Context): () -> Unit {
    var askedAt by remember { mutableLongStateOf(0L) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        // Android refuses without showing anything after the user declined twice.
        val refusedAtOnce = SystemClock.elapsedRealtime() - askedAt < 500
        if (refusedAtOnce && !isDefaultBrowser(context)) open(context, Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
    }
    return {
        val request = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !isDefaultBrowser(context)) {
            context.getSystemService(RoleManager::class.java)
                ?.takeIf { it.isRoleAvailable(RoleManager.ROLE_BROWSER) }
                ?.createRequestRoleIntent(RoleManager.ROLE_BROWSER)
        } else {
            null
        }
        if (request == null) {
            open(context, Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
        } else {
            askedAt = SystemClock.elapsedRealtime()
            launcher.launch(request)
        }
    }
}

private fun open(context: Context, action: String) = open(context, Intent(action))

private fun open(context: Context, intent: Intent) {
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        context.startActivity(Intent(Settings.ACTION_SETTINGS))
    }
}

private fun defaultBrowser(context: Context) = context.packageManager.resolveActivity(
    Intent(Intent.ACTION_VIEW, Uri.parse("https://unclaimed.invalid/")).addCategory(Intent.CATEGORY_BROWSABLE),
    PackageManager.MATCH_DEFAULT_ONLY,
)

private fun isDefaultBrowser(context: Context): Boolean =
    defaultBrowser(context)?.activityInfo?.packageName == context.packageName

/** Null when Android would ask which app to use. */
private fun defaultBrowserName(context: Context): String? {
    val info = defaultBrowser(context) ?: return null
    if (context.packageManager.getLaunchIntentForPackage(info.activityInfo.packageName) == null) return null
    return info.activityInfo.applicationInfo.loadLabel(context.packageManager).toString()
}

/** The server of Android's Private DNS, empty when Android found one by itself, null when names are looked up openly. */
private fun privateDns(context: Context): String? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
    val network = context.getSystemService(ConnectivityManager::class.java)
    val link = network.getLinkProperties(network.activeNetwork) ?: return null
    return link.privateDnsServerName ?: "".takeIf { link.isPrivateDnsActive }
}

internal fun appVersion(context: Context): String =
    context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()

@Composable
internal fun PovSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, enabled: Boolean = true) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        thumbContent = if (checked) {
            { Icon(painterResource(R.drawable.ic_check), contentDescription = null, modifier = Modifier.size(SwitchDefaults.IconSize)) }
        } else {
            null
        },
    )
}

@Composable
internal fun SettingGroup(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier.clip(GroupShape),
        verticalArrangement = Arrangement.spacedBy(GROUP_GAP),
    ) { content() }
}

@Composable
internal fun SettingRow(title: String, value: String, onClick: (() -> Unit)?) {
    SettingRowFrame(if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick)) {
        SettingText(title, value, Modifier.weight(1f))
    }
}

@Composable
internal fun SettingRow(title: String, value: String, checked: Boolean, enabled: Boolean, onCheckedChange: (Boolean) -> Unit) {
    SettingRowFrame(Modifier.toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)) {
        SettingText(title, value, Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        PovSwitch(checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
internal fun SettingRowFrame(action: Modifier, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Surface(shape = InnerShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(
            modifier = action
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

@Composable
private fun SettingText(title: String, value: String, modifier: Modifier) {
    Column(modifier) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun <T> ChoicePicker(
    title: String,
    choices: List<Pair<T, String>>,
    current: T,
    onPick: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for ((choice, label) in choices) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .selectable(choice == current, role = Role.RadioButton) { onPick(choice) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = choice == current, onClick = null)
                        Spacer(Modifier.width(14.dp))
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun ClearDataPanel(profiles: Profiles, onClear: (ClearChoice) -> Unit, onClose: () -> Unit) {
    var choice by remember { mutableStateOf(ClearChoice()) }
    var confirming by remember { mutableStateOf(false) }
    val several = profiles.list.profiles.size > 1
    Column(Modifier.fillMaxSize()) {
        PanelHeader(title = stringResource(R.string.clear_data), onClose = onClose)
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SettingGroup {
                CheckRow(R.string.clear_history, null, choice.history) { choice = choice.copy(history = it) }
                CheckRow(R.string.clear_web_data, R.string.clear_web_data_desc, choice.webData) { choice = choice.copy(webData = it) }
                CheckRow(R.string.clear_tabs, null, choice.tabs) { choice = choice.copy(tabs = it) }
                CheckRow(R.string.clear_bookmarks, null, choice.bookmarks) { choice = choice.copy(bookmarks = it) }
                CheckRow(R.string.clear_downloads, R.string.clear_downloads_desc, choice.downloads) { choice = choice.copy(downloads = it) }
            }
            if (several) {
                SettingGroup {
                    SettingRow(
                        title = stringResource(R.string.clear_all_profiles),
                        value = if (choice.allProfiles) {
                            profiles.list.profiles.joinToString { it.name }
                        } else {
                            stringResource(R.string.clear_one_profile, profiles.list.active.name)
                        },
                        checked = choice.allProfiles,
                        enabled = true,
                        onCheckedChange = { choice = choice.copy(allProfiles = it) },
                    )
                }
            }
            Button(
                onClick = { confirming = true },
                enabled = choice.any,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) { Text(stringResource(R.string.clear_data_button)) }
        }
    }
    if (confirming) {
        val names = if (choice.allProfiles) profiles.list.profiles else listOf(profiles.list.active)
        val lost = listOfNotNull(
            R.string.clear_history.takeIf { choice.history },
            R.string.clear_web_data.takeIf { choice.webData },
            R.string.clear_tabs.takeIf { choice.tabs },
            R.string.clear_bookmarks.takeIf { choice.bookmarks },
            R.string.clear_downloads.takeIf { choice.downloads },
        ).map { stringResource(it) }
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(R.string.clear_data_title)) },
            text = {
                Text(
                    stringResource(R.string.clear_data_text, names.joinToString { it.name }) +
                        lost.joinToString("") { "\n- $it" } + "\n\n" + stringResource(R.string.clear_data_final),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirming = false
                    onClear(choice)
                }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun CheckRow(title: Int, detail: Int?, checked: Boolean, onChange: (Boolean) -> Unit) {
    SettingRowFrame(Modifier.toggleable(checked, role = Role.Checkbox, onValueChange = onChange)) {
        Checkbox(checked = checked, onCheckedChange = null)
        Spacer(Modifier.width(16.dp))
        if (detail == null) {
            Text(stringResource(title), style = MaterialTheme.typography.bodyLarge)
        } else {
            SettingText(stringResource(title), stringResource(detail), Modifier.weight(1f))
        }
    }
}

/** One row of the tables in the NOTICE files. */
internal data class License(val component: String, val source: String, val license: String)

internal fun parseLicenses(notice: String): List<License> = notice.lineSequence()
    .filter { it.startsWith("| ") && !it.startsWith("| Component ") }
    .map { line -> line.trim('|', ' ').split(" | ").map { it.replace("`", "").trim() } }
    .filter { it.size == 3 }
    .map { (component, source, license) -> License(component, source, license) }
    .toList()

@Composable
fun LicensesPanel(onClose: () -> Unit) {
    val context = LocalContext.current
    val licenses = remember {
        listOf("adblock/NOTICE.md", "reader/NOTICE.md").flatMap { file ->
            parseLicenses(context.assets.open(file).bufferedReader().use { it.readText() })
        }
    }
    Column(Modifier.fillMaxSize()) {
        PanelHeader(title = stringResource(R.string.licenses), onClose = onClose)
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(licenses) { item ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = GroupShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(item.component, style = MaterialTheme.typography.bodyMedium)
                        Text(item.license, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        Text(item.source, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
