package com.pov.browser

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pov.browser.adblock.SiteKey
import kotlinx.coroutines.delay

private const val ACTION_BAR_VISIBLE_MS = 6_000L

/** Short messages about the page, one at a time. */
@Composable
internal fun PageNotices(controller: BrowserController, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val appLink = controller.appLinks.blocked
    val popup = controller.popups.blocked
    val openedTab = controller.openedTab
    val refused = controller.permissionPrompts.refused
    if (refused != null) {
        ActionBar(
            id = refused.ordinal.toLong(),
            text = stringResource(R.string.permission_refused, stringResource(refused.label)),
            action = stringResource(R.string.settings),
            onAction = {
                controller.permissionPrompts.dismissRefused()
                context.startActivity(appPermissionSettings(context))
            },
            onDismiss = controller.permissionPrompts::dismissRefused,
            modifier = modifier,
        )
    } else if (appLink != null) {
        ActionBar(
            id = appLink.id,
            text = appLink.label?.let { stringResource(R.string.app_link_blocked, it) }
                ?: stringResource(R.string.app_link_blocked_unknown),
            action = stringResource(R.string.open),
            onAction = controller.appLinks::openBlocked,
            onDismiss = controller.appLinks::dismissBlocked,
            modifier = modifier,
        )
    } else if (popup != null) {
        ActionBar(
            id = popup.id,
            text = stringResource(R.string.popup_blocked, SiteKey.hostFromUrl(popup.url).orEmpty()),
            action = stringResource(R.string.open),
            onAction = controller::openBlockedPopup,
            onDismiss = controller.popups::dismissBlocked,
            modifier = modifier,
        )
    } else if (openedTab != null) {
        ActionBar(
            id = openedTab,
            text = stringResource(R.string.tab_opened),
            action = stringResource(R.string.show_tab),
            onAction = controller::showOpenedTab,
            onDismiss = controller::dismissOpenedTab,
            modifier = modifier,
        )
    }
}

/** Lets the user swipe a message away to either side; a new [id] is a new message. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Dismissible(id: Any?, onDismiss: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    key(id) {
        SwipeToDismissBox(
            state = rememberSwipeToDismissBoxState(),
            backgroundContent = {},
            modifier = modifier.semantics {
                dismiss {
                    onDismiss()
                    true
                }
            },
            onDismiss = { onDismiss() },
        ) { content() }
    }
}

/** What a page needs from the user. */
@Composable
internal fun PageDialogs(controller: BrowserController, onOpenInIncognito: ((String) -> Unit)?) {
    controller.pageHold?.let { key(it) { PageHoldSheet(controller, it, onOpenInIncognito) } }
    controller.httpLogins.current?.let { key(it) { HttpLoginDialog(controller, it) } }
    controller.permissionPrompts.current?.let { key(it) { PermissionPromptDialog(controller, it) } }
    controller.fileRequest?.let { key(it) { FilePicker(controller, it) } }
    controller.downloadOffers.offered?.let { DownloadSheet(controller, it) }
    controller.blockedSite?.let { blocked ->
        key(blocked) {
            AlertDialog(
                onDismissRequest = controller::dismissBlockedSite,
                title = { Text(stringResource(R.string.site_blocked_title)) },
                text = { Text(stringResource(R.string.site_blocked_text, blocked.site)) },
                confirmButton = {
                    TextButton(onClick = controller::dismissBlockedSite) {
                        Text(stringResource(R.string.close))
                    }
                },
            )
        }
    }
}

/** A message that leaves by itself, by its action or by a swipe. */
@Composable
fun ActionBar(
    id: Long,
    text: String,
    action: String,
    onAction: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(id) {
        delay(ACTION_BAR_VISIBLE_MS)
        onDismiss()
    }
    Dismissible(id, onDismiss, modifier) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = GroupShape,
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shadowElevation = 4.dp,
        ) {
            Row(
                modifier = Modifier.padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = text,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                TextButton(onClick = onAction) {
                    Text(action)
                }
            }
        }
    }
}
