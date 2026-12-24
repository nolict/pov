package com.pov.browser

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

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
    val actionGap = 10.dp
}

internal val PinIcon: ImageVector by lazy {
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

data class DeckGeometry(
    val width: Float,
    val cardWidth: Float,
    val cardHeight: Float,
    val focusLeading: Float,
    val spacing: Float,
    val leftReach: Float,
    val cardTop: Float,
) {
    /** Finger distance between page and deck: the bottom edge of the page stays under the finger. */
    val travel: Float
        get() = max(cardHeight * width / cardWidth - cardTop - cardHeight, cardHeight * 0.2f)

    /** Keeps the cards after the current one off the screen until the deck opens. */
    fun spread(progress: Float): Float = (1f - progress) * (cardWidth * 1.05f - spacing).coerceAtLeast(0f)

    fun leading(relative: Float): Float =
        if (relative < 0f) {
            focusLeading - leftReach * (1f - exp(relative * spacing / leftReach))
        } else {
            focusLeading + spacing * relative
        }

    fun visible(relative: Float, isLast: Boolean): Float =
        if (isLast) cardWidth else min(cardWidth, max(0f, leading(relative + 1f) - leading(relative)))

    companion object {
        private const val CARD_WIDTH = 0.82f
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

/** The cards of the tab deck; stays composed below the page so that opening it costs nothing. */
@Composable
fun DeckLayer(
    controller: BrowserController,
    motion: TabMotion,
    onSelect: (Long) -> Unit,
    home: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val navBottom = WindowInsets.navigationBars.getBottom(density).toFloat()
    BoxWithConstraints(modifier) {
        val width = with(density) { maxWidth.toPx() }
        val height = with(density) { maxHeight.toPx() }
        val g = remember(width, height, navBottom, density.density) {
            with(density) {
                DeckGeometry.of(
                    width = width,
                    height = height,
                    bandTop = (DeckBar.edge + 8.dp + 20.dp).toPx(),
                    bandBottom = height - navBottom -
                        (DeckBar.inset + DeckBar.height + DeckBar.actionGap).toPx(),
                    statusHeight = 0f,
                    density = density.density,
                )
            }
        }
        SideEffect { motion.geometry = g }
        val grid = remember(g, density) { GridGeometry(density, width, g) }
        val scope = rememberCoroutineScope()
        val mover = remember(motion) { TabMover(controller, motion, scope) }
        val hidden = if (motion.open && !motion.organizing) Modifier else Modifier.clearAndSetSemantics { }
        Box(Modifier.fillMaxSize().holdToMove(mover, g, grid)) {
            DeckCards(controller = controller, motion = motion, g = g, onSelect = onSelect, home = home, modifier = hidden)
            if (motion.gridVisible) {
                val bar = with(density) { (DeckBar.inset + DeckBar.height).toPx() }
                TabGrid(controller, motion, mover, g, grid, navBottom + bar, onSelect, home)
            }
        }
    }
}

/** The controls of the tab deck, fading over the address bar. */
@Composable
fun DeckChrome(controller: BrowserController, motion: TabMotion, onNewTab: () -> Unit, modifier: Modifier = Modifier) {
    val allTabs = controller.tabs
    LaunchedEffect(motion.open) {
        if (!motion.open) controller.forgetClosedTabs()
    }
    // On each control, not the whole screen: fading a layer that large is slow.
    val fade = Modifier.graphicsLayer { alpha = ((motion.chrome - 0.45f) / 0.55f).coerceIn(0f, 1f) }
    Box(modifier) {
        if (motion.deckVisible) {
            val closed = controller.closedTabs
            if (closed != null) {
                ActionBar(
                    // Every closed tab starts the time again.
                    id = closed.tabs.size.toLong(),
                    text = pluralStringResource(R.plurals.tabs_closed, closed.tabs.size, closed.tabs.size),
                    action = stringResource(R.string.undo),
                    onAction = { motion.undoClose = true },
                    onTimeout = controller::forgetClosedTabs,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = DeckBar.inset + DeckBar.height + DeckBar.actionGap)
                        .padding(horizontal = DeckBar.edge)
                        .then(fade),
        val bar = (if (motion.open) Modifier else Modifier.clearAndSetSemantics { })
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .padding(start = DeckBar.edge, end = DeckBar.edge)
            .navigationBarsPadding()
            .padding(bottom = DeckBar.inset)
            .then(fade)
        if (motion.organizing) {
            OrganizeBar(onDone = motion::stopOrganizing, modifier = bar)
            return@Box
        }
                )
            }
        }
        DeckBottomBar(
            enabled = motion.open,
            canCloseAll = !motion.closeAll && allTabs.any { !it.pinned && (allTabs.size > 1 || it.url != HOME_PAGE) },
            tabCount = allTabs.size,
            onOrganize = { motion.organize() },
            incognito = controller.incognito,
            onCloseAll = { motion.closeAll = true },
            onNewTab = { if (motion.open) onNewTab() },
            onBack = { motion.closeDeck() },
            modifier = bar,
        )
    }
}

@Composable
private fun DeckCards(
    controller: BrowserController,
    motion: TabMotion,
    g: DeckGeometry,
    onSelect: (Long) -> Unit,
    home: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tabs = motion.tabs
    val count = tabs.size
    val scroll = motion.scroll
    LaunchedEffect(count) {
        val last = (count - 1).coerceAtLeast(0).toFloat()
        if (scroll.targetValue > last) scroll.animateTo(last, DeckGlide)
    }
    // Cards further away are fully covered or off the screen.
    val center by remember { derivedStateOf { scroll.value.roundToInt() } }
    val fly = remember { Animatable(0f) }
    val cards = remember { mutableStateMapOf<Long, CardMotion>() }
    var flying by remember { mutableStateOf(emptySet<Long>()) }
    val away = -(g.cardTop + g.cardHeight) * 1.1f
    LaunchedEffect(motion.closeAll) {
        if (!motion.closeAll) return@LaunchedEffect
        flying = tabs.filter { !it.pinned }.map { it.id }.toSet()
        fly.animateTo(away, tween(260, easing = FastOutLinearInEasing))
        controller.closeAllTabs()
        withFrameNanos { }
        fly.snapTo(0f)
        motion.closeAll = false
    }
    LaunchedEffect(motion.undoClose) {
        if (!motion.undoClose) return@LaunchedEffect
        fly.snapTo(away)
        val restored = controller.undoCloseTabs()
        flying = restored.toSet()
        val focus = controller.activeTabId.takeIf { it in flying } ?: restored.firstOrNull()
        val target = tabs.indexOfFirst { it.id == focus }.coerceAtLeast(0).toFloat()
        if (abs(target - scroll.value) > 2f) scroll.snapTo(target) else launch { scroll.animateTo(target, DeckGlide) }
        // Building the cards takes a long frame; start moving after it.
        repeat(2) { withFrameNanos { } }
        fly.animateTo(0f, tween(260, easing = LinearOutSlowInEasing))
        motion.undoClose = false
    }
    Box(
        modifier = modifier
            .fillMaxSize()
            .deckScroll(scroll, g, count)
            .graphicsLayer(motion::deckLayer),
    ) {
        for (index in (center - 3).coerceAtLeast(0)..(center + 2).coerceAtMost(count - 1)) {
            val tab = tabs[index]
            val next = tabs.getOrNull(index + 1)?.id
            key(tab.id) {
                DeckCard(
                    cards = cards,
                    next = { next?.takeIf { it !in flying }?.let(cards::get)?.takeIf { it.lift.value == 0f } },
                    controller = controller,
                    motion = motion,
                    tab = tab,
                    g = g,
                    index = index,
                    isLast = index == count - 1,
                    fly = { if (tab.id in flying) fly.value else 0f },
                    onSelect = { onSelect(tab.id) },
                    home = home,
                    onClose = { controller.closeTab(tab.id, undoable = true) },
                )
            }
        }
    }
}

/** Where a card is: its place in the row and how far it is lifted out of it. */
private class CardMotion(index: Int) {
    val place = Animatable(index.toFloat())
    val lift = Animatable(0f)
}

private val DeckGlide = spring(Spring.DampingRatioNoBouncy, stiffness = 380f, visibilityThreshold = 0.001f)

/** Horizontal deck gesture; a touch stops a moving deck and the release keeps its speed. */
internal fun Modifier.deckScroll(
    scroll: Animatable<Float, AnimationVector1D>,
    g: DeckGeometry,
    count: Int,
): Modifier = pointerInput(count, g) {
    coroutineScope {
        fun settle(velocity: Float) = launch {
            val (target, stiffness) = deckSettle(scroll.value, velocity, count)
            scroll.animateTo(
                target.toFloat(),
                spring(Spring.DampingRatioNoBouncy, stiffness, visibilityThreshold = 0.001f),
                velocity,
            )
        }
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val caught = scroll.isRunning && abs(scroll.targetValue - scroll.value) > 0.03f
            if (caught) {
                down.consume()
                launch { scroll.stop() }
            }
            // The card consumes this touch in the main pass; the slop detector would take that for a cancellation.
            awaitPointerEvent()
            var dx = 0f
            val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                change.consume()
                dx = over
            }
            if (drag == null) {
                if (caught) settle(0f)
                return@awaitEachGesture
            }
            val from = scroll.value
            val tracker = VelocityTracker()
            val targets = Channel<Float>(Channel.CONFLATED)
            val follower = launch { for (target in targets) scroll.snapTo(target) }
            tracker.addPosition(down.uptimeMillis, down.position)
            tracker.addPosition(drag.uptimeMillis, drag.position)
            targets.trySend(deckScrollDuringDrag(from, dx, g.spacing, count))
            val finished = horizontalDrag(drag.id) { change ->
                dx += change.positionChange().x
                change.consume()
                tracker.addPosition(change.uptimeMillis, change.position)
                targets.trySend(deckScrollDuringDrag(from, dx, g.spacing, count))
            }
            targets.close()
            val velocity = if (finished) -tracker.calculateVelocity().x / g.spacing else 0f
            launch {
                follower.join()
                settle(velocity)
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

@Composable
private fun DeckCard(
    cards: MutableMap<Long, CardMotion>,
    next: () -> CardMotion?,
    controller: BrowserController,
    motion: TabMotion,
    tab: BrowserTab,
    g: DeckGeometry,
    index: Int,
    isLast: Boolean,
    fly: () -> Float,
    onSelect: () -> Unit,
    home: @Composable () -> Unit,
    onClose: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val edge = with(density) { 16.dp.toPx() }
    // Glides into the gap when another tab closes.
    val card = remember { CardMotion(index) }
    val place = card.place
    DisposableEffect(card) {
        cards[tab.id] = card
        onDispose { cards.remove(tab.id) }
    }
    LaunchedEffect(index) { place.animateTo(index.toFloat(), DeckGlide) }
    val relative = { place.value - motion.scroll.value }
    val left = { at: Int, position: Float ->
        g.leading(position) + if (at > motion.currentIndex) g.spread(motion.overview.value) else 0f
    }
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
    val cardShape = RoundedCornerShape(DECK_CORNER)
    val isHome = tab.url == HOME_PAGE
    val title = tabTitle(tab)
    val scope = rememberCoroutineScope()
    val exitDistance = g.cardTop + g.cardHeight
    val lift = card.lift
    val flingVelocity = with(density) { 700.dp.toPx() }
    val closeThreshold = g.cardHeight * 0.22f
    val pinThreshold = g.cardHeight * 0.12f
    var closing by remember(tab.id) { mutableStateOf(false) }
    val closeAnimated = { velocity: Float ->
        if (!closing) {
            closing = true
            scope.launch {
                // Leave at least as fast as the finger did.
                val duration = (exitDistance / max(-velocity, 1f) * 1000f).toInt().coerceIn(110, 200)
                lift.animateTo(-exitDistance, tween(duration, easing = if (velocity < 0f) LinearEasing else FastOutLinearInEasing))
                onClose()
            }
        }
    }
    val restore = { velocity: Float ->
        scope.launch { lift.animateTo(0f, spring(Spring.DampingRatioNoBouncy, 500f, 0.5f), velocity) }
        Unit
    }
    Box(
        modifier = Modifier
            .zIndex(index.toFloat())
            .graphicsLayer {
                val offset = lift.value + fly()
                val position = relative()
                translationX = left(index, position)
                translationY = g.cardTop + offset - headerLift
                // Skip cards past the right edge or fully covered in the left stack; drawing them is what drops frames.
                val shown = position > -1.9f && translationX < g.width
                alpha = if (shown) (1f + offset / exitDistance).coerceIn(0f, 1f) else 0f
                // Nothing in a card overlaps visibly, so it can fade without a layer of its own.
                compositingStrategy = CompositingStrategy.ModulateAlpha
            },
    ) {
        Column {
            DeckHeader(
                controller = controller,
                tab = tab,
                title = title,
                visible = visible,
                width = cardWidth,
                height = headerHeight,
                chrome = { motion.overview.value * (1f - motion.grid.value) },
                onClose = { closeAnimated(0f) },
            )
            Spacer(Modifier.height(headerGap))
            Box(
                modifier = Modifier
                    .size(cardWidth, cardHeight)
                    .graphicsLayer {
                        // The page itself is drawn in this place while it covers the card.
                        if (motion.pageCovers(tab.id) || motion.gridVisible) alpha = 0f
                        // Gone early in the fade, or the shadow shows through the card as a gray tint.
                        val lifted = abs(lift.value + fly()) / exitDistance
                        shadowElevation = 10.dp.toPx() * (1f - lifted * 4f).coerceAtLeast(0f)
                        shape = cardShape
                        clip = true
                    }
                    .drawWithContent {
                        // Leave out what the next card covers, up to its rounded corner.
                        val covered = next()?.let {
                            left(index + 1, it.place.value - motion.scroll.value) - left(index, relative()) + DECK_CORNER.toPx()
                        }
                        clipRect(right = min(size.width, covered ?: size.width).coerceAtLeast(0f)) {
                            this@drawWithContent.drawContent()
                        }
                    }
                    .clickable(enabled = !closing && !motion.gridVisible, onClick = onSelect)
                    .pointerInput(tab.id, tab.pinned, g, closing) {
                        if (closing) return@pointerInput
                        val tracker = VelocityTracker()
                        detectVerticalDragGestures(
                            onDragStart = { tracker.resetTracking() },
                            onDragEnd = {
                                val velocity = tracker.calculateVelocity().y
                                val value = lift.value
                                val away = velocity < -flingVelocity || (value < -closeThreshold && velocity < flingVelocity)
                                when {
                                    value < 0f && away && !tab.pinned -> closeAnimated(velocity)
                                    else -> {
                                        if (value > pinThreshold) controller.togglePin(tab.id)
                                        restore(velocity)
                                    }
                                }
                            },
                            onDragCancel = { restore(0f) },
                            onVerticalDrag = { change, amount ->
                                change.consume()
                                // The card itself moves, so track the finger relative to the screen.
                                tracker.addPosition(change.uptimeMillis, change.position + Offset(0f, lift.value))
                                val next = lift.value + if (amount > 0f) amount * 0.6f else amount
                                scope.launch { lift.snapTo(next) }
                            },
                        )
                    },
            ) {
                if (isHome) HomePreview(home, g.width, Modifier.fillMaxSize()) else TabPreview(controller, tab, Modifier.fillMaxSize())
            }
        }
@Composable
internal fun tabTitle(tab: BrowserTab): String = if (tab.url == HOME_PAGE) {
    stringResource(R.string.home_title)
} else {
    tab.title.ifBlank { tabHost(tab.url) }.ifBlank { stringResource(R.string.untitled_tab) }
}

    }
}

/** Last picture of a tab, or its icon and name when there is none. */
@Composable
fun TabPreview(controller: BrowserController, tab: BrowserTab, modifier: Modifier = Modifier) {
    val thumbnail = controller.thumbnailFor(tab.id)?.takeIf { !it.isRecycled }
    when {
        thumbnail != null -> Image(
            bitmap = remember(thumbnail) { thumbnail.asImageBitmap() },
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = Alignment.TopCenter,
            modifier = modifier,
        )
        else -> TabFace(
            controller = controller,
            tab = tab,
            title = tab.title.ifBlank { tabHost(tab.url) }.ifBlank { stringResource(R.string.untitled_tab) },
            modifier = modifier,
        )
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
    chrome: () -> Float,
    onClose: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val touch = with(density) { DeckBar.touchTarget.toPx() }
    val closeFrom = with(density) { (DeckBar.touchTarget + 24.dp).toPx() }
    val titleReach = with(density) { 60.dp.toPx() }
    val actionShown by remember(closeFrom, visible) {
        derivedStateOf { visible() >= closeFrom }
    }
    // In steps, so that the title is not measured again on every frame.
    val step = with(density) { 20.dp.toPx() }
    val shownWidth by remember(visible, step) { derivedStateOf { floor(visible() / step) * step } }
    val isHome = tab.url == HOME_PAGE
    val icon = tabIcon(controller, tab)
    Box(
        modifier = Modifier
            .width(width)
            .height(height)
            .graphicsLayer { alpha = ((chrome() - 0.4f) / 0.6f).coerceIn(0f, 1f) }
            .zIndex(1f),
    ) {
        Row(
            modifier = Modifier
                .layoutWidth { shownWidth }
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
            Spacer(Modifier.width(DeckBar.touchTarget - 14.dp))
        }
        if (actionShown) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .graphicsLayer { translationX = visible() - touch }
                    .requiredSize(DeckBar.touchTarget)
                    .clip(CircleShape)
                    .clickable(enabled = !tab.pinned, onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (tab.pinned) PinIcon else Icons.Filled.Close,
                    contentDescription = stringResource(if (tab.pinned) R.string.pinned_tab else R.string.close),
                    modifier = Modifier.size(18.dp),
                    tint = if (tab.pinned) scheme.primary else scheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
internal fun tabIcon(controller: BrowserController, tab: BrowserTab): Bitmap? {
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
fun TabFavicon(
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

/** The home page itself, made smaller; touches go to the card. */
@Composable
internal fun HomePreview(home: @Composable () -> Unit, pageWidth: Float, modifier: Modifier = Modifier) {
    Box(modifier.clearAndSetSemantics { }) {
        Box(
            Modifier.layout { measurable, constraints ->
                val scale = constraints.maxWidth / pageWidth
                val page = measurable.measure(
                    Constraints.fixed(pageWidth.roundToInt(), (constraints.maxHeight / scale).roundToInt()),
                )
                layout(constraints.maxWidth, constraints.maxHeight) {
                    page.placeWithLayer(0, 0) {
                        transformOrigin = TransformOrigin(0f, 0f)
                        scaleX = scale
                        scaleY = scale
                    }
                }
            },
        ) { home() }
        Box(Modifier.matchParentSize().pointerInput(Unit) { })
@Composable
private fun OrganizeBar(onDone: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.height(DeckBar.height),
        shape = CircleShape,
        color = scheme.surfaceContainer,
        shadowElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(start = 20.dp, end = DeckBar.pad),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.organize_hint),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Button(onClick = onDone, modifier = Modifier.height(DeckBar.field)) { Text(stringResource(R.string.done)) }
        }
    }
}

    }
}

@Composable
private fun DeckBottomBar(
    enabled: Boolean,
    canCloseAll: Boolean,
    tabCount: Int,
    onOrganize: () -> Unit,
    incognito: Boolean,
    onCloseAll: () -> Unit,
    onNewTab: () -> Unit,
    onBack: () -> Unit,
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
            TextButton(
                onClick = onCloseAll,
                enabled = enabled && canCloseAll,
                modifier = Modifier.height(DeckBar.touchTarget),
                colors = ButtonDefaults.textButtonColors(contentColor = scheme.onSurfaceVariant),
                contentPadding = PaddingValues(horizontal = 12.dp),
            ) {
                Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.close_all_tabs), maxLines = 1)
            }
            Button(
                onClick = onNewTab,
                // Not disabled while closed: it would flash gray as the deck fades.
                modifier = Modifier
                    .weight(1f)
                    .height(DeckBar.field),
                contentPadding = PaddingValues(horizontal = 12.dp),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
            if (tabCount > 1) {
                IconButton(onClick = onOrganize, enabled = enabled, modifier = Modifier.size(DeckBar.touchTarget)) {
                    Icon(
                        painterResource(R.drawable.ic_grid),
                        contentDescription = stringResource(R.string.organize_tabs),
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.new_tab), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(
                modifier = Modifier
                    .size(DeckBar.touchTarget)
                    .clip(CircleShape)
                    .clickable(
                        enabled = enabled,
                        onClickLabel = stringResource(R.string.back_to_page),
                        role = Role.Button,
                        onClick = onBack,
                    ),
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        if (incognito) {
                            Icon(
                                painterResource(R.drawable.ic_incognito),
                                contentDescription = stringResource(R.string.incognito_mode),
                                tint = scheme.onSurfaceVariant,
                                modifier = Modifier.size(12.dp),
                            )
                        }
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

private fun tabHost(url: String): String = runCatching { Uri.parse(url).host }
    .getOrNull()
    ?.removePrefix("www.")
    ?.takeIf { it.isNotEmpty() }
    ?: url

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
fun EmptyHint(text: String) {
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
