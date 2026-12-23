package com.pov.browser

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.pov.browser.core.PovCore

private enum class Panel { Tabs, Downloads, History, Bookmarks }

@Composable
fun BrowserScreen() {
    val context = LocalContext.current
    val controller = remember {
        BrowserController(checkNotNull(context.findActivity()) { "Activity context required" })
    }
    var panel by remember { mutableStateOf<Panel?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var address by remember { mutableStateOf(controller.activeTab?.url.orEmpty()) }
    var editing by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val activeTab = controller.activeTab

    DisposableEffect(controller) {
        onDispose { controller.dispose() }
    }

    LaunchedEffect(activeTab?.id, activeTab?.url) {
        if (!editing) address = activeTab?.url.orEmpty()
    }

    fun clearInput() {
        editing = false
        focusManager.clearFocus()
        keyboard?.hide()
        address = controller.activeTab?.url.orEmpty()
    }

    fun openUrl(url: String) {
        controller.navigate(url)
        address = url
        editing = false
        focusManager.clearFocus()
        keyboard?.hide()
        panel = null
    }

    fun navigate(input: String) {
        openUrl(PovCore.resolveAddress(input))
    }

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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                ),
        ) {
            NavPill(
                canGoBack = activeTab?.canGoBack == true,
                canGoForward = activeTab?.canGoForward == true,
                loading = activeTab?.loading == true,
                onBack = { controller.goBack() },
                onForward = { controller.goForward() },
                onReloadOrStop = {
                    if (activeTab?.loading == true) controller.stopLoading() else controller.reload()
                },
                modifier = Modifier.padding(start = 12.dp, top = 6.dp, bottom = 4.dp),
            )
            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                factory = { ctx ->
                    FrameLayout(ctx).also { container ->
                        controller.attachHost(container)
                    }
                },
            )
            BrowserBar(
                tabCount = controller.tabs.size,
                address = address,
                onAddressChange = { address = it },
                onAddressFocus = { focused ->
                    if (focused) {
                        editing = true
                    } else {
                        editing = false
                        address = controller.activeTab?.url.orEmpty()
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
                menuOpen = menuOpen,
                onMenuOpen = {
                    clearInput()
                    menuOpen = true
                },
                onMenuDismiss = { menuOpen = false },
                onMenuNewTab = {
                    menuOpen = false
                    newTab()
                },
                onMenuDownloads = {
                    menuOpen = false
                    panel = Panel.Downloads
                },
                onMenuHistory = {
                    menuOpen = false
                    panel = Panel.History
                },
                onMenuBookmarks = {
                    menuOpen = false
                    panel = Panel.Bookmarks
                },
                canBookmark = canBookmark,
                bookmarked = bookmarked,
                onBookmarkToggle = {
                    menuOpen = false
                    controller.toggleBookmark()
                },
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
                    }
                }
            }
        }
    }
}

@Composable
private fun NavPill(
    canGoBack: Boolean,
    canGoForward: Boolean,
    loading: Boolean,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onReloadOrStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.height(44.dp),
        shape = CircleShape,
        color = scheme.surfaceContainer,
        tonalElevation = 1.dp,
        shadowElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, enabled = canGoBack, modifier = Modifier.size(40.dp)) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.back),
                    modifier = Modifier.size(20.dp),
                )
            }
            IconButton(onClick = onForward, enabled = canGoForward, modifier = Modifier.size(40.dp)) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = stringResource(R.string.forward),
                    modifier = Modifier.size(20.dp),
                )
            }
            IconButton(onClick = onReloadOrStop, modifier = Modifier.size(40.dp)) {
                if (loading) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = stringResource(R.string.stop),
                        modifier = Modifier.size(20.dp),
                    )
                } else {
                    Icon(
                        Icons.Filled.Refresh,
                        contentDescription = stringResource(R.string.reload),
                        modifier = Modifier.size(20.dp),
                    )
                }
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
    menuOpen: Boolean,
    onMenuOpen: () -> Unit,
    onMenuDismiss: () -> Unit,
    onMenuNewTab: () -> Unit,
    onMenuDownloads: () -> Unit,
    onMenuHistory: () -> Unit,
    onMenuBookmarks: () -> Unit,
    canBookmark: Boolean,
    bookmarked: Boolean,
    onBookmarkToggle: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
            .padding(horizontal = 16.dp, vertical = 6.dp),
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
                Spacer(Modifier.width(4.dp))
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
                        val secure = address.startsWith("https://")
                        Icon(
                            imageVector = if (secure) Icons.Filled.Lock else Icons.Filled.Search,
                            contentDescription = null,
                            tint = if (secure) scheme.primary else scheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        BasicTextField(
                            value = address,
                            onValueChange = onAddressChange,
                            modifier = Modifier
                                .weight(1f)
                                .onFocusChanged { onAddressFocus(it.isFocused) },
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
                                    if (address.isEmpty()) {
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
                        Box {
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
                            DropdownMenu(
                                expanded = menuOpen,
                                onDismissRequest = onMenuDismiss,
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.new_tab)) },
                                    onClick = onMenuNewTab,
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.downloads)) },
                                    onClick = onMenuDownloads,
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.history)) },
                                    onClick = onMenuHistory,
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.bookmarks)) },
                                    onClick = onMenuBookmarks,
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            stringResource(
                                                if (bookmarked) {
                                                    R.string.remove_bookmark
                                                } else {
                                                    R.string.add_bookmark
                                                },
                                            ),
                                        )
                                    },
                                    onClick = onBookmarkToggle,
                                    enabled = canBookmark,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.width(4.dp))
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
            }
        }
    }
}

private fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
