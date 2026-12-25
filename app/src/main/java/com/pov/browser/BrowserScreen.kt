package com.pov.browser

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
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
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import com.pov.browser.adblock.SiteKey
import androidx.lifecycle.compose.LifecycleStartEffect
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

private enum class Panel(val parent: Panel? = null) {
    Downloads,
    History,
    Bookmarks,
    Extensions,
    Site,
    Settings,
    SearchShortcuts(Settings),
    Adblock(Settings),
    SitePermissions(Settings),
    ClearData(Settings),
    Licenses(Settings),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BrowserScreen(
    profiles: Profiles,
    profile: BrowserProfile,
    controller: BrowserController,
    link: String?,
    onLinkOpened: () -> Unit,
    incognitoActive: Boolean = false,
    onSwitchProfile: (BrowserProfile, () -> Unit) -> Unit,
    onEnterIncognito: (() -> Unit)? = null,
    onOpenInIncognito: ((String) -> Unit)? = null,
    onShowIncognito: (() -> Unit)? = null,
    onShowNormal: (() -> Unit)? = null,
    onLeaveIncognito: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val activity = remember { checkNotNull(context.findActivity()) { "Activity context required" } }
    // The controller outlives this screen while the other tab stack is shown.
    DisposableEffect(controller) {
        controller.onNoTabs = onLeaveIncognito
        onDispose {
            controller.deckOpen = false
            controller.onNoTabs = null
        }
    }
    LifecycleStartEffect(controller) {
        controller.onVisible()
        onStopOrDispose { controller.onHidden() }
    }
    var pageHost by remember { mutableStateOf<PageFrame?>(null) }
    var panel by remember { mutableStateOf<Panel?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var profilesOpen by remember { mutableStateOf(false) }
    var addingProfile by remember { mutableStateOf(false) }
    var confirmLeaveIncognito by remember { mutableStateOf(false) }
    var siteToClear by remember { mutableStateOf<String?>(null) }
    var languagePickerOpen by remember { mutableStateOf(false) }
    var languagePickerOnSelect by remember { mutableStateOf<((String) -> Unit)?>(null) }
    var address by remember { mutableStateOf(controller.activeTab?.url.orEmpty()) }
    var editing by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val motion = remember { TabMotion(controller, scope) }
    LaunchedEffect(motion) {
        delay(DECK_PREPARE_MS)
        motion.deckPrepared = true
    }
    val activeTab = controller.activeTab
    val barTab = motion.currentTab
    val recent by remember(controller) { derivedStateOf { controller.history.take(10) } }

    LaunchedEffect(barTab?.id, barTab?.url) {
        if (!editing) address = displayAddress(barTab)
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
        openUrl(if (trimmed.isEmpty()) HOME_PAGE else controller.resolve(trimmed))
    }

    val addressFocus = remember { FocusRequester() }
    val onHomeOpen: (String) -> Unit = remember { { url: String -> openUrl(url) } }

    fun selectTab(id: Long) {
        motion.closeDeck(id)
        clearInput()
    }

    fun newTab() {
        motion.openNewTab(clear = !editing)
        clearInput()
    }

    // A link that another app sent.
    LaunchedEffect(link) {
        if (link == null) return@LaunchedEffect
        controller.exitFullscreen()
        controller.closeReader()
        controller.newTab(link)
        if (motion.open) motion.closeDeck(controller.activeTabId)
        panel = null
        menuOpen = false
        profilesOpen = false
        addingProfile = false
        clearInput()
        onLinkOpened()
    }

    BackHandler(enabled = panel == null && !motion.open && controller.canStepBack()) {
        controller.goBack()
    }
    KeepPlayingOnBack(controller)
    BackHandler(enabled = controller.find != null) { controller.closeFind() }
    BackHandler(enabled = motion.open) { if (motion.organizing) motion.stopOrganizing() else motion.closeDeck() }
    BackHandler(enabled = panel != null) {
        panel = panel?.parent
    }

    val currentUrl = activeTab?.url.orEmpty()
    val canBookmark = currentUrl.startsWith("http://") || currentUrl.startsWith("https://")
    val translation = controller.translationFor(activeTab?.id)
    val translationTarget = translation.targetLanguage.ifBlank { controller.translateTarget }
    val showTranslationBanner = canBookmark && !translation.bannerDismissed &&
        (translation.phase == TranslationPhase.OFFERED ||
            translation.phase == TranslationPhase.TRANSLATING ||
            translation.phase == TranslationPhase.ERROR)
    val showTranslationNotice = canBookmark && !translation.bannerDismissed && translation.phase == TranslationPhase.TRANSLATED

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
                        .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                        .union(WindowInsets.navigationButtons.only(WindowInsetsSides.Bottom)),
                ),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    // Matches must not end up behind the keyboard. The target, as resizing a page on every frame is slow.
                    .then(if (controller.find != null) Modifier.windowInsetsPadding(WindowInsets.imeAnimationTarget) else Modifier),
            ) {
                val home: @Composable () -> Unit = {
                    HomePage(
                        profile = profile,
                        profiles = if (profiles.supported) profiles.list.profiles else emptyList(),
                        recent = recent,
                        iconFor = { url -> controller.siteIconFor(url) },
                        onRequestIcon = { url -> controller.requestSiteIcon(url) },
                        onOpen = onHomeOpen,
                        modifier = Modifier.fillMaxSize(),
                        onSwitch = { onSwitchProfile(it) {} },
                        onProfiles = { profilesOpen = true },
                        onAddProfile = { addingProfile = true },
                        onHistory = { panel = Panel.History },
                    )
                }
                val picture: @Composable (BrowserTab) -> Unit = { tab ->
                    if (tab.url == HOME_PAGE) home() else TabPreview(controller, tab, Modifier.fillMaxSize())
                }
                // Above the invisible page once the deck is at rest, or the page would take its touches.
                val deckOnTop = motion.open && !motion.pageVisible
                DeckLayer(
                    controller = controller,
                    motion = motion,
                    onSelect = ::selectTab,
                    home = home,
                    modifier = Modifier.fillMaxSize().zIndex(if (deckOnTop) 1f else 0f),
                )
                motion.neighbour?.let { tab ->
                    Box(Modifier.fillMaxSize().graphicsLayer(motion::neighbourLayer)) { picture(tab) }
                }
                if (motion.deckVisible && (motion.pageVisible || motion.shieldHeld)) {
                    // The page is still drawn over the deck: touches belong to the deck already.
                    Box(Modifier.fillMaxSize().zIndex(1f).deckShield(motion, ::selectTab))
                }
                Box(Modifier.fillMaxSize().graphicsLayer(motion::pageLayer)) {
                    // Not the gesture bar while the keyboard of the page search covers it.
                    val gestureBar = WindowInsets.navigationBars.exclude(WindowInsets.navigationButtons)
                        .let { if (controller.find != null) it.exclude(WindowInsets.imeAnimationTarget) else it }
                    val barSpace = with(LocalDensity.current) { BOTTOM_BAR_DP.dp.roundToPx() + gestureBar.getBottom(this) }
                    val watched = currentUrl != HOME_PAGE && !motion.deckVisible && !controller.isFullscreen && !controller.inSmallWindow
                    LaunchedEffect(controller, controller.activeTabId, watched, barSpace) {
                        if (watched) controller.watchAddressBar(barSpace)
                    }
                    AndroidView(
                        // Left out, not transparent: a clipped WebView is rendered even then, for every frame of the deck.
                        modifier = Modifier.fillMaxSize().drawWithContent { if (motion.pageVisible && !motion.pageCovered) drawContent() },
                        update = {
                            it.barSpace = barSpace
                            // The small window has no address bar.
                            it.setPadding(0, 0, 0, if (controller.pageEndsAboveBar && !controller.inSmallWindow) barSpace else 0)
                        },
                        factory = { ctx ->
                            PageFrame(ctx).also { container ->
                                controller.attachHost(container)
                                pageHost = container
                            }
                        },
                    )
                    if (currentUrl == HOME_PAGE) {
                        home()
                    }
                    motion.cover?.let { tab ->
                        Box(Modifier.fillMaxSize().graphicsLayer(motion::coverLayer)) { picture(tab) }
                    }
                    if (!controller.inSmallWindow) Column(
                        modifier = Modifier.align(Alignment.TopCenter).padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PageNotices(controller)
                        if (showTranslationBanner) {
                            Dismissible(listOf(activeTab?.id, translation.phase), controller::dismissTranslationBanner) {
                                TranslationBanner(
                                    state = translation,
                                    targetLanguage = translationTarget,
                                    onTranslate = { controller.translateActiveTab() },
                                    onRetry = { controller.retryTranslation() },
                                    onRestore = { controller.restoreActiveTranslation() },
                                    onDismiss = { controller.dismissTranslationBanner() },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                        if (showTranslationNotice) {
                            Dismissible(listOf(activeTab?.id, translation.phase), controller::dismissTranslationBanner) {
                                TranslationNoticeBar(
                                    targetLanguage = translationTarget,
                                    onShowOriginal = { controller.restoreActiveTranslation() },
                                    onChangeLanguage = {
                                        languagePickerOnSelect = { code -> controller.translateActiveTab(code) }
                                        languagePickerOpen = true
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        }
        val pageShown = panel == null && controller.reader == null && !motion.deckVisible && !languagePickerOpen && !controller.isFullscreen && currentUrl != HOME_PAGE
        SideEffect { controller.pageInFront = pageShown && !menuOpen && !profilesOpen }
        // Only the video fits into the small window.
        if (controller.inSmallWindow) return@Box
        StatusBarBackground(activity.window)
        AddressBarBackground(activity.window, pageHost.takeIf { pageShown && controller.pageEndsAboveBar })
        DeckChrome(
            controller = controller,
            motion = motion,
            onNewTab = ::newTab,
            modifier = Modifier.fillMaxSize().zIndex(if (motion.open) 1f else 0f),
        )
        val find = controller.find
        if (find != null && !controller.isFullscreen) FindBar(controller, find, Modifier.align(Alignment.BottomCenter))
        if (find == null) BrowserBar(
            controller = controller,
            focusRequester = addressFocus,
            onSuggestion = { row ->
                if (row.tabId != null) {
                    controller.selectTab(row.tabId)
                    clearInput()
                } else {
                    openUrl(row.url)
                }
            },
            onDismiss = ::clearInput,
            motion = motion,
            modifier = Modifier.fillMaxSize(),
            // With one profile there is nothing to tell apart.
            profile = profile.takeIf { profiles.list.profiles.size > 1 && !profile.incognito },
            incognito = controller.incognito,
            normalProfile = profiles.list.active,
            onShowNormalTabs = onShowNormal,
            onShowIncognitoTabs = onShowIncognito,
            tabCount = controller.tabs.size,
            address = address,
            favicon = controller.siteIconFor(barTab?.url.orEmpty()),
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
                val clear = !editing
                clearInput()
                motion.openDeck(clear = clear)
            },
            onNewTab = { newTab() },
            onMenuOpen = {
                clearInput()
                menuOpen = true
            },
        )
        SlidingPanel(panel) { currentPanel ->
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
                        Panel.Extensions -> ExtensionsPanel(
                            controller = controller,
                            onClose = { panel = null },
                        )
                        Panel.Site -> SiteSettingsPanel(
                            controller = controller,
                            onClearData = { siteToClear = it },
                            onClose = { panel = null },
                        )
                        Panel.Settings -> SettingsPanel(
                            controller = controller,
                            onSearchShortcuts = { panel = Panel.SearchShortcuts },
                            onAdblock = { panel = Panel.Adblock },
                            onSitePermissions = { panel = Panel.SitePermissions },
                            onClearData = { panel = Panel.ClearData },
                            onLicenses = { panel = Panel.Licenses },
                            onClose = { panel = null },
                        )
                        Panel.SearchShortcuts -> SearchShortcutsPanel(controller, onClose = { panel = Panel.Settings })
                        Panel.Adblock -> AdblockPanel(
                            controller = controller,
                            onClose = { panel = Panel.Settings },
                        )
                        Panel.SitePermissions -> SitePermissionsPanel(controller, onClose = { panel = Panel.Settings })
                        Panel.ClearData -> {
                            val done = stringResource(R.string.clear_data_done)
                            ClearDataPanel(
                                profiles = profiles,
                                onClear = { choice ->
                                    controller.clearData(choice, profiles) { Toast.makeText(context, done, Toast.LENGTH_SHORT).show() }
                                    panel = null
                                },
                                onClose = { panel = Panel.Settings },
                            )
                        }
                        Panel.Licenses -> LicensesPanel(onClose = { panel = Panel.Settings })
                    }
                }
            }
        }
        SlidingPanel(controller.reader) { article ->
            Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                    ReaderPanel(
                        controller = controller,
                        article = article,
                        onClose = controller::closeReader,
                        onOpen = { url ->
                            controller.closeReader()
                            openUrl(url)
                        },
                    )
                }
            }
        }
        BackHandler(enabled = controller.reader != null, onBack = controller::closeReader)
        PageDialogs(controller, onOpenInIncognito)
        controller.installRequest?.let { key(it) { InstallDialog(controller, it, profiles.shortcuts, profile.id) } }
        if (menuOpen) {
            BrowserMenu(
                controller = controller,
                canInstall = !profile.incognito && profiles.shortcuts.canPin,
                profile = profile.takeIf { profiles.supported && !profile.incognito },
                onProfiles = { profilesOpen = true },
                onIncognito = onEnterIncognito,
                incognitoActive = incognitoActive,
                onExitIncognito = if (onLeaveIncognito != null) {
                    { confirmLeaveIncognito = true }
                } else {
                    null
                },
                onSite = { panel = Panel.Site },
                onDownloads = { panel = Panel.Downloads },
                onHistory = { panel = Panel.History },
                onBookmarks = { panel = Panel.Bookmarks },
                onExtensions = { panel = Panel.Extensions },
                onSettings = { panel = Panel.Settings },
                onClose = { menuOpen = false },
            )
        }
        if (profilesOpen) {
            ProfileSheet(
                profiles = profiles,
                onSwitch = onSwitchProfile,
                onClose = { profilesOpen = false },
                onIncognito = onEnterIncognito,
                incognitoActive = incognitoActive,
            )
        }
        if (addingProfile) ProfileDialog(profiles, null, onSwitchProfile) { addingProfile = false }
        if (confirmLeaveIncognito) {
            AlertDialog(
                onDismissRequest = { confirmLeaveIncognito = false },
                title = { Text(stringResource(R.string.incognito_exit_title)) },
                text = { Text(stringResource(R.string.incognito_exit_text)) },
                confirmButton = {
                    TextButton(onClick = {
                        confirmLeaveIncognito = false
                        onLeaveIncognito?.invoke()
                    }) { Text(stringResource(R.string.incognito_exit), color = MaterialTheme.colorScheme.error) }
                },
                dismissButton = {
                    TextButton(onClick = { confirmLeaveIncognito = false }) {
                        Text(stringResource(R.string.cancel))
                    }
                },
            )
        }
        siteToClear?.let { site ->
            val done = stringResource(R.string.site_data_cleared, site)
            AlertDialog(
                onDismissRequest = { siteToClear = null },
                title = { Text(stringResource(R.string.clear_site_data_title, site)) },
                text = { Text(stringResource(R.string.clear_site_data_text)) },
                confirmButton = {
                    TextButton(onClick = {
                        siteToClear = null
                        controller.clearSiteData(site) { Toast.makeText(context, done, Toast.LENGTH_SHORT).show() }
                    }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
                },
                dismissButton = {
                    TextButton(onClick = { siteToClear = null }) { Text(stringResource(R.string.cancel)) }
                },
            )
        }
        SlidingPanel(Unit.takeIf { languagePickerOpen }) {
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
        BackHandler(enabled = languagePickerOpen) {
            languagePickerOpen = false
            languagePickerOnSelect = null
        }
        BackHandler(enabled = controller.isFullscreen) { controller.exitFullscreen() }
    }
}

/** Leaving Pov with the back button must not close the page that plays. */
@Composable
internal fun KeepPlayingOnBack(controller: BrowserController) {
    val activity = LocalContext.current.findActivity()
    BackHandler(enabled = controller.hasMedia && !controller.canStepBack()) { activity?.moveTaskToBack(true) }
}

/** Short messages about the page, one at a time. */
@Composable
internal fun PageNotices(controller: BrowserController, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val appLink = controller.blockedAppLink
    val popup = controller.blockedPopup
    val openedTab = controller.openedTab
    val refused = controller.refusedPermission
    if (refused != null) {
        ActionBar(
            id = refused.ordinal.toLong(),
            text = stringResource(R.string.permission_refused, stringResource(refused.label)),
            action = stringResource(R.string.settings),
            onAction = {
                controller.dismissRefusedPermission()
                context.startActivity(appPermissionSettings(context))
            },
            onDismiss = controller::dismissRefusedPermission,
            modifier = modifier,
        )
    } else if (appLink != null) {
        ActionBar(
            id = appLink.id,
            text = appLink.label?.let { stringResource(R.string.app_link_blocked, it) }
                ?: stringResource(R.string.app_link_blocked_unknown),
            action = stringResource(R.string.open),
            onAction = controller::openBlockedAppLink,
            onDismiss = controller::dismissBlockedAppLink,
            modifier = modifier,
        )
    } else if (popup != null) {
        ActionBar(
            id = popup.id,
            text = stringResource(R.string.popup_blocked, SiteKey.hostFromUrl(popup.url).orEmpty()),
            action = stringResource(R.string.open),
            onAction = controller::openBlockedPopup,
            onDismiss = controller::dismissBlockedPopup,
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
private fun Dismissible(id: Any?, onDismiss: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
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
    controller.httpLogin?.let { key(it) { HttpLoginDialog(controller, it) } }
    controller.permissionPrompt?.let { key(it) { PermissionPromptDialog(controller, it) } }
    controller.fileRequest?.let { key(it) { FilePicker(controller, it) } }
    controller.pendingDownload?.let { DownloadSheet(controller, it) }
    controller.extensionPage?.let { page ->
        key(page) {
            ExtensionPageDialog(
                manager = controller.extensions,
                extensionId = page.extensionId,
                title = page.title,
                path = page.path,
                onClose = controller::closeExtensionPage,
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

/** Lets [content] slide in and out; the last value stays on screen while it leaves. */
@Composable
private fun <T : Any> SlidingPanel(value: T?, content: @Composable (T) -> Unit) {
    val last = remember { arrayOfNulls<Any>(1) }
    if (value != null) last[0] = value
    AnimatedVisibility(
        visible = value != null,
        enter = fadeIn(tween(140)) + slideInVertically(tween(240, easing = LinearOutSlowInEasing)) { it / 10 },
        exit = fadeOut(tween(140)) + slideOutVertically(tween(180, easing = FastOutLinearInEasing)) { it / 10 },
    ) {
        @Suppress("UNCHECKED_CAST")
        content(last[0] as T)
    }
}

private fun Modifier.deckShield(motion: TabMotion, onSelect: (Long) -> Unit): Modifier {
    val g = motion.geometry
    return if (motion.open && g != null) {
        // Stay until the finger is up, or a tap would get lost when the page disappears under it.
        pointerInput(Unit) {
            try {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    motion.shieldHeld = true
                    while (awaitPointerEvent(PointerEventPass.Final).changes.any { it.pressed }) Unit
                    motion.shieldHeld = false
                }
            } finally {
                motion.shieldHeld = false
            }
        }
            .deckScroll(motion.scroll, g, motion.tabs.size)
            .pointerInput(Unit) {
                var pressed: BrowserTab? = null
                detectTapGestures(
                    // Cards move while the deck opens: take the one that was touched.
                    onPress = { pressed = motion.cardAt(it.x, it.y) },
                    onTap = { pressed?.let { tab -> onSelect(tab.id) } },
                )
            }
    } else {
        pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } }
    }
}

private val SLIDE_FLING = 350.dp
private const val ACTION_BAR_VISIBLE_MS = 6_000L
private const val DECK_PREPARE_MS = 700L
private const val KEYBOARD_HANDOVER_MS = 150L

// The address and its menu are one group: round on the outside, almost square where they meet.
private val AddressShape = RoundedCornerShape(topStart = 28.dp, topEnd = 4.dp, bottomEnd = 4.dp, bottomStart = 28.dp)
private val MenuShape = RoundedCornerShape(topStart = 4.dp, topEnd = 28.dp, bottomEnd = 28.dp, bottomStart = 4.dp)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BrowserBar(
    controller: BrowserController,
    focusRequester: FocusRequester,
    onSuggestion: (Suggestion) -> Unit,
    onDismiss: () -> Unit,
    profile: BrowserProfile?,
    incognito: Boolean,
    normalProfile: BrowserProfile?,
    onShowNormalTabs: (() -> Unit)?,
    onShowIncognitoTabs: (() -> Unit)?,
    tabCount: Int,
    address: String,
    favicon: Bitmap?,
    onAddressChange: (String) -> Unit,
    onAddressFocus: (Boolean) -> Unit,
    onGo: () -> Unit,
    progress: Int,
    loading: Boolean,
    onTabs: () -> Unit,
    onNewTab: () -> Unit,
    onMenuOpen: () -> Unit,
    motion: TabMotion,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val imeInsets = WindowInsets.ime
    val imeTarget = WindowInsets.imeAnimationTarget
    val density = LocalDensity.current
    val navInsets = WindowInsets.navigationBars
    var fieldValue by remember { mutableStateOf(TextFieldValue(address)) }
    var addressFocused by remember { mutableStateOf(false) }
    // Follows the keyboard only when it types into the address bar; a form's keyboard covers the bar.
    var ridesKeyboard by remember { mutableStateOf(false) }
    LaunchedEffect(addressFocused) {
        if (addressFocused) {
            ridesKeyboard = true
        } else if (ridesKeyboard) {
            // Ride a closing keyboard down; let go once it is gone or stays open for a field in the page.
            delay(KEYBOARD_HANDOVER_MS)
            snapshotFlow { imeInsets.getBottom(density) == 0 || imeTarget.getBottom(density) > 0 }.first { it }
            ridesKeyboard = false
        }
    }
    val keyboard = LocalSoftwareKeyboardController.current
    // What the user typed, without the part of a known site that was added behind it.
    var typed by remember { mutableStateOf("") }
    var edited by remember { mutableStateOf(false) }
    var completion by remember { mutableStateOf<Suggestion?>(null) }
    val index by rememberSuggestionIndex(controller, addressFocused)
    val siteSearch = remember(typed, controller.searchSuggestions.shortcuts) { controller.searchSuggestions.shortcuts.match(typed) }
    val suggested = rememberSearchSuggestions(controller.searchSuggestions, typed, addressFocused && edited && siteSearch == null)
    val clipboardLabel = stringResource(R.string.clipboard_open)
    var clipboardLink by remember { mutableStateOf(false) }
    val rows = remember(index, typed, edited, completion, suggested, clipboardLink) {
        val openTabs = controller.tabs.filter { it.id != controller.activeTabId && it.url != HOME_PAGE }
            .associate { shortAddress(it.url) to it.id }
        when {
            index == null -> emptyList()
            !edited || typed.isBlank() -> {
                val offer = Suggestion(SuggestionKind.CLIPBOARD, clipboardLabel, url = "").takeIf { clipboardLink && !edited }
                listOfNotNull(offer) + index?.start(controller.activeTab?.url.orEmpty(), openTabs).orEmpty()
            }
            else -> index?.match(typed, controller.resolve(typed), completion, suggested, openTabs, siteSearch).orEmpty()
        }
    }

    fun type(value: TextFieldValue) {
        if (value.text == fieldValue.text) {
            // Only the cursor moved; that accepts the added part.
            if (completion != null && value.selection != fieldValue.selection) {
                typed = value.text
                completion = null
            }
            fieldValue = value
            return
        }
        val longer = value.text.length > typed.length && value.text.startsWith(typed)
        val atEnd = value.selection.collapsed && value.selection.end == value.text.length
        val fresh = !edited
        edited = true
        typed = value.text
        // Never while deleting, or the added part could not be removed.
        completion = if ((longer || fresh) && atEnd) index?.completionFor(value.text) else null
        val added = completion?.detail?.drop(value.text.length).orEmpty()
        fieldValue = if (added.isEmpty()) {
            value
        } else {
            TextFieldValue(value.text + added, TextRange(value.text.length, value.text.length + added.length))
        }
        onAddressChange(value.text)
    }

    fun fill(text: String) {
        edited = true
        typed = text
        completion = null
        fieldValue = TextFieldValue(text, TextRange(text.length))
        onAddressChange(text)
    }

    fun pasteLink(open: Boolean) {
        val text = controller.links.read()
        val link = linkIn(text, controller::resolve)
        if (open && link != null) onSuggestion(Suggestion(SuggestionKind.PAGE, link, link)) else fill(link ?: text.trim())
    }

    BackHandler(enabled = addressFocused, onBack = onDismiss)
    val site = if (addressFocused) null else SiteKey.hostFromUrl(fieldValue.text)?.removePrefix("www.")
    LaunchedEffect(address) {
        if (!addressFocused && fieldValue.text != address) {
            fieldValue = TextFieldValue(address, TextRange(address.length))
        }
    }
    val dim by animateFloatAsState(if (addressFocused) 0.45f else 0f, tween(160), label = "dim")
    BoxWithConstraints(
        modifier = modifier,
        contentAlignment = Alignment.BottomCenter,
    ) {
        if (addressFocused || dim > 0f) {
            Box(
                Modifier
                    .fillMaxSize()
                    .drawBehind { drawRect(scheme.scrim, alpha = dim) }
                    .pointerInput(Unit) { detectTapGestures { onDismiss() } },
            )
        }
        val keyboardHeight = with(density) { maxOf(imeTarget.getBottom(density), navInsets.getBottom(density)).toDp() }
        val topInset = with(density) { WindowInsets.statusBars.getTop(density).toDp() }
        val listHeight = (maxHeight - keyboardHeight - topInset - 56.dp - 24.dp).coerceAtLeast(96.dp)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .graphicsLayer {
                    // Geser bar di layer GPU saja; layout (WebView) tidak ikut berubah tiap frame IME.
                    val ime = imeInsets.getBottom(this)
                    val nav = navInsets.getBottom(this)
                    translationY = if (ridesKeyboard) -(ime - nav).coerceAtLeast(0).toFloat() else 0f
                    // On the bar only: fading a layer as large as the screen is slow.
                    alpha = (1f - motion.chrome / 0.45f).coerceIn(0f, 1f)
                }
                .padding(horizontal = 8.dp, vertical = 6.dp),
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(addressFocused) {
                        // Suggestions cover the page.
                        if (addressFocused) return@pointerInput
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            motion.touchBar()
                            try {
                                while (awaitPointerEvent(PointerEventPass.Final).changes.any { it.pressed }) Unit
                            } finally {
                                motion.releaseBar()
                            }
                        }
                    }
                    .pointerInput(addressFocused) {
                        if (addressFocused) return@pointerInput
                        val tracker = VelocityTracker()
                        var sideways: Boolean? = null
                        fun release(velocity: Offset) {
                            when (sideways) {
                                true -> motion.endSlideDrag(velocity.x, SLIDE_FLING.toPx())
                                false -> motion.endOverviewDrag(velocity.y)
                                null -> Unit
                            }
                        }
                        detectDragGestures(
                            onDragStart = {
                                tracker.resetTracking()
                                sideways = null
                            },
                            onDragEnd = { release(tracker.calculateVelocity().let { Offset(it.x, it.y) }) },
                            onDragCancel = { release(Offset.Zero) },
                        ) { change, amount ->
                            change.consume()
                            tracker.addPosition(change.uptimeMillis, change.position)
                            val axis = sideways ?: (abs(amount.x) > abs(amount.y)).also {
                                sideways = it
                                if (it) motion.startSlideDrag() else motion.startOverviewDrag()
                            }
                            if (axis) motion.dragSlide(amount.x) else motion.dragOverview(amount.y)
                        }
                    },
                shape = RoundedCornerShape(28.dp),
                color = scheme.surfaceContainer,
                tonalElevation = 2.dp,
                shadowElevation = 4.dp,
            ) {
                Column {
                    AnimatedVisibility(
                        visible = addressFocused && rows.isNotEmpty(),
                        enter = fadeIn(tween(140)) + expandVertically(tween(180, easing = LinearOutSlowInEasing), Alignment.Bottom),
                        exit = fadeOut(tween(90)) + shrinkVertically(tween(130), Alignment.Bottom),
                    ) {
                        // Keep the rows while the list closes.
                        val last = remember { arrayOf(rows) }
                        if (rows.isNotEmpty()) last[0] = rows
                        SuggestionList(
                            controller = controller,
                            rows = last[0],
                            highlightFirst = edited && typed.isNotBlank(),
                            maxHeight = listHeight,
                            onOpen = { row -> if (row.kind == SuggestionKind.CLIPBOARD) pasteLink(open = true) else onSuggestion(row) },
                            onRemove = { row ->
                                controller.removeHistory(row.historyUrls)
                                if (row.url == completion?.url) {
                                    completion = null
                                    fieldValue = TextFieldValue(typed, TextRange(typed.length))
                                }
                            },
                            onFill = { row -> if (row.kind == SuggestionKind.CLIPBOARD) pasteLink(open = false) else fill(row.text) },
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .padding(end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(AddressShape)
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
                                    .padding(start = 18.dp, end = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                when {
                                    incognito -> Icon(
                                        painterResource(R.drawable.ic_incognito),
                                        contentDescription = stringResource(R.string.incognito_mode),
                                        tint = scheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    site != null -> TabFavicon(icon = favicon, isHome = false, title = site, size = 20.dp)
                                    else -> Icon(
                                        Icons.Filled.Search,
                                        contentDescription = null,
                                        tint = scheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight(),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    BasicTextField(
                                        value = fieldValue,
                                        onValueChange = ::type,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .focusRequester(focusRequester)
                                            .onFocusChanged { state ->
                                                if (state.isFocused != addressFocused) {
                                                    edited = false
                                                    typed = ""
                                                    completion = null
                                                    if (state.isFocused) {
                                                    clipboardLink = controller.links.offersLink(controller.activeTab?.url.orEmpty())
                                                        fieldValue = fieldValue.copy(
                                                            selection = TextRange(0, fieldValue.text.length),
                                                        )
                                                    }
                                                }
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
                                        keyboardActions = KeyboardActions(onGo = { completion?.let(onSuggestion) ?: onGo() }),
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
                                                if (site != null) {
                                                    // Cut the start, so a long subdomain cannot hide the real domain.
                                                    Text(
                                                        text = site,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        color = scheme.onSurface,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.StartEllipsis,
                                                    )
                                                }
                                                Box(Modifier.alpha(if (site == null) 1f else 0f)) { innerTextField() }
                                            }
                                        },
                                    )
                                    if (!addressFocused) {
                                        Box(
                                            modifier = Modifier
                                                .matchParentSize()
                                                .pointerInput(Unit) {
                                                    detectTapGestures {
                                                        focusRequester.requestFocus()
                                                        keyboard?.show()
                                                    }
                                                },
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.width(2.dp))
                        Box(
                            modifier = Modifier
                                .width(48.dp)
                                .fillMaxHeight()
                                .clip(MenuShape)
                                .background(scheme.surfaceContainerHigh)
                                .clickable(role = Role.Button, onClick = onMenuOpen),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.size(38.dp)) {
                                Icon(
                                    Icons.Filled.MoreVert,
                                    contentDescription = if (profile == null) {
                                        stringResource(R.string.menu)
                                    } else {
                                        stringResource(R.string.menu_with_profile, profile.name)
                                    },
                                    tint = scheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .size(20.dp),
                                )
                                if (profile != null) {
                                    Box(
                                        Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(top = 6.dp, end = 5.dp)
                                            .size(10.dp)
                                            .background(profileColor(profile.color), CircleShape),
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
                        if (incognito && onShowNormalTabs != null) {
                            val label = stringResource(R.string.tab_switch_to_normal)
                            IconButton(
                                onClick = onShowNormalTabs,
                                modifier = Modifier
                                    .size(40.dp)
                                    .semantics { contentDescription = label },
                            ) {
                                if (normalProfile != null) {
                                    ProfileAvatar(normalProfile, 24.dp)
                                } else {
                                    Icon(
                                        painterResource(R.drawable.ic_incognito),
                                        contentDescription = null,
                                        tint = scheme.onSurfaceVariant,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            }
                        } else if (!incognito && onShowIncognitoTabs != null) {
                            IconButton(
                                onClick = onShowIncognitoTabs,
                                modifier = Modifier.size(40.dp),
                            ) {
                                Icon(
                                    painterResource(R.drawable.ic_incognito),
                                    contentDescription = stringResource(R.string.tab_switch_to_incognito),
                                    tint = scheme.primary,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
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
}

private fun displayAddress(tab: BrowserTab?): String =
    tab?.url?.takeUnless { it == HOME_PAGE }.orEmpty()

internal fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
