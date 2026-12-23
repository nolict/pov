package com.pov.browser

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

    Box(modifier = Modifier.fillMaxSize()) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = address,
                        onValueChange = { address = it },
                        modifier = Modifier
                            .weight(1f)
                            .onFocusChanged { focusState ->
                                if (focusState.isFocused) {
                                    editing = true
                                } else {
                                    editing = false
                                    address = controller.activeTab?.url.orEmpty()
                                }
                            },
                        singleLine = true,
                        placeholder = { Text(stringResource(R.string.address_hint)) },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Go,
                        ),
                        keyboardActions = KeyboardActions(onGo = { navigate(address) }),
                    )
                    IconButton(
                        onClick = {
                            clearInput()
                            panel = Panel.Tabs
                        },
                        modifier = Modifier.size(40.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .border(
                                    width = 1.5.dp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    shape = RoundedCornerShape(5.dp),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = controller.tabs.size.toString(),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    Box {
                        IconButton(
                            onClick = {
                                clearInput()
                                menuOpen = true
                            },
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(
                                Icons.Filled.MoreVert,
                                contentDescription = stringResource(R.string.menu),
                            )
                        }
                        DropdownMenu(
                            expanded = menuOpen,
                            onDismissRequest = { menuOpen = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.new_tab)) },
                                onClick = {
                                    menuOpen = false
                                    newTab()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.downloads)) },
                                onClick = {
                                    menuOpen = false
                                    panel = Panel.Downloads
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.history)) },
                                onClick = {
                                    menuOpen = false
                                    panel = Panel.History
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.bookmarks)) },
                                onClick = {
                                    menuOpen = false
                                    panel = Panel.Bookmarks
                                },
                            )
                            val currentUrl = activeTab?.url.orEmpty()
                            val canBookmark = currentUrl.startsWith("http://") ||
                                currentUrl.startsWith("https://")
                            val bookmarked = controller.bookmarks.any { it.url == currentUrl }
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
                                onClick = {
                                    menuOpen = false
                                    controller.toggleBookmark()
                                },
                                enabled = canBookmark,
                            )
                        }
                    }
                }
                if (activeTab?.loading == true) {
                    LinearProgressIndicator(
                        progress = { activeTab.progress.coerceIn(0, 100) / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp),
                    )
                } else {
                    Spacer(modifier = Modifier.height(2.dp))
                }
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
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = { controller.goBack() },
                        enabled = activeTab?.canGoBack == true,
                        modifier = Modifier.size(44.dp),
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                    IconButton(
                        onClick = { controller.goForward() },
                        enabled = activeTab?.canGoForward == true,
                        modifier = Modifier.size(44.dp),
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = stringResource(R.string.forward),
                        )
                    }
                    IconButton(
                        onClick = {
                            if (activeTab?.loading == true) controller.stopLoading() else controller.reload()
                        },
                        modifier = Modifier.size(44.dp),
                    ) {
                        if (activeTab?.loading == true) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.stop))
                        } else {
                            Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.reload))
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(
                        onClick = { newTab() },
                        modifier = Modifier.size(44.dp),
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.new_tab))
                    }
                }
            }
        }
        val currentPanel = panel
        if (currentPanel != null) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.surface,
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

private fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
