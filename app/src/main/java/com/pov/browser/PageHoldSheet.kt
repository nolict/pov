package com.pov.browser

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pov.browser.adblock.SiteKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What can be done with the link or image the user holds. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PageHoldSheet(controller: BrowserController, hold: PageHold, onIncognito: ((String) -> Unit)?) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val menuPageUrl = hold.pageUrl?.takeIf { it.isNotBlank() } ?: controller.activeTab?.url.orEmpty()
    val extensionMenus = menuPageUrl
        .takeIf { it.isNotBlank() }
        ?.let { controller.extensions.menuItemsFor(it) }
        .orEmpty()

    fun run(action: () -> Unit): () -> Unit = {
        action()
        scope.launch { sheetState.hide() }.invokeOnCompletion { controller.dismissHold(hold) }
    }

    ModalBottomSheet(onDismissRequest = { controller.dismissHold(hold) }, sheetState = sheetState, dragHandle = null) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            hold.linkUrl?.let { url ->
                val web = SiteKey.hostFromUrl(url) != null
                LinkHeader(controller, url, hold.linkText)
                Actions {
                    if (web) {
                        ActionRow(R.drawable.ic_add, R.string.hold_open_tab, run { controller.openInBackground(hold, url) })
                        if (onIncognito != null) {
                            ActionRow(R.drawable.ic_incognito, R.string.hold_open_incognito, run { onIncognito(url) })
                        }
                    }
                    ActionRow(R.drawable.ic_copy, R.string.copy_link, run { controller.copyText(url, isLink = true) })
                    if (hold.linkText.isNotEmpty()) {
                        ActionRow(R.drawable.ic_article, R.string.hold_copy_text, run { controller.copyText(hold.linkText, isLink = false) })
                    }
                    ActionRow(R.drawable.ic_share, R.string.hold_share_link, run { controller.links.share(url, hold.linkText) })
                    if (web) ActionRow(R.drawable.ic_download, R.string.hold_download_link, run { controller.downloadLink(hold, url) })
                }
            }
            hold.imageUrl?.let { url ->
                val web = SiteKey.hostFromUrl(url) != null
                ImageHeader(hold, url)
                Actions {
                    if (web) {
                        ActionRow(R.drawable.ic_add, R.string.hold_open_image, run { controller.openInBackground(hold, url) })
                        ActionRow(R.drawable.ic_download, R.string.hold_download_image, run { controller.downloadImage(hold, url) })
                    }
                    ActionRow(R.drawable.ic_copy, R.string.hold_copy_image, run { controller.copyImage(hold) })
                    ActionRow(R.drawable.ic_share, R.string.hold_share_image, run { controller.shareImage(hold) })
                    if (web) ActionRow(R.drawable.ic_search, R.string.hold_search_image, run { controller.searchImage(hold, url) })
                }
            }
            if (extensionMenus.isNotEmpty()) {
                Actions {
                    extensionMenus.forEach { item ->
                        ActionRowText(
                            R.drawable.ic_extension,
                            item.title.ifBlank { stringResource(R.string.extensions) },
                            run { controller.extensions.runContextMenu(item.extensionId, item.id, menuPageUrl) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LinkHeader(controller: BrowserController, url: String, text: String) {
    var expanded by remember { mutableStateOf(false) }
    // Only a saved icon: looking it up would tell the icon service which link is held.
    LaunchedEffect(url) { controller.requestSiteIcon(url, fetch = false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SmallShape)
            .clickable(onClickLabel = stringResource(R.string.hold_show_address)) { expanded = !expanded }
            .padding(horizontal = 4.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TabFavicon(controller.siteIconFor(url), isHome = false, title = SiteKey.hostFromUrl(url) ?: url, size = 32.dp)
        Column(Modifier.weight(1f)) {
            if (text.isNotEmpty()) {
                Text(text, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Text(
                text = url,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (expanded) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ImageHeader(hold: PageHold, url: String) {
    val scheme = MaterialTheme.colorScheme
    val image by produceState<HeldImage?>(null, hold) { value = withContext(Dispatchers.IO) { hold.image?.get() } }
    val preview = image?.preview
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(SmallShape)
                .background(scheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            if (preview != null) {
                Image(preview.asImageBitmap(), contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                Icon(painterResource(R.drawable.ic_image), contentDescription = null, tint = scheme.onSurfaceVariant)
            }
        }
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.hold_image), style = MaterialTheme.typography.titleMedium)
            SiteKey.hostFromUrl(url)?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun Actions(content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = GroupShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(content = content)
    }
}

@Composable
private fun ActionRow(@DrawableRes icon: Int, @StringRes label: Int, onClick: () -> Unit) =
    ActionRowText(icon, stringResource(label), onClick)

@Composable
private fun ActionRowText(@DrawableRes icon: Int, label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 52.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp),
        )
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}
