package com.pov.browser

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private val EDGE = 16.dp
private val CORNER = 16.dp
private val GAP = 12.dp
private val TOP = 8.dp
private val HEADER = 44.dp
private val SCROLL_ZONE = 96.dp
private val SCROLL_SPEED = 900.dp
private const val PICTURE_RATIO = 1.25f

/** Sizes of the grid in pixels. */
internal class GridGeometry(density: Density, width: Float, deck: DeckGeometry) {
    val columns = with(density) { (width / 180.dp.toPx()).toInt().coerceAtLeast(2) }
    val edge = with(density) { EDGE.toPx() }
    val header = with(density) { HEADER.toPx() }
    val tileWidth = (width - 2 * edge - (columns - 1) * with(density) { GAP.toPx() }) / columns

    /** The whole page at the width of a tile; a tile shows its top part. */
    val pageHeight = tileWidth * deck.cardHeight / deck.cardWidth
    val pictureHeight = min(tileWidth * PICTURE_RATIO, pageHeight)
}

/** The tab under the finger. [grab] is where the finger holds its tile. */
internal class HeldTab(val id: Long, val grab: Offset, finger: Offset) {
    var finger by mutableStateOf(finger)
    var released by mutableStateOf(false)

    /** Goes to 1 while the tile glides into its place. */
    val drop = Animatable(0f)
}

/** Holds the touch from the long press in the deck until the tile is dropped in the grid. */
internal class TabMover(
    private val controller: BrowserController,
    private val motion: TabMotion,
    private val scope: CoroutineScope,
) {
    var held by mutableStateOf<HeldTab?>(null)
        private set

    fun pick(at: Offset, deck: DeckGeometry, grid: GridGeometry): Boolean {
        if (motion.organizing) {
            val info = tileAt(at, grid) ?: return false
            held = HeldTab(info.key as Long, at - origin(info, grid), at)
            return true
        }
        if (!motion.open || motion.gridVisible || motion.overview.value < 1f || motion.tabs.size < 2) return false
        val tab = motion.cardAt(at.x, at.y) ?: return false
        val left = deck.leading(motion.tabs.indexOfFirst { it.id == tab.id } - motion.scroll.value)
        val scale = grid.tileWidth / deck.cardWidth
        val y = min((at.y - deck.cardTop) * scale, grid.pictureHeight * 0.9f)
        held = HeldTab(tab.id, Offset((at.x - left) * scale, grid.header + y), at)
        motion.organize(tab.id)
        return true
    }

    fun release() {
        val held = held ?: return
        held.released = true
        scope.launch {
            held.drop.animateTo(1f, spring(Spring.DampingRatioNoBouncy, 700f))
            if (this@TabMover.held === held) this@TabMover.held = null
        }
    }

    /** Once per frame, because the grid knows the new places only after its next layout. */
    fun step(held: HeldTab, grid: GridGeometry, density: Density, seconds: Float): Boolean {
        val state = motion.gridState
        val height = state.layoutInfo.viewportSize.height.toFloat()
        val speed = with(density) {
            edgeScroll(held.finger.y, height - state.layoutInfo.afterContentPadding, SCROLL_ZONE.toPx()) * SCROLL_SPEED.toPx()
        }
        if (speed != 0f) state.dispatchRawDelta(speed * seconds)
        val center = held.finger - held.grab + Offset(grid.tileWidth / 2, (grid.header + grid.pictureHeight) / 2)
        val over = tileAt(center, grid)?.key as Long? ?: return false
        if (over == held.id) return false
        // Or the grid would follow the tab that was first on the screen.
        state.requestScrollToItem(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset)
        controller.moveTab(held.id, motion.tabs.indexOfFirst { it.id == over })
        motion.lastMoved = held.id
        return true
    }

    fun origin(id: Long, grid: GridGeometry): Offset? =
        motion.gridState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }?.let { origin(it, grid) }

    private fun origin(info: LazyGridItemInfo, grid: GridGeometry): Offset =
        Offset(info.offset.x + grid.edge, (info.offset.y - motion.gridState.layoutInfo.viewportStartOffset).toFloat())

    private fun tileAt(at: Offset, grid: GridGeometry): LazyGridItemInfo? =
        motion.gridState.layoutInfo.visibleItemsInfo.firstOrNull { info ->
            val o = origin(info, grid)
            at.x in o.x..o.x + info.size.width && at.y in o.y..o.y + info.size.height
        }
}

/** Scroll direction and strength, -1 to 1, for a finger near the top or the [bottom]. */
internal fun edgeScroll(y: Float, bottom: Float, zone: Float): Float = when {
    y < zone -> ((y - zone) / zone).coerceAtLeast(-1f)
    y > bottom - zone -> ((y - bottom + zone) / zone).coerceAtMost(1f)
    else -> 0f
}

/** Sits above the deck and the grid, so that the drag goes on while one turns into the other. */
@Composable
internal fun Modifier.holdToMove(mover: TabMover, deck: DeckGeometry, grid: GridGeometry): Modifier {
    val haptic = LocalHapticFeedback.current
    return pointerInput(mover, deck, grid) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val moved = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Final)
                    val change = event.changes.firstOrNull { it.id == down.id }
                    if (change == null || !change.pressed || event.changes.size > 1) break
                    if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                }
            }
            if (moved != null || !mover.pick(down.position, deck, grid)) return@awaitEachGesture
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            try {
                while (true) {
                    // Before the cards and the grid, which would take this for a swipe or a tap.
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    event.changes.forEach { it.consume() }
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    mover.held?.finger = change.position
                    if (!change.pressed) break
                }
            } finally {
                mover.release()
            }
        }
    }
}

/** All tabs side by side, to put them in order. */
@Composable
internal fun TabGrid(
    controller: BrowserController,
    motion: TabMotion,
    mover: TabMover,
    deck: DeckGeometry,
    grid: GridGeometry,
    bottomPadding: Float,
    onSelect: (Long) -> Unit,
    home: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val held = mover.held
    LaunchedEffect(held, grid) {
        if (held == null) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (!held.released) {
            val now = withFrameNanos { it }
            if (motion.grid.value > 0.99f && mover.step(held, grid, density, (now - last) / 1e9f)) {
                haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
            }
            last = now
        }
    }
    Box(if (motion.organizing) Modifier.fillMaxSize() else Modifier.fillMaxSize().clearAndSetSemantics { }) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(grid.columns),
            state = motion.gridState,
            modifier = Modifier.fillMaxSize().padding(horizontal = EDGE),
            contentPadding = PaddingValues(top = TOP, bottom = with(density) { bottomPadding.toDp() } + 16.dp),
            horizontalArrangement = Arrangement.spacedBy(GAP),
            verticalArrangement = Arrangement.spacedBy(GAP),
            userScrollEnabled = held == null,
        ) {
            itemsIndexed(motion.tabs, key = { _, tab -> tab.id }) { index, tab ->
                GridTile(
                    controller = controller,
                    motion = motion,
                    tab = tab,
                    index = index,
                    deck = deck,
                    grid = grid,
                    origin = { mover.origin(tab.id, grid) },
                    enabled = held == null && motion.organizing,
                    onSelect = { motion.selectFromGrid(tab.id, onSelect) },
                    home = home,
                    modifier = Modifier
                        .animateItem(placementSpec = spring(Spring.DampingRatioNoBouncy, 500f, IntOffset(1, 1)))
                        // The finger has it.
                        .graphicsLayer { alpha = if (mover.held?.id == tab.id) 0f else 1f },
                )
            }
        }
        val index = motion.tabs.indexOfFirst { it.id == held?.id }
        if (held != null && index >= 0) {
            val position = {
                val free = held.finger - held.grab
                mover.origin(held.id, grid)?.let { lerp(free, it, held.drop.value) } ?: free
            }
            GridTile(
                controller = controller,
                motion = motion,
                tab = motion.tabs[index],
                index = index,
                deck = deck,
                grid = grid,
                origin = position,
                enabled = false,
                onSelect = {},
                home = home,
                lifted = { 1f - held.drop.value },
                modifier = Modifier
                    .requiredWidth(with(density) { grid.tileWidth.toDp() })
                    .graphicsLayer {
                        val at = position()
                        translationX = at.x
                        translationY = at.y
                        val scale = 1f + 0.05f * (1f - held.drop.value) * motion.grid.value
                        scaleX = scale
                        scaleY = scale
                    }
                    .clearAndSetSemantics { },
            )
        }
    }
}

@Composable
private fun GridTile(
    controller: BrowserController,
    motion: TabMotion,
    tab: BrowserTab,
    index: Int,
    deck: DeckGeometry,
    grid: GridGeometry,
    origin: () -> Offset?,
    enabled: Boolean,
    onSelect: () -> Unit,
    home: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    lifted: () -> Float = { 0f },
) {
    val scheme = MaterialTheme.colorScheme
    val title = tabTitle(tab)
    val isHome = tab.url == HOME_PAGE
    val backward = stringResource(R.string.move_tab_backward)
    val forward = stringResource(R.string.move_tab_forward)
    Column(modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(HEADER)
                .padding(start = 4.dp)
                .graphicsLayer { alpha = ((motion.grid.value - 0.4f) / 0.6f).coerceIn(0f, 1f) },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TabFavicon(tabIcon(controller, tab), isHome, title, 16.dp)
            Text(
                text = title,
                modifier = Modifier.weight(1f).clearAndSetSemantics { },
                style = MaterialTheme.typography.labelLarge,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Box(
                modifier = Modifier
                    .size(HEADER)
                    .clip(CircleShape)
                    .clickable(enabled = enabled && !tab.pinned) { motion.closeTab(tab.id) },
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
        Box(
            Modifier
                .clickable(enabled = enabled, onClick = onSelect)
                .semantics {
                    contentDescription = title
                    customActions = listOfNotNull(
                        CustomAccessibilityAction(forward) { controller.moveTab(tab.id, index - 1); true }.takeIf { index > 0 },
                        CustomAccessibilityAction(backward) { controller.moveTab(tab.id, index + 1); true }
                            .takeIf { index < motion.tabs.lastIndex },
                    )
                },
        ) {
            // Without a picture there is only an icon and a name, which must sit in the middle of the tile.
            val whole = isHome || controller.thumbnailFor(tab.id) != null
            Box(
                Modifier.layout { measurable, constraints ->
                    val width = constraints.maxWidth
                    val content = measurable.measure(
                        Constraints.fixed(width, (if (whole) grid.pageHeight else grid.pictureHeight).roundToInt()),
                    )
                    layout(width, grid.pictureHeight.roundToInt()) {
                        content.placeWithLayer(0, 0) {
                            val p = motion.grid.value
                            val scale = 1f + (deck.cardWidth / width - 1f) * (1f - p)
                            // From its place in the deck; read only on the way, or every scroll would redraw it.
                            val target = if (p < 1f) origin() else null
                            if (target != null) {
                                translationX = (deck.leading(index - motion.scroll.value) - target.x) * (1f - p)
                                translationY = (deck.cardTop - target.y - grid.header) * (1f - p)
                            }
                            transformOrigin = TransformOrigin(0f, 0f)
                            scaleX = scale
                            scaleY = scale
                            shadowElevation = (2.dp.toPx() + 14.dp.toPx() * lifted())
                            val height = grid.pageHeight + (grid.pictureHeight - grid.pageHeight) * p
                            shape = PageShape(width.toFloat(), lerp(DECK_CORNER, CORNER, p).toPx() / scale, height)
                            clip = true
                        }
                    }
                },
            ) {
                if (isHome) HomePreview(home, deck.width, Modifier.fillMaxSize()) else TabPreview(controller, tab, Modifier.fillMaxSize())
            }
            if (tab.id == motion.currentTab?.id) {
                Box(
                    Modifier
                        .matchParentSize()
                        .graphicsLayer { alpha = ((motion.grid.value - 0.8f) / 0.2f).coerceIn(0f, 1f) }
                        .border(2.dp, scheme.primary, RoundedCornerShape(CORNER)),
                )
            }
        }
    }
}
