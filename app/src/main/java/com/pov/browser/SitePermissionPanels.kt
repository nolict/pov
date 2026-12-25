package com.pov.browser

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

internal fun hasAndroidPermission(context: Context, permission: SitePermission): Boolean =
    permission.android.isEmpty() || permission.android.any { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

internal fun appPermissionSettings(context: Context): Intent =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))

private fun siteName(origin: String): String = origin.removePrefix("https://")

/** Asks the user whether the site may use something, then Android if Pov itself may not yet. */
@Composable
fun PermissionPromptDialog(controller: BrowserController, prompt: PermissionPrompt) {
    val context = LocalContext.current
    var asking by remember { mutableStateOf(prompt.undecided.isNotEmpty()) }
    val android = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        controller.permissionPrompts.finish(prompt)
    }

    fun askAndroid() {
        val missing = prompt.wanted.filterNot { hasAndroidPermission(context, it) }.flatMap { it.android }
        if (missing.isEmpty()) controller.permissionPrompts.finish(prompt) else android.launch(missing.toTypedArray())
    }

    fun answer(answer: PermissionAnswer) {
        asking = false
        if (controller.permissionPrompts.answer(prompt, answer)) askAndroid()
    }

    if (!asking) {
        // Already allowed for the site: only Android still has to be asked.
        if (prompt.undecided.isEmpty()) LaunchedEffect(Unit) { askAndroid() }
        return
    }
    val names = prompt.undecided.sorted().map { stringResource(it.label).replaceFirstChar(Char::lowercase) }.joinToString(" & ")
    AlertDialog(
        onDismissRequest = { answer(PermissionAnswer.DISMISS) },
        title = { Text(stringResource(R.string.permission_ask, siteName(prompt.origin), names)) },
        text = if (SitePermission.PROTECTED_MEDIA in prompt.undecided) {
            { Text(stringResource(R.string.permission_protected_media_note)) }
        } else {
            null
        },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                TextButton(onClick = { answer(PermissionAnswer.ALLOW) }) { Text(stringResource(R.string.permission_allow)) }
                TextButton(onClick = { answer(PermissionAnswer.ONCE) }) { Text(stringResource(R.string.permission_once)) }
                TextButton(onClick = { answer(PermissionAnswer.BLOCK) }) { Text(stringResource(R.string.permission_block)) }
            }
        },
    )
}

/** Every permission of one site. */
@Composable
internal fun SitePermissionRows(controller: BrowserController, origin: String) {
    val choices = controller.sitePermissions.sites[origin].orEmpty()
    var picking by remember { mutableStateOf<SitePermission?>(null) }
    SettingGroup {
        for (permission in SitePermission.entries) {
            SettingRow(stringResource(permission.label), stringResource(choiceLabel(choices[permission])), { picking = permission })
        }
    }
    picking?.let { permission ->
        AlertDialog(
            onDismissRequest = { picking = null },
            title = { Text(stringResource(permission.label)) },
            text = {
                Column {
                    for (choice in listOf(null, true, false)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .selectable(choice == choices[permission], role = Role.RadioButton) {
                                    picking = null
                                    controller.setSitePermission(origin, permission, choice)
                                },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = choice == choices[permission], onClick = null)
                            Spacer(Modifier.width(14.dp))
                            Text(stringResource(choiceLabel(choice)), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { picking = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

private fun choiceLabel(allow: Boolean?): Int = when (allow) {
    null -> R.string.permission_ask_first
    true -> R.string.permission_allowed
    false -> R.string.permission_blocked
}

/** Every site with a remembered choice. */
@Composable
fun SitePermissionsPanel(controller: BrowserController, onClose: () -> Unit) {
    val origins = controller.sitePermissions.sites.keys.sortedBy(::siteName)
    Column(Modifier.fillMaxSize()) {
        PanelHeader(title = stringResource(R.string.site_permissions), onClose = onClose)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        ) {
            if (origins.isEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.site_permissions_empty),
                        modifier = Modifier.padding(4.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(origins, key = { it }) { origin ->
                Column(Modifier.padding(bottom = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = siteName(origin),
                            modifier = Modifier.weight(1f).padding(start = 4.dp),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        IconButton(onClick = { controller.forgetSitePermissions(origin) }) {
                            Icon(
                                painterResource(R.drawable.ic_delete),
                                contentDescription = stringResource(R.string.site_permissions_delete, siteName(origin)),
                            )
                        }
                    }
                    SitePermissionRows(controller, origin)
                }
            }
        }
    }
}
