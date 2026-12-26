package com.pov.browser

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.LifecycleStartEffect
import kotlinx.coroutines.delay

private enum class Panel(val parent: Panel? = null) {
    Downloads,
    History,
    Bookmarks,
    Site,
    Settings,
    Extensions,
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
        val pageShown = panel == null && controller.reader == null && controller.extensions?.openPanel == null && !motion.deckVisible && !languagePickerOpen && !controller.isFullscreen && currentUrl != HOME_PAGE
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
                        Panel.Extensions -> controller.extensions?.let {
                            ExtensionsPanel(it, onClose = { panel = null })
                            // The page of an extension opened another tab.
                            val tab = remember { controller.activeTabId }
                            LaunchedEffect(controller.activeTabId) { if (controller.activeTabId != tab) panel = null }
                        }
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
        controller.extensions?.let { extensions ->
            SlidingPanel(extensions.openPanel) { page ->
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) { key(page) { ExtensionPagePanel(extensions, page) } }
                }
            }
            BackHandler(enabled = extensions.openPanel != null, onBack = extensions::closePanel)
            CaptureScreens(extensions.capture)
        }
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
                onSettings = { panel = Panel.Settings },
                onExtensions = { panel = Panel.Extensions },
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

private const val DECK_PREPARE_MS = 700L

private fun displayAddress(tab: BrowserTab?): String =
    tab?.url?.takeUnless { it == HOME_PAGE }.orEmpty()

internal fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
