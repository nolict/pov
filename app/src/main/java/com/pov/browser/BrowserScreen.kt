package com.pov.browser

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.pov.browser.adblock.SiteKey
import com.pov.browser.core.PovCore
import kotlinx.coroutines.delay

private enum class Panel { Tabs, Downloads, History, Bookmarks, Site, Adblock }

@Composable
fun BrowserScreen() {
    val context = LocalContext.current
    val controller = remember {
        BrowserController(checkNotNull(context.findActivity()) { "Activity context required" })
    }
    var panel by remember { mutableStateOf<Panel?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var languagePickerOpen by remember { mutableStateOf(false) }
    var languagePickerOnSelect by remember { mutableStateOf<((String) -> Unit)?>(null) }
    var address by remember { mutableStateOf(controller.activeTab?.url.orEmpty()) }
    var editing by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val activeTab = controller.activeTab
    val homeSites by remember(controller) { derivedStateOf { controller.frequentlyVisited() } }

    DisposableEffect(controller) {
        onDispose { controller.dispose() }
    }

    LaunchedEffect(activeTab?.id, activeTab?.url) {
        if (!editing) address = displayAddress(activeTab)
    }

    fun clearInput() {
        editing = false
        focusManager.clearFocus()
        keyboard?.hide()
        address = displayAddress(controller.activeTab)
    }

    fun openUrl(url: String) {
        controller.navigate(url)
        address = if (url == HOME_PAGE) "" else url
        editing = false
        focusManager.clearFocus()
        keyboard?.hide()
        panel = null
    }

    fun navigate(input: String) {
        val trimmed = input.trim()
        openUrl(if (trimmed.isEmpty()) HOME_PAGE else PovCore.resolveAddress(trimmed))
    }

    val onHomeSearch: (String) -> Unit = remember { { input: String -> navigate(input) } }
    val onHomeOpen: (String) -> Unit = remember { { url: String -> openUrl(url) } }

    fun selectTab(id: Long) {
        controller.selectTab(id)
        clearInput()
        panel = null
    }

    fun newTab() {
        controller.newTab()
        clearInput()
    }

    BackHandler(enabled = panel == null && activeTab?.canGoBack == true) {
        controller.goBack()
    }
    BackHandler(enabled = panel != null) {
        panel = null
    }

    val currentUrl = activeTab?.url.orEmpty()
    val canBookmark = currentUrl.startsWith("http://") || currentUrl.startsWith("https://")
    val bookmarked = controller.bookmarks.any { it.url == currentUrl }
    val translation = controller.translationFor(activeTab?.id)
    val translationTarget = translation.targetLanguage.ifBlank { controller.translateTarget }
    val showTranslationBanner = canBookmark &&
        !translation.bannerDismissed &&
        (translation.phase == TranslationPhase.OFFERED ||
            translation.phase == TranslationPhase.TRANSLATING ||
            translation.phase == TranslationPhase.ERROR)
    val showTranslationNotice = canBookmark && translation.phase == TranslationPhase.TRANSLATED
    val adblockManager = controller.adblock
    val adblockPolicy = adblockManager.policy
    val currentSite = remember(currentUrl) { SiteKey.fromUrl(currentUrl) }
    val shieldVisible = canBookmark && currentSite != null
    val shieldExcepted = currentSite != null && adblockPolicy.isSiteExcepted(currentSite)
    val shieldReady = adblockManager.ready

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(
                    WindowInsets.systemBars
                        .union(WindowInsets.displayCutout)
                        .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                ),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        FrameLayout(ctx).also { container ->
                            controller.attachHost(container)
                        }
                    },
                )
                if (currentUrl == HOME_PAGE) {
                    HomePage(
                        sites = homeSites,
                        iconFor = { url -> controller.siteIconFor(url) },
                        onRequestIcon = { url -> controller.requestSiteIcon(url) },
                        onSearch = onHomeSearch,
                        onOpen = onHomeOpen,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (showTranslationBanner) {
                    TranslationBanner(
                        state = translation,
                        targetLanguage = translationTarget,
                        onTranslate = { controller.translateActiveTab() },
                        onRetry = { controller.retryTranslation() },
                        onRestore = { controller.restoreActiveTranslation() },
                        onDismiss = { controller.dismissTranslationBanner() },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
                            .padding(bottom = BOTTOM_BAR_DP.dp)
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .fillMaxWidth(),
                    )
                }
                if (showTranslationNotice) {
                    TranslationNoticeBar(
                        targetLanguage = translationTarget,
                        onShowOriginal = { controller.restoreActiveTranslation() },
                        onChangeLanguage = {
                            languagePickerOnSelect = { code -> controller.translateActiveTab(code) }
                            languagePickerOpen = true
                        },
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .fillMaxWidth(),
                    )
                }
            }
        }
        BrowserBar(
            modifier = Modifier.fillMaxSize(),
            tabCount = controller.tabs.size,
            address = address,
            onAddressChange = { address = it },
            onAddressFocus = { focused ->
                if (focused) {
                    editing = true
                } else {
                    editing = false
                    address = displayAddress(controller.activeTab)
                }
            },
            onGo = { navigate(address) },
            progress = activeTab?.progress ?: 0,
            loading = activeTab?.loading == true,
            onTabs = {
                clearInput()
                panel = Panel.Tabs
            },
            onNewTab = { newTab() },
            onMenuOpen = {
                clearInput()
                menuOpen = true
            },
            onShieldClick = {
                clearInput()
                panel = Panel.Site
            },
            shieldVisible = shieldVisible,
            shieldGlobalOff = !adblockPolicy.globalEnabled,
            shieldExcepted = shieldExcepted,
            shieldReady = shieldReady,
        )
        val blockedBar = Modifier
            .align(Alignment.BottomCenter)
            .padding(start = 16.dp, end = 16.dp, bottom = 80.dp)
            .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
        val appLink = controller.blockedAppLink
        val popup = controller.blockedPopup
        if (appLink != null) {
            BlockedBar(
                id = appLink.id,
                text = appLink.label?.let { stringResource(R.string.app_link_blocked, it) }
                    ?: stringResource(R.string.app_link_blocked_unknown),
                onOpen = controller::openBlockedAppLink,
                onTimeout = controller::dismissBlockedAppLink,
                modifier = blockedBar,
            )
        } else if (popup != null) {
            BlockedBar(
                id = popup.id,
                text = stringResource(R.string.popup_blocked, SiteKey.hostFromUrl(popup.url).orEmpty()),
                onOpen = controller::openBlockedPopup,
                onTimeout = controller::dismissBlockedPopup,
                modifier = blockedBar,
            )
        }
        val currentPanel = panel
        if (currentPanel != null) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.safeDrawing),
                ) {
                    when (currentPanel) {
                        Panel.Tabs -> TabsPanel(
                            controller = controller,
                            onClose = { panel = null },
                            onSelect = { id -> selectTab(id) },
                        )
                        Panel.Downloads -> DownloadsPanel(controller, onClose = { panel = null })
                        Panel.History -> HistoryPanel(
                            controller = controller,
                            onClose = { panel = null },
                            onOpen = { url -> openUrl(url) },
                        )
                        Panel.Bookmarks -> BookmarksPanel(
                            controller = controller,
                            onClose = { panel = null },
                            onOpen = { url -> openUrl(url) },
                        )
                        Panel.Site -> SiteProtectionPanel(
                            controller = controller,
                            onClose = { panel = null },
                        )
                        Panel.Adblock -> AdblockPanel(
                            controller = controller,
                            onClose = { panel = null },
                        )
                    }
                }
            }
        }
        controller.pendingDownload?.let { DownloadSheet(controller, it) }
        if (menuOpen) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) { detectTapGestures { menuOpen = false } },
            )
            BrowserMenu(
                canSwitchTab = controller.tabs.size > 1,
                canReload = currentUrl != HOME_PAGE,
                loading = activeTab?.loading == true,
                canBookmark = canBookmark,
                bookmarked = bookmarked,
                desktopMode = activeTab?.desktopMode == true,
                canTranslate = canBookmark,
                translated = translation.phase == TranslationPhase.TRANSLATED,
                translating = translation.phase == TranslationPhase.TRANSLATING,
                onNewTab = {
                    menuOpen = false
                    newTab()
                },
                onPrevTab = {
                    menuOpen = false
                    controller.switchTab(-1)
                    clearInput()
                },
                onNextTab = {
                    menuOpen = false
                    controller.switchTab(1)
                    clearInput()
                },
                onReload = {
                    menuOpen = false
                    if (activeTab?.loading == true) controller.stopLoading() else controller.reload()
                },
                onDownloads = {
                    menuOpen = false
                    panel = Panel.Downloads
                },
                onHistory = {
                    menuOpen = false
                    panel = Panel.History
                },
                onBookmarks = {
                    menuOpen = false
                    panel = Panel.Bookmarks
                },
                onAdblock = {
                    menuOpen = false
                    panel = Panel.Adblock
                },
                onBookmarkToggle = {
                    menuOpen = false
                    controller.toggleBookmark()
                },
                onDesktopToggle = {
                    menuOpen = false
                    controller.toggleDesktopMode()
                },
                onTranslate = {
                    menuOpen = false
                    controller.translateActiveTab()
                },
                onShowOriginal = {
                    menuOpen = false
                    controller.restoreActiveTranslation()
                },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 12.dp, bottom = 76.dp)
                    .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)),
            )
        }
        if (languagePickerOpen) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.safeDrawing),
                ) {
                    LanguagePickerPanel(
                        selectedCode = translationTarget,
                        onClose = {
                            languagePickerOpen = false
                            languagePickerOnSelect = null
                        },
                        onSelect = { code ->
                            val action = languagePickerOnSelect
                            languagePickerOpen = false
                            languagePickerOnSelect = null
                            action?.invoke(code)
                        },
                    )
                }
            }
        }
        BackHandler(enabled = menuOpen) { menuOpen = false }
        BackHandler(enabled = languagePickerOpen) {
            languagePickerOpen = false
            languagePickerOnSelect = null
        }
        BackHandler(enabled = controller.isFullscreen) { controller.exitFullscreen() }
    }
}

@Composable
private fun BlockedBar(
    id: Long,
    text: String,
    onOpen: () -> Unit,
    onTimeout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(id) {
        delay(BLOCKED_BAR_VISIBLE_MS)
        onTimeout()
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.inverseSurface,
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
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
            TextButton(onClick = onOpen) {
                Text(stringResource(R.string.open), color = MaterialTheme.colorScheme.inversePrimary)
            }
        }
    }
}

private const val BLOCKED_BAR_VISIBLE_MS = 6_000L

@Composable
private fun BrowserMenu(
    canSwitchTab: Boolean,
    canReload: Boolean,
    loading: Boolean,
    canBookmark: Boolean,
    bookmarked: Boolean,
    desktopMode: Boolean,
    canTranslate: Boolean,
    translated: Boolean,
    translating: Boolean,
    onNewTab: () -> Unit,
    onPrevTab: () -> Unit,
    onNextTab: () -> Unit,
    onReload: () -> Unit,
    onDownloads: () -> Unit,
    onHistory: () -> Unit,
    onBookmarks: () -> Unit,
    onAdblock: () -> Unit,
    onBookmarkToggle: () -> Unit,
    onDesktopToggle: () -> Unit,
    onTranslate: () -> Unit,
    onShowOriginal: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.width(264.dp),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 2.dp,
        shadowElevation = 6.dp,
    ) {
        Column(modifier = Modifier.padding(vertical = 8.dp)) {
            MenuActionRow(
                iconRes = R.drawable.ic_add,
                label = stringResource(R.string.new_tab),
                onClick = onNewTab,
            )
            MenuDivider()
            MenuActionRow(
                iconRes = R.drawable.ic_download,
                label = stringResource(R.string.downloads),
                onClick = onDownloads,
            )
            MenuActionRow(
                iconRes = R.drawable.ic_history,
                label = stringResource(R.string.history),
                onClick = onHistory,
            )
            MenuActionRow(
                iconRes = R.drawable.ic_bookmarks,
                label = stringResource(R.string.bookmarks),
                onClick = onBookmarks,
            )
            MenuActionRow(
                iconRes = R.drawable.ic_shield,
                label = stringResource(R.string.adblock_title),
                onClick = onAdblock,
            )
            MenuDivider()
            MenuActionRow(
                iconRes = R.drawable.ic_translate,
                label = stringResource(
                    when {
                        translated -> R.string.show_original
                        translating -> R.string.translating
                        else -> R.string.translate
                    },
                ),
                enabled = canTranslate && !translating,
                onClick = if (translated) onShowOriginal else onTranslate,
            )
            MenuActionRow(
                iconRes = R.drawable.ic_desktop,
                label = stringResource(R.string.desktop_mode),
                active = desktopMode,
                onClick = onDesktopToggle,
            )
            MenuDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ShortcutButton(
                    iconRes = R.drawable.ic_arrow_back,
                    label = stringResource(R.string.previous_tab),
                    enabled = canSwitchTab,
                    onClick = onPrevTab,
                )
                ShortcutButton(
                    iconRes = R.drawable.ic_arrow_forward,
                    label = stringResource(R.string.next_tab),
                    enabled = canSwitchTab,
                    onClick = onNextTab,
                )
                ShortcutButton(
                    iconRes = if (loading) R.drawable.ic_close else R.drawable.ic_refresh,
                    label = stringResource(if (loading) R.string.stop else R.string.reload),
                    enabled = canReload,
                    onClick = onReload,
                )
                ShortcutButton(
                    iconRes = if (bookmarked) R.drawable.ic_bookmark else R.drawable.ic_bookmark_border,
                    label = stringResource(
                        if (bookmarked) R.string.remove_bookmark else R.string.add_bookmark,
                    ),
                    enabled = canBookmark,
                    onClick = onBookmarkToggle,
                )
            }
        }
    }
}

@Composable
private fun BrowserBar(
    tabCount: Int,
    address: String,
    onAddressChange: (String) -> Unit,
    onAddressFocus: (Boolean) -> Unit,
    onGo: () -> Unit,
    progress: Int,
    loading: Boolean,
    onTabs: () -> Unit,
    onNewTab: () -> Unit,
    onMenuOpen: () -> Unit,
    onShieldClick: () -> Unit,
    shieldVisible: Boolean,
    shieldGlobalOff: Boolean,
    shieldExcepted: Boolean,
    shieldReady: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val imeInsets = WindowInsets.ime
    val navInsets = WindowInsets.navigationBars
    var fieldValue by remember { mutableStateOf(TextFieldValue(address)) }
    var addressFocused by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(address) {
        if (!addressFocused && fieldValue.text != address) {
            fieldValue = TextFieldValue(address, TextRange(address.length))
        }
    }
    Box(
        modifier = modifier,
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
                .graphicsLayer {
                    // Geser bar di layer GPU saja; layout (WebView) tidak ikut berubah tiap frame IME.
                    val ime = imeInsets.getBottom(this)
                    val nav = navInsets.getBottom(this)
                    translationY = -(ime - nav).coerceAtLeast(0).toFloat()
                }
                .padding(horizontal = 8.dp, vertical = 6.dp),
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                shape = CircleShape,
                color = scheme.surfaceContainer,
                tonalElevation = 2.dp,
                shadowElevation = 4.dp,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .clip(CircleShape)
                            .background(scheme.surfaceContainerHigh)
                            .drawBehind {
                                if (loading) {
                                    val fraction = (progress.coerceIn(0, 100) / 100f).coerceAtLeast(0.08f)
                                    drawRect(
                                        color = scheme.primary.copy(alpha = 0.16f),
                                        size = Size(size.width * fraction, size.height),
                                    )
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(start = 12.dp, end = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val secure = fieldValue.text.startsWith("https://")
                            Icon(
                                imageVector = if (secure) Icons.Filled.Lock else Icons.Filled.Search,
                                contentDescription = null,
                                tint = if (secure) scheme.primary else scheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                BasicTextField(
                                    value = fieldValue,
                                    onValueChange = {
                                        fieldValue = it
                                        onAddressChange(it.text)
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRequester(focusRequester)
                                        .onFocusChanged { state ->
                                            addressFocused = state.isFocused
                                            onAddressFocus(state.isFocused)
                                        },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface),
                                    cursorBrush = SolidColor(scheme.primary),
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Uri,
                                        imeAction = ImeAction.Go,
                                    ),
                                    keyboardActions = KeyboardActions(onGo = { onGo() }),
                                    decorationBox = { innerTextField ->
                                        Box(contentAlignment = Alignment.CenterStart) {
                                            if (fieldValue.text.isEmpty()) {
                                                Text(
                                                    text = stringResource(R.string.address_hint),
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = scheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            innerTextField()
                                        }
                                    },
                                )
                                if (!addressFocused) {
                                    Box(
                                        modifier = Modifier
                                            .matchParentSize()
                                            .pointerInput(Unit) {
                                                detectTapGestures {
                                                    fieldValue = fieldValue.copy(
                                                        selection = TextRange(0, fieldValue.text.length),
                                                    )
                                                    focusRequester.requestFocus()
                                                    keyboard?.show()
                                                }
                                            },
                                    )
                                }
                            }
                            if (shieldVisible) {
                                val shieldTint = when {
                                    shieldGlobalOff -> scheme.onSurfaceVariant.copy(alpha = 0.38f)
                                    shieldExcepted || !shieldReady -> scheme.onSurfaceVariant
                                    else -> scheme.primary
                                }
                                IconButton(
                                    onClick = onShieldClick,
                                    modifier = Modifier.size(34.dp),
                                ) {
                                    Icon(
                                        painter = painterResource(
                                            if (shieldGlobalOff || shieldExcepted) {
                                                R.drawable.ic_shield_off
                                            } else {
                                                R.drawable.ic_shield
                                            },
                                        ),
                                        contentDescription = stringResource(R.string.site_protection),
                                        tint = shieldTint,
                                        modifier = Modifier.size(19.dp),
                                    )
                                }
                            }
                            IconButton(
                                onClick = onMenuOpen,
                                modifier = Modifier.size(38.dp),
                            ) {
                                Icon(
                                    Icons.Filled.MoreVert,
                                    contentDescription = stringResource(R.string.menu),
                                    tint = scheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                    IconButton(
                        onClick = onNewTab,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            Icons.Filled.Add,
                            contentDescription = stringResource(R.string.new_tab),
                            tint = scheme.primary,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onTabs),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minWidth = 22.dp, minHeight = 20.dp)
                                .height(20.dp)
                                .border(2.dp, scheme.onSurfaceVariant, RoundedCornerShape(6.dp))
                                .padding(horizontal = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (tabCount > 99) "99+" else tabCount.toString(),
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShortcutButton(
    @DrawableRes iconRes: Int,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(48.dp),
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = label,
            tint = if (enabled) scheme.onSurfaceVariant else scheme.onSurface.copy(alpha = 0.32f),
            modifier = Modifier.size(24.dp),
        )
    }
}

@Composable
private fun MenuActionRow(
    @DrawableRes iconRes: Int,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    active: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val contentColor = when {
        !enabled -> scheme.onSurface.copy(alpha = 0.38f)
        active -> scheme.primary
        else -> scheme.onSurface
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(24.dp),
        )
        Spacer(Modifier.width(16.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (active) {
            Spacer(Modifier.weight(1f))
            Text(
                text = stringResource(R.string.active),
                style = MaterialTheme.typography.labelLarge,
                color = contentColor,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun MenuDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        thickness = 1.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
    )
}

private fun displayAddress(tab: BrowserTab?): String =
    tab?.url?.takeUnless { it == HOME_PAGE }.orEmpty()

private fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
