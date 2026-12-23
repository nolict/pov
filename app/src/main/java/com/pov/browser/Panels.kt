package com.pov.browser

import android.app.DownloadManager
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

@Composable
fun PanelHeader(
    title: String,
    onClose: () -> Unit,
    action: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.weight(1f),
        )
        action?.invoke()
        IconButton(
            onClick = onClose,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            Icon(
                Icons.Filled.Close,
                contentDescription = stringResource(R.string.close),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

private object DeckBar {
    val height = 56.dp
    val field = 42.dp
    val inset = 6.dp
    val pad = 6.dp
    val edge = 16.dp
    val gap = 4.dp
    val touchTarget = 48.dp
    val icon = 24.dp
    val fieldIcon = 20.dp
}

private val PinIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "pov.pin",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).addPath(
        pathData = addPathNodes(
            "M16 9V4h1c.55 0 1-.45 1-1s-.45-1-1-1H7c-.55 0-1 .45-1 1s.45 1 1 1h1v5" +
                "c0 1.66-1.34 3-3 3v2h5.97v7l1 1 1-1v-7H19v-2c-1.66 0-3-1.34-3-3z",
        ),
        fill = SolidColor(Color.Black),
    ).build()
}

private data class DeckGeometry(
    val width: Float,
    val cardWidth: Float,
    val cardHeight: Float,
    val focusLeading: Float,
    val spacing: Float,
    val leftReach: Float,
    val cardTop: Float,
) {
    fun leading(relative: Float): Float =
        if (relative < 0f) {
            focusLeading - leftReach * (1f - exp(relative * spacing / leftReach))
        } else {
            focusLeading + spacing * relative
        }

    fun visible(relative: Float, isLast: Boolean): Float =
        if (isLast) cardWidth else min(cardWidth, max(0f, leading(relative + 1f) - leading(relative)))

    companion object {
        private const val CARD_WIDTH = 326f / 440f
        private const val STEP = 218f / 440f
        private const val LEFT_REACH = 70f / 576f

        private fun reach(peek: Float, spacing: Float): Float {
            val clamped = max(peek, 8f)
            var value = clamped
            repeat(6) { value = clamped / (1f - exp(-spacing / value)) }
            return value
        }

        fun of(
            width: Float,
            height: Float,
            bandTop: Float,
            bandBottom: Float,
            statusHeight: Float,
            density: Float,
        ): DeckGeometry {
            val viewportAspect = (height - statusHeight).coerceAtLeast(1f) / width.coerceAtLeast(1f)
            val inset = min(8f * density, (bandBottom - bandTop).coerceAtLeast(0f) * 0.04f)
            val band = max(bandBottom - bandTop - 2f * inset, 120f)
            val cardWidth = min(width * CARD_WIDTH, band / viewportAspect)
            val focusLeading = (width - cardWidth) / 2f
            val spacing = min(cardWidth, width * STEP)
            val cardHeight = cardWidth * viewportAspect
            return DeckGeometry(
                width = width,
                cardWidth = cardWidth,
                cardHeight = cardHeight,
                focusLeading = focusLeading,
                spacing = spacing,
                leftReach = reach(min(width * LEFT_REACH, focusLeading - width * 0.01f), spacing),
                cardTop = bandTop + inset + band / 2f - cardHeight / 2f,
            )
        }
    }
}

@Composable
fun TabsPanel(controller: BrowserController, onClose: () -> Unit, onSelect: (Long) -> Unit) {
    val allTabs = controller.tabs
    var query by remember { mutableStateOf("") }
    var menuOpen by remember { mutableStateOf(false) }
    val keyword = query.trim()
    val tabs = if (keyword.isEmpty()) {
        allTabs
    } else {
        allTabs.filter {
            it.title.contains(keyword, ignoreCase = true) || it.url.contains(keyword, ignoreCase = true)
        }
    }
    val density = LocalDensity.current
    val navBottom = WindowInsets.navigationBars.getBottom(density).toFloat()

    LaunchedEffect(Unit) { controller.captureActiveThumbnail() }
    BackHandler(enabled = query.isNotEmpty()) { query = "" }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val width = with(density) { maxWidth.toPx() }
            val height = with(density) { maxHeight.toPx() }
            val bandTop = with(density) { (DeckBar.touchTarget + 8.dp + 20.dp).toPx() }
            val bandBottom = height - with(density) { (DeckBar.inset + DeckBar.height + 16.dp).toPx() }
            val g = remember(width, height, navBottom, bandTop, bandBottom, density.density) {
                DeckGeometry.of(
                    width = width,
                    height = height + navBottom,
                    bandTop = bandTop,
                    bandBottom = bandBottom,
                    statusHeight = 0f,
                    density = density.density,
                )
            }
            if (tabs.isEmpty()) {
                Text(
                    text = stringResource(R.string.no_matching_tabs),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 24.dp),
                )
            } else {
                key(keyword) {
                    DeckCards(
                        controller = controller,
                        tabs = tabs,
                        g = g,
                        onSelect = onSelect,
                    )
                }
            }
        }
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .height(DeckBar.touchTarget)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.tabs),
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
            Box {
                IconButton(
                    onClick = { menuOpen = true },
                    modifier = Modifier.size(DeckBar.touchTarget),
                ) {
                    Icon(
                        Icons.Filled.MoreVert,
                        contentDescription = stringResource(R.string.menu),
                        modifier = Modifier.size(DeckBar.icon),
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.close_all_tabs)) },
                        onClick = {
                            menuOpen = false
                            controller.closeAllTabs()
                        },
                    )
                }
            }
        }
        DeckBottomBar(
            tabCount = allTabs.size,
            query = query,
            onQueryChange = { query = it },
            onNewTab = {
                controller.newTab()
                onClose()
            },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(start = DeckBar.edge, end = DeckBar.edge)
                .imePadding()
                .padding(bottom = DeckBar.inset),
        )
    }
}

@Composable
private fun DeckCards(
    controller: BrowserController,
    tabs: List<BrowserTab>,
    g: DeckGeometry,
    onSelect: (Long) -> Unit,
) {
    val count = tabs.size
    val last = (count - 1).coerceAtLeast(0)
    val selectedIndex = tabs.indexOfFirst { it.id == controller.activeTabId }.takeIf { it >= 0 } ?: last
    val scroll = remember { Animatable(selectedIndex.toFloat()) }
    LaunchedEffect(count) {
        if (scroll.value > last) scroll.snapTo(last.toFloat())
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .deckScroll(scroll, g, count),
    ) {
        for (index in tabs.indices) {
            val tab = tabs[index]
            val relative = remember(index, scroll) { { index - scroll.value } }
            key(tab.id) {
                DeckCard(
                    controller = controller,
                    tab = tab,
                    g = g,
                    index = index,
                    isLast = index == count - 1,
                    relative = relative,
                    onSelect = { onSelect(tab.id) },
                    onClose = { controller.closeTab(tab.id) },
                )
            }
        }
    }
}

private fun Modifier.deckScroll(
    scroll: Animatable<Float, *>,
    g: DeckGeometry,
    count: Int,
): Modifier = pointerInput(count, g) {
    coroutineScope {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var dx = 0f
            val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                change.consume()
                dx = over
            } ?: return@awaitEachGesture
            val from = scroll.value
            val tracker = VelocityTracker()
            val targets = Channel<Float>(Channel.CONFLATED)
            val follower = launch { for (target in targets) scroll.snapTo(target) }
            tracker.addPosition(down.uptimeMillis, Offset.Zero)
            tracker.addPosition(drag.uptimeMillis, Offset(dx, 0f))
            targets.trySend(deckScrollDuringDrag(from, dx, g.spacing, count))
            val finished = horizontalDrag(drag.id) { change ->
                val step = change.positionChange().x
                change.consume()
                dx += step
                tracker.addPosition(change.uptimeMillis, Offset(dx, 0f))
                targets.trySend(deckScrollDuringDrag(from, dx, g.spacing, count))
            }
            targets.close()
            val velocity = if (finished) tracker.calculateVelocity().x else 0f
            launch {
                follower.join()
                val target = deckSettleTarget(scroll.value, from, velocity, g.spacing, count).toFloat()
                scroll.animateTo(target, tween(240))
            }
        }
    }
}

private fun deckRubberBand(scroll: Float, count: Int): Float {
    val upper = max(count - 1, 0).toFloat()
    return when {
        scroll < 0f -> -(-scroll).pow(0.7f) * 0.35f
        scroll > upper -> upper + (scroll - upper).pow(0.7f) * 0.35f
        else -> scroll
    }
}

private fun deckScrollDuringDrag(start: Float, dx: Float, spacing: Float, count: Int): Float =
    deckRubberBand(start - dx / max(spacing, 1f), count)

private fun deckSettleTarget(scroll: Float, start: Float, velocity: Float, spacing: Float, count: Int): Int {
    if (count <= 0) return 0
    val last = count - 1
    val base = start.roundToInt().coerceIn(0, last)
    val nearest = scroll.roundToInt().coerceIn(0, last)
    if (nearest != base) return nearest
    val threshold = max(spacing, 1f) * 1.4f
    val direction = when {
        velocity <= -threshold -> 1
        velocity >= threshold -> -1
        else -> 0
    }
    return (base + direction).coerceIn(0, last)
}

@Composable
private fun DeckCard(
    controller: BrowserController,
    tab: BrowserTab,
    g: DeckGeometry,
    index: Int,
    isLast: Boolean,
    relative: () -> Float,
    onSelect: () -> Unit,
    onClose: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val edge = with(density) { 16.dp.toPx() }
    val visible = {
        relative().let { r ->
            min(g.visible(r, isLast), max(0f, g.width - g.leading(r) - edge))
        }
    }
    val cardWidth = with(density) { g.cardWidth.toDp() }
    val cardHeight = with(density) { g.cardHeight.toDp() }
    val headerHeight = 20.dp
    val headerGap = 8.dp
    val headerLift = with(density) { (headerHeight + headerGap).roundToPx() }
    val cardShape = RoundedCornerShape(16.dp)
    val isHome = tab.url == HOME_PAGE
    val title = if (isHome) {
        stringResource(R.string.home_title)
    } else {
        tab.title.ifBlank { tabHost(tab.url) }.ifBlank { stringResource(R.string.untitled_tab) }
    }
    val scope = rememberCoroutineScope()
    val lift = remember(tab.id) { Animatable(0f) }
    val exitDistance = g.cardTop + g.cardHeight
    val closeThreshold = g.cardHeight * 0.22f
    val pinThreshold = g.cardHeight * 0.12f
    var closing by remember(tab.id) { mutableStateOf(false) }
    val closeAnimated = {
        if (!closing) {
            closing = true
            scope.launch {
                lift.animateTo(-exitDistance, tween(240))
                onClose()
            }
        }
        Unit
    }
    Box(
        modifier = Modifier
            .offset {
                IntOffset(
                    g.leading(relative()).roundToInt(),
                    (g.cardTop + lift.value).roundToInt() - headerLift,
                )
            }
            .zIndex(index.toFloat())
            .graphicsLayer { alpha = (1f + lift.value / exitDistance).coerceIn(0f, 1f) },
    ) {
        Column {
            DeckHeader(
                controller = controller,
                tab = tab,
                title = title,
                visible = visible,
                width = cardWidth,
                height = headerHeight,
                onClose = closeAnimated,
            )
            Spacer(Modifier.height(headerGap))
            Box(
                modifier = Modifier
                    .size(cardWidth, cardHeight)
                    .graphicsLayer {
                        shadowElevation = 10.dp.toPx()
                        shape = cardShape
                        clip = true
                    }
                    .background(scheme.surfaceContainerLow)
                    .clickable(enabled = !closing, onClick = onSelect)
                    .pointerInput(tab.id, tab.pinned, g, closing) {
                        if (closing) return@pointerInput
                        detectVerticalDragGestures(
                            onDragEnd = {
                                val value = lift.value
                                scope.launch {
                                    when {
                                        value < -closeThreshold -> {
                                            if (tab.pinned) {
                                                lift.animateTo(0f, tween(180))
                                            } else {
                                                closeAnimated()
                                            }
                                        }
                                        value > pinThreshold -> {
                                            controller.togglePin(tab.id)
                                            lift.animateTo(0f, tween(180))
                                        }
                                        else -> lift.animateTo(0f, tween(180))
                                    }
                                }
                            },
                            onDragCancel = {
                                scope.launch { lift.animateTo(0f, tween(180)) }
                            },
                            onVerticalDrag = { change, amount ->
                                change.consume()
                                val next = lift.value + if (amount > 0f) amount * 0.6f else amount
                                scope.launch { lift.snapTo(next) }
                            },
                        )
                    },
            ) {
                val thumbnail = controller.thumbnailFor(tab.id)?.takeIf { !it.isRecycled }
                when {
                    thumbnail != null -> Image(
                        bitmap = thumbnail.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        alignment = Alignment.TopCenter,
                        modifier = Modifier.fillMaxSize(),
                    )
                    isHome -> HomePreview(controller, Modifier.fillMaxSize())
                    else -> TabFace(controller, tab, title, Modifier.fillMaxSize())
                }
            }
        }
    }
}

@Composable
private fun DeckHeader(
    controller: BrowserController,
    tab: BrowserTab,
    title: String,
    visible: () -> Float,
    width: Dp,
    height: Dp,
    onClose: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val touch = with(density) { DeckBar.touchTarget.toPx() }
    val closeFrom = with(density) { (DeckBar.touchTarget + 24.dp).toPx() }
    val titleReach = with(density) { 60.dp.toPx() }
    val closeShown by remember(closeFrom, visible, tab.pinned) {
        derivedStateOf { !tab.pinned && visible() >= closeFrom }
    }
    val isHome = tab.url == HOME_PAGE
    val icon = tabIcon(controller, tab)
    Box(
        modifier = Modifier
            .width(width)
            .height(height)
            .zIndex(1f),
    ) {
        Row(
            modifier = Modifier
                .layoutWidth { visible() }
                .height(height)
                .padding(start = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            TabFavicon(
                icon = icon,
                isHome = isHome,
                title = title,
                size = 16.dp,
            )
            Text(
                text = title,
                modifier = Modifier
                    .weight(1f)
                    .graphicsLayer { alpha = ((visible() - touch) / titleReach).coerceIn(0f, 1f) },
                style = MaterialTheme.typography.labelLarge,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (tab.pinned) {
                Icon(
                    PinIcon,
                    contentDescription = stringResource(R.string.pinned_tab),
                    modifier = Modifier.size(14.dp),
                    tint = scheme.primary,
                )
            }
            Spacer(Modifier.width(DeckBar.touchTarget - 14.dp))
        }
        if (closeShown) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .offset { IntOffset((visible() - touch).roundToInt(), 0) }
                    .requiredSize(DeckBar.touchTarget)
                    .clip(CircleShape)
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = stringResource(R.string.close),
                    modifier = Modifier.size(18.dp),
                    tint = scheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun tabIcon(controller: BrowserController, tab: BrowserTab): Bitmap? {
    val icon = controller.iconFor(tab.id)
        ?: if (tab.url == HOME_PAGE) null else controller.siteIconFor(tab.url)
    LaunchedEffect(tab.url) {
        if (icon == null && tab.url != HOME_PAGE) controller.requestSiteIcon(tab.url)
    }
    return icon
}

private fun Modifier.layoutWidth(width: () -> Float): Modifier = layout { measurable, constraints ->
    val shown = width().roundToInt().coerceIn(0, constraints.maxWidth)
    val placeable = measurable.measure(
        Constraints(
            minWidth = shown,
            maxWidth = shown,
            minHeight = constraints.minHeight,
            maxHeight = constraints.maxHeight,
        ),
    )
    layout(shown, placeable.height) { placeable.place(0, 0) }
}

@Composable
private fun TabFavicon(
    icon: Bitmap?,
    isHome: Boolean,
    title: String,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    if (icon != null && !icon.isRecycled) {
        Image(
            bitmap = icon.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier
                .size(size)
                .clip(RoundedCornerShape(size / 5)),
        )
    } else {
        Box(
            modifier = modifier
                .size(size)
                .clip(CircleShape)
                .background(scheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (isHome) "P" else title.trim().take(1).uppercase().ifEmpty { "?" },
                color = scheme.onSurfaceVariant,
                fontSize = (size.value * 0.6f).sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun TabFace(
    controller: BrowserController,
    tab: BrowserTab,
    title: String,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = modifier.background(
            Brush.verticalGradient(
                listOf(scheme.surfaceContainerHigh, scheme.surfaceContainerLow),
            ),
        ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(16.dp),
        ) {
            TabFavicon(
                icon = tabIcon(controller, tab),
                isHome = tab.url == HOME_PAGE,
                title = title,
                size = 40.dp,
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = scheme.onSurface,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
            Text(
                text = tabHost(tab.url),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun HomePreview(controller: BrowserController, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val sites = controller.frequentlyVisited(limit = 6)
    Column(
        modifier = modifier
            .background(scheme.background)
            .padding(horizontal = 18.dp, vertical = 22.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .clip(RoundedCornerShape(17.dp))
                .background(scheme.surfaceContainerHigh)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Filled.Search,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.address_hint),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(18.dp))
        Text(
            text = stringResource(R.string.frequently_visited),
            style = MaterialTheme.typography.labelLarge,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
        )
        Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for (row in 0 until 2) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    for (col in 0 until 3) {
                        val entry = sites.getOrNull(row * 3 + col)
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(scheme.surfaceContainerHigh),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = entry?.let { tabHost(it.url).take(1).uppercase() }.orEmpty(),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = scheme.primary,
                                )
                            }
                            if (entry != null) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = tabHost(entry.url),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DeckBottomBar(
    tabCount: Int,
    query: String,
    onQueryChange: (String) -> Unit,
    onNewTab: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.height(DeckBar.height),
        shape = CircleShape,
        color = scheme.surfaceContainer,
        shadowElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = DeckBar.pad),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DeckBar.gap),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(DeckBar.field)
                    .clip(CircleShape)
                    .background(scheme.surfaceContainerHigh)
                    .padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    Icons.Filled.Search,
                    contentDescription = null,
                    modifier = Modifier.size(DeckBar.fieldIcon),
                    tint = scheme.onSurfaceVariant,
                )
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (query.isEmpty()) {
                        Text(
                            text = stringResource(R.string.search_tabs),
                            style = MaterialTheme.typography.bodyLarge,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = scheme.onSurface),
                        cursorBrush = SolidColor(scheme.secondary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = {}),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (query.isNotEmpty()) {
                    IconButton(
                        onClick = { onQueryChange("") },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = stringResource(R.string.clear_search),
                            modifier = Modifier.size(18.dp),
                            tint = scheme.onSurfaceVariant,
                        )
                    }
                }
            }
            IconButton(
                onClick = onNewTab,
                modifier = Modifier.size(DeckBar.touchTarget),
            ) {
                Icon(
                    Icons.Filled.Add,
                    contentDescription = stringResource(R.string.new_tab),
                    modifier = Modifier.size(DeckBar.icon),
                    tint = scheme.onSurfaceVariant,
                )
            }
            Box(
                modifier = Modifier.size(DeckBar.touchTarget),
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

private fun tabHost(url: String): String = runCatching { Uri.parse(url).host }
    .getOrNull()
    ?.removePrefix("www.")
    ?.takeIf { it.isNotEmpty() }
    ?: url

@Composable
fun DownloadsPanel(controller: BrowserController, onClose: () -> Unit) {
    var downloads by remember { mutableStateOf(controller.listDownloads()) }

    Column(Modifier.fillMaxSize()) {
        PanelHeader(
            title = stringResource(R.string.downloads),
            onClose = onClose,
            action = {
                TextButton(onClick = { downloads = controller.listDownloads() }) {
                    Text(stringResource(R.string.reload))
                }
            },
        )
        if (downloads.isEmpty()) {
            EmptyHint(stringResource(R.string.downloads_empty))
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(downloads, key = { it.id }) { item ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        tonalElevation = 1.dp,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = downloadStatusText(item.status),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (item.status == DownloadManager.STATUS_RUNNING && item.progress >= 0) {
                                    LinearProgressIndicator(
                                        progress = { item.progress / 100f },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 8.dp)
                                            .height(4.dp)
                                            .clip(RoundedCornerShape(2.dp)),
                                    )
                                }
                            }
                            if (item.status == DownloadManager.STATUS_SUCCESSFUL) {
                                TextButton(onClick = { controller.openDownload(item) }) {
                                    Text(stringResource(R.string.open))
                                }
                            }
                            IconButton(
                                onClick = {
                                    controller.removeDownload(item.id)
                                    downloads = controller.listDownloads()
                                },
                            ) {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = stringResource(R.string.delete),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun HistoryPanel(controller: BrowserController, onClose: () -> Unit, onOpen: (String) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        PanelHeader(
            title = stringResource(R.string.history),
            onClose = onClose,
            action = {
                if (controller.history.isNotEmpty()) {
                    TextButton(onClick = { controller.clearHistory() }) {
                        Text(stringResource(R.string.clear_all))
                    }
                }
            },
        )
        if (controller.history.isEmpty()) {
            EmptyHint(stringResource(R.string.history_empty))
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(controller.history, key = { it.url }) { entry ->
                    UrlCard(
                        title = entry.title.ifBlank { entry.url },
                        url = entry.url,
                        onClick = { onOpen(entry.url) },
                    )
                }
            }
        }
    }
}

@Composable
fun BookmarksPanel(controller: BrowserController, onClose: () -> Unit, onOpen: (String) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        PanelHeader(title = stringResource(R.string.bookmarks), onClose = onClose)
        if (controller.bookmarks.isEmpty()) {
            EmptyHint(stringResource(R.string.bookmarks_empty))
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(controller.bookmarks, key = { it.url }) { bookmark ->
                    UrlCard(
                        title = bookmark.title.ifBlank { bookmark.url },
                        url = bookmark.url,
                        onClick = { onOpen(bookmark.url) },
                        onDelete = { controller.removeBookmark(bookmark.url) },
                    )
                }
            }
        }
    }
}

@Composable
private fun UrlCard(
    title: String,
    url: String,
    onClick: () -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 1.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = 16.dp,
                    top = 12.dp,
                    bottom = 12.dp,
                    end = if (onDelete != null) 6.dp else 16.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = url,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (onDelete != null) {
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = stringResource(R.string.delete),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyHint(text: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun downloadStatusText(status: Int): String = when (status) {
    DownloadManager.STATUS_PENDING -> stringResource(R.string.download_status_pending)
    DownloadManager.STATUS_RUNNING -> stringResource(R.string.download_status_running)
    DownloadManager.STATUS_PAUSED -> stringResource(R.string.download_status_paused)
    DownloadManager.STATUS_SUCCESSFUL -> stringResource(R.string.download_status_successful)
    DownloadManager.STATUS_FAILED -> stringResource(R.string.download_status_failed)
    else -> stringResource(R.string.download_status_failed)
}
