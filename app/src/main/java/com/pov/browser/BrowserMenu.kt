package com.pov.browser

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pov.browser.adblock.SiteKey
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserMenu(
    controller: BrowserController,
    onNewTab: () -> Unit,
    onSwitchTab: (Int) -> Unit,
    onSite: () -> Unit,
    onDownloads: () -> Unit,
    onHistory: () -> Unit,
    onBookmarks: () -> Unit,
    onAdblock: () -> Unit,
    onClose: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState()
    val scope = rememberCoroutineScope()

    fun run(action: () -> Unit): () -> Unit = {
        action()
        scope.launch { sheetState.hide() }.invokeOnCompletion { onClose() }
    }

    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheetState, dragHandle = null) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PageRow(controller, ::run)
            ActionTiles(controller, ::run, onSite, onDownloads)
            val canSwitchTab = controller.tabs.size > 1
            Column(
                modifier = Modifier.clip(RoundedCornerShape(20.dp)),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                MenuRow(R.drawable.ic_add, stringResource(R.string.new_tab), run(onNewTab))
                MenuRow(
                    R.drawable.ic_arrow_back,
                    stringResource(R.string.previous_tab),
                    run { onSwitchTab(-1) },
                    enabled = canSwitchTab,
                )
                MenuRow(
                    R.drawable.ic_arrow_forward,
                    stringResource(R.string.next_tab),
                    run { onSwitchTab(1) },
                    enabled = canSwitchTab,
                )
                MenuRow(R.drawable.ic_history, stringResource(R.string.history), run(onHistory))
                MenuRow(R.drawable.ic_bookmarks, stringResource(R.string.bookmarks), run(onBookmarks))
                MenuRow(R.drawable.ic_shield, stringResource(R.string.adblock_title), run(onAdblock))
            }
        }
    }
}

@Composable
private fun PageRow(controller: BrowserController, run: (() -> Unit) -> () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val tab = controller.activeTab
    val url = tab?.url.orEmpty()
    val host = SiteKey.hostFromUrl(url)
    val loading = tab?.loading == true
    val bookmarked = controller.bookmarks.any { it.url == url }
    Surface(shape = CircleShape, color = scheme.surfaceContainerHigh) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PageButton(
                R.drawable.ic_arrow_back,
                stringResource(R.string.back),
                run(controller::goBack),
                enabled = tab?.canGoBack == true,
            )
            PageButton(
                R.drawable.ic_arrow_forward,
                stringResource(R.string.forward),
                run(controller::goForward),
                enabled = tab?.canGoForward == true,
            )
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (url.startsWith("https://")) {
                    Icon(
                        Icons.Filled.Lock,
                        contentDescription = stringResource(R.string.secure_connection),
                        tint = scheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    text = host ?: stringResource(R.string.home_title),
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            PageButton(
                if (bookmarked) R.drawable.ic_bookmark else R.drawable.ic_bookmark_border,
                stringResource(if (bookmarked) R.string.remove_bookmark else R.string.add_bookmark),
                run(controller::toggleBookmark),
                enabled = host != null,
            )
            PageButton(
                if (loading) R.drawable.ic_close else R.drawable.ic_refresh,
                stringResource(if (loading) R.string.stop else R.string.reload),
                run(if (loading) controller::stopLoading else controller::reload),
                enabled = url != HOME_PAGE,
            )
        }
    }
}

@Composable
private fun ActionTiles(
    controller: BrowserController,
    run: (() -> Unit) -> () -> Unit,
    onSite: () -> Unit,
    onDownloads: () -> Unit,
) {
    val tab = controller.activeTab
    val site = SiteKey.fromUrl(tab?.url)
    val adblock = controller.adblock
    val shielded = site != null && adblock.ready && adblock.policy.globalEnabled &&
        !adblock.policy.isSiteExcepted(site)
    val phase = controller.translationFor(tab?.id).phase
    val translated = phase == TranslationPhase.TRANSLATED
    val translating = phase == TranslationPhase.TRANSLATING
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionTile(
            iconRes = if (shielded || site == null) R.drawable.ic_shield else R.drawable.ic_shield_off,
            label = stringResource(R.string.menu_protection),
            onClick = run(onSite),
            enabled = site != null,
            active = shielded,
            modifier = Modifier.weight(1f),
        )
        ActionTile(
            iconRes = R.drawable.ic_translate,
            label = stringResource(
                when {
                    translated -> R.string.show_original
                    translating -> R.string.translating
                    else -> R.string.translate
                },
            ),
            onClick = run {
                if (translated) controller.restoreActiveTranslation() else controller.translateActiveTab()
            },
            enabled = site != null && !translating,
            active = translated,
            modifier = Modifier.weight(1f),
        )
        ActionTile(
            iconRes = R.drawable.ic_desktop,
            label = stringResource(R.string.desktop_mode),
            onClick = run(controller::toggleDesktopMode),
            active = tab?.desktopMode == true,
            modifier = Modifier.weight(1f),
        )
        ActionTile(
            iconRes = R.drawable.ic_download,
            label = stringResource(R.string.downloads),
            onClick = run(onDownloads),
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ActionTile(
    @DrawableRes iconRes: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    active: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val activeText = stringResource(R.string.active)
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .alpha(if (enabled) 1f else DISABLED_ALPHA)
            .semantics { if (active) stateDescription = activeText },
        shape = RoundedCornerShape(20.dp),
        color = if (active) scheme.primaryContainer else scheme.secondaryContainer,
        contentColor = if (active) scheme.onPrimaryContainer else scheme.onSecondaryContainer,
    ) {
        Column(
            modifier = Modifier
                .height(72.dp)
                .padding(horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
        ) {
            Icon(painterResource(iconRes), contentDescription = null, modifier = Modifier.size(22.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PageButton(
    @DrawableRes iconRes: Int,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean,
) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp)) {
        Icon(painterResource(iconRes), contentDescription = label, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun MenuRow(
    @DrawableRes iconRes: Int,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    Surface(shape = RoundedCornerShape(4.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .alpha(if (enabled) 1f else DISABLED_ALPHA)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(iconRes), contentDescription = null, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(18.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private const val DISABLED_ALPHA = 0.38f
