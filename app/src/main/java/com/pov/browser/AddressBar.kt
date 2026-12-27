package com.pov.browser

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pov.browser.adblock.SiteKey
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

private val SLIDE_FLING = 350.dp
private const val KEYBOARD_HANDOVER_MS = 150L

// The address and its menu are one group: round on the outside, almost square where they meet.
private val AddressShape = RoundedCornerShape(topStart = 28.dp, topEnd = 4.dp, bottomEnd = 4.dp, bottomStart = 28.dp)
private val MenuShape = RoundedCornerShape(topStart = 4.dp, topEnd = 28.dp, bottomEnd = 28.dp, bottomStart = 4.dp)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BrowserBar(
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
    // Not a TextFieldValue: that field keeps its handles inside the visible part of a long address.
    val field = remember { TextFieldState(address) }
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
    // The page's address before focusing cleared the field, for the restore and copy buttons.
    var previousAddress by remember { mutableStateOf("") }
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
            // Before anything is typed: only the clipboard offer and the previous address row.
            !edited || typed.isBlank() ->
                listOfNotNull(Suggestion(SuggestionKind.CLIPBOARD, clipboardLabel, url = "").takeIf { clipboardLink && !edited })
            index == null -> emptyList()
            else -> index?.match(typed, controller.resolve(typed), completion, suggested, openTabs, siteSearch).orEmpty()
        }
    }

    fun TextFieldBuffer.type() {
        val text = toString()
        if (text == originalText.toString()) return
        val longer = text.length > typed.length && text.startsWith(typed)
        val atEnd = selection.collapsed && selection.end == text.length
        edited = true
        typed = text
        // Never while deleting, or the added part could not be removed.
        completion = if (longer && atEnd) index?.completionFor(text) else null
        val added = completion?.detail?.drop(text.length).orEmpty()
        if (added.isNotEmpty()) {
            append(added)
            selection = TextRange(text.length, length)
        }
        onAddressChange(text)
    }

    LaunchedEffect(field) {
        snapshotFlow { field.selection }.collect { selection ->
            // Only the cursor moved; that accepts the added part.
            if (completion != null && selection != TextRange(typed.length, field.text.length)) {
                typed = field.text.toString()
                completion = null
            }
        }
    }

    fun fill(text: String) {
        edited = true
        typed = text
        completion = null
        field.setTextAndPlaceCursorAtEnd(text)
        onAddressChange(text)
    }

    fun pasteLink(open: Boolean) {
        val text = controller.links.read()
        val link = linkIn(text, controller::resolve)
        if (open && link != null) onSuggestion(Suggestion(SuggestionKind.PAGE, link, link)) else fill(link ?: text.trim())
    }

    BackHandler(enabled = addressFocused, onBack = onDismiss)
    val site = if (addressFocused) null else SiteKey.hostFromUrl(field.text.toString())?.removePrefix("www.")
    LaunchedEffect(address) {
        if (!addressFocused && field.text.toString() != address) {
            field.setTextAndPlaceCursorAtEnd(address)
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
                    val previousOffer = if (addressFocused && field.text.isEmpty() && previousAddress.isNotEmpty()) previousAddress else ""
                    AnimatedVisibility(
                        visible = addressFocused && (rows.isNotEmpty() || previousOffer.isNotEmpty()),
                        enter = fadeIn(tween(140)) + expandVertically(tween(180, easing = LinearOutSlowInEasing), Alignment.Bottom),
                        exit = fadeOut(tween(90)) + shrinkVertically(tween(130), Alignment.Bottom),
                    ) {
                        // Keep the rows while the list closes.
                        var last by remember { mutableStateOf(rows to previousOffer) }
                        if (rows.isNotEmpty() || previousOffer.isNotEmpty()) {
                            last = rows to previousOffer
                        }
                        SuggestionList(
                            controller = controller,
                            rows = last.first,
                            previousUrl = last.second,
                            onEditPrevious = { fill(last.second) },
                            onCopyPrevious = { controller.copyText(last.second, isLink = true) },
                            highlightFirst = edited && typed.isNotBlank(),
                            maxHeight = listHeight,
                            onOpen = { row -> if (row.kind == SuggestionKind.CLIPBOARD) pasteLink(open = true) else onSuggestion(row) },
                            onRemove = { row ->
                                controller.removeHistory(row.historyUrls)
                                if (row.url == completion?.url) {
                                    completion = null
                                    field.setTextAndPlaceCursorAtEnd(typed)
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
                                    val colors = LocalTextSelectionColors.current
                                    CompositionLocalProvider(
                                        // The added part is selected too, but handles there would only get in the way of typing.
                                        LocalTextSelectionColors provides
                                            if (completion == null) colors else TextSelectionColors(Color.Transparent, colors.backgroundColor),
                                    ) {
                                        BasicTextField(
                                            state = field,
                                            inputTransformation = InputTransformation { type() },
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
                                                            val current = field.text.toString()
                                                            previousAddress = current
                                                            // Empty field like Brave: typing replaces the old address or search.
                                                            if (current.isNotEmpty()) {
                                                                field.setTextAndPlaceCursorAtEnd("")
                                                                onAddressChange("")
                                                            }
                                                        }
                                                    }
                                                    addressFocused = state.isFocused
                                                    onAddressFocus(state.isFocused)
                                                },
                                            lineLimits = TextFieldLineLimits.SingleLine,
                                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface),
                                            cursorBrush = SolidColor(scheme.primary),
                                            keyboardOptions = KeyboardOptions(
                                                keyboardType = KeyboardType.Uri,
                                                imeAction = ImeAction.Go,
                                            ),
                                            onKeyboardAction = { completion?.let(onSuggestion) ?: onGo() },
                                            decorator = { innerTextField ->
                                                Box(contentAlignment = Alignment.CenterStart) {
                                                    if (field.text.isEmpty()) {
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
                                    }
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
