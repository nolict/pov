package com.pov.browser

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import com.pov.browser.adblock.SiteKey
import com.pov.browser.extensions.ExtensionHost
import com.pov.browser.extensions.MenuPlace
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserMenu(
    controller: BrowserController,
    canInstall: Boolean,
    profile: BrowserProfile?,
    onProfiles: () -> Unit,
    onIncognito: (() -> Unit)? = null,
    onExitIncognito: (() -> Unit)? = null,
    incognitoActive: Boolean = false,
    onSite: () -> Unit,
    onDownloads: () -> Unit,
    onHistory: () -> Unit,
    onBookmarks: () -> Unit,
    onSettings: () -> Unit,
    onExtensions: () -> Unit,
    onClose: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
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
            SettingGroup {
                if (profile != null) ProfileMenuRow(profile, run(onProfiles))
                PageRow(controller, ::run)
            }
            val switches = pageSwitches(controller, ::run, onSite, onIncognito, onExitIncognito, incognitoActive)
            val install = Tile(
                iconRes = R.drawable.ic_install,
                label = stringResource(R.string.install_confirm),
                description = stringResource(R.string.install),
                onClick = run(controller::askInstall),
                enabled = controller.activeTab?.url.orEmpty().startsWith("https://"),
            )
            val actions = pageActions(controller, ::run)
            TileGroup(actions.take(3), if (canInstall) actions.drop(3) + install else actions.drop(3), switches)
            TileGroup(
                listOfNotNull(
                    Tile(R.drawable.ic_history, stringResource(R.string.history), run(onHistory)).takeIf { !controller.incognito },
                    Tile(R.drawable.ic_bookmarks, stringResource(R.string.bookmarks), run(onBookmarks)).takeIf { !controller.incognito },
                    Tile(R.drawable.ic_download, stringResource(R.string.downloads), run(onDownloads)),
                    Tile(R.drawable.ic_settings, stringResource(R.string.settings), run(onSettings)),
                ),
            )
            controller.extensions?.let { ExtensionTiles(it, ::run, onExtensions) }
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
    Surface(shape = InnerShape, color = scheme.surfaceContainerHigh) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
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
            if (!controller.incognito) {
                PageButton(
                    if (bookmarked) R.drawable.ic_bookmark else R.drawable.ic_bookmark_border,
                    stringResource(if (bookmarked) R.string.remove_bookmark else R.string.add_bookmark),
                    run(controller::toggleBookmark),
                    enabled = host != null,
                )
            }
            PageButton(
                if (loading) R.drawable.ic_close else R.drawable.ic_refresh,
                stringResource(if (loading) R.string.stop else R.string.reload),
                run(if (loading) controller::stopLoading else controller::reload),
                enabled = url != HOME_PAGE,
            )
        }
    }
}

/** What can be done with the open page. */
@Composable
private fun pageActions(controller: BrowserController, run: (() -> Unit) -> () -> Unit): List<Tile> {
    val tab = controller.activeTab
    val isPage = SiteKey.hostFromUrl(tab?.url) != null
    val phase = controller.translationFor(tab?.id).phase
    val translated = phase == TranslationPhase.TRANSLATED
    val translating = phase == TranslationPhase.TRANSLATING
    val translate = when {
        translated -> R.string.show_original
        translating -> R.string.translating
        else -> R.string.translate
    }
    return listOf(
        Tile(R.drawable.ic_find, stringResource(R.string.find_in_page), run(controller::openFind), isPage),
        Tile(R.drawable.ic_article, stringResource(R.string.reader_mode), run(controller::openReader), isPage),
        Tile(
            iconRes = R.drawable.ic_translate,
            label = stringResource(translate),
            onClick = run {
                if (translated) controller.restoreActiveTranslation() else controller.translateActiveTab()
            },
            enabled = isPage && !translating,
            active = true.takeIf { translated },
        ),
        Tile(R.drawable.ic_copy, stringResource(R.string.copy_link), run(controller::copyLink), isPage),
        Tile(R.drawable.ic_share, stringResource(R.string.share), run(controller::shareLink), isPage),
    )
}

/** What is on or off for the open page. */
@Composable
private fun pageSwitches(
    controller: BrowserController,
    run: (() -> Unit) -> () -> Unit,
    onSite: () -> Unit,
    onIncognito: (() -> Unit)?,
    onExitIncognito: (() -> Unit)?,
    incognitoActive: Boolean,
): List<Tile> {
    val tab = controller.activeTab
    val site = SiteKey.fromUrl(tab?.url)
    val adblock = controller.adblock
    val shielded = site != null && adblock.ready && adblock.policy.globalEnabled &&
        !adblock.policy.isSiteExcepted(site)
    val shield = if (shielded || site == null) R.drawable.ic_shield else R.drawable.ic_shield_off
    val incognito = stringResource(R.string.incognito)
    return listOfNotNull(
        Tile(shield, stringResource(R.string.menu_protection), run(onSite), site != null, shielded),
        Tile(
            iconRes = R.drawable.ic_desktop,
            label = stringResource(R.string.desktop_mode),
            onClick = run(controller::toggleDesktopMode),
            enabled = site != null,
            active = controller.isDesktopSite(tab?.url),
        ),
        when {
            controller.incognito ->
                Tile(R.drawable.ic_incognito, incognito, run { onExitIncognito?.invoke() }, onExitIncognito != null, active = true)
            onIncognito != null -> Tile(R.drawable.ic_incognito, incognito, run(onIncognito), active = incognitoActive)
            else -> null
        },
    )
}

@Composable
private fun ExtensionTiles(extensions: ExtensionHost, run: (() -> Unit) -> () -> Unit, onExtensions: () -> Unit) {
    val items = extensions.menuItems(MenuPlace.PAGE).map { (extension, item) ->
        Tile(
            iconRes = R.drawable.ic_extension,
            image = extensions.iconOf(extension),
            label = item.title,
            onClick = run { extensions.click(extension, item) },
            enabled = extensions.canClick(extension, item),
            description = "${item.title}, ${extension.manifest.name}",
        )
    }
    val all = items + Tile(R.drawable.ic_extension, stringResource(R.string.extensions), run(onExtensions))
    TileGroup(*all.chunked(4).toTypedArray())
}

/** [active] is null for something that is no switch. */
private class Tile(
    @param:DrawableRes val iconRes: Int,
    val label: String,
    val onClick: () -> Unit,
    val enabled: Boolean = true,
    val active: Boolean? = null,
    val description: String = label,
    /** Shown in its own colors instead of [iconRes]. */
    val image: ImageBitmap? = null,
)

/** Rows of tiles that look like one card. */
@Composable
private fun TileGroup(vararg rows: List<Tile>) {
    Column(verticalArrangement = Arrangement.spacedBy(GROUP_GAP)) {
        rows.forEachIndexed { y, row ->
            Row(horizontalArrangement = Arrangement.spacedBy(GROUP_GAP)) {
                row.forEachIndexed { x, tile ->
                    val top = y == 0
                    val bottom = y == rows.lastIndex
                    val start = x == 0
                    val end = x == row.lastIndex
                    TileButton(tile, top && start, top && end, bottom && start, bottom && end, Modifier.weight(1f))
                }
            }
        }
    }
}

/** The arguments tell which corners are corners of the group. A tile rounds itself while it is pressed or on. */
@Composable
private fun TileButton(tile: Tile, topStart: Boolean, topEnd: Boolean, bottomStart: Boolean, bottomEnd: Boolean, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val on = tile.active == true
    val round by animateFloatAsState(
        targetValue = if (pressed || on) 1f else 0f,
        animationSpec = spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow),
        label = "tile",
    )
    fun corner(outside: Boolean) = lerp(if (outside) 20.dp else 4.dp, 28.dp, round)
    val state = tile.active?.let { stringResource(if (it) R.string.active else R.string.inactive) }
    Surface(
        onClick = tile.onClick,
        enabled = tile.enabled,
        modifier = modifier.semantics { if (state != null) stateDescription = state },
        shape = RoundedCornerShape(corner(topStart), corner(topEnd), corner(bottomEnd), corner(bottomStart)),
        color = if (on) scheme.primaryContainer else scheme.surfaceContainerHigh,
        contentColor = if (on) scheme.onPrimaryContainer else scheme.onSurface,
        interactionSource = interaction,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 68.dp)
                // The card itself stays whole; only what is on it fades.
                .alpha(if (tile.enabled) 1f else DISABLED_ALPHA)
                .padding(horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
        ) {
            ExtensionIcon(tile.image, 22.dp, tile.iconRes)
            Text(
                text = tile.label,
                modifier = Modifier.semantics { contentDescription = tile.description },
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
internal fun MenuRow(
    @DrawableRes iconRes: Int,
    label: String,
    onClick: () -> Unit,
) {
    Surface(shape = InnerShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .clickable(role = Role.Button, onClick = onClick)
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
