package com.pov.browser

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Drives every movement between the page, the tab deck and neighbouring tabs.
 * Attaching a WebView is slow, so the tab is switched only once a movement has come to rest; until then
 * [cover] shows the picture of the incoming tab.
 */
@Stable
class TabMotion(private val controller: BrowserController, private val scope: CoroutineScope) {
    /** 0 shows the page, 1 shows the deck. */
    val overview = Animatable(0f)

    /** Deck position, in cards. */
    val scroll = Animatable(0f)

    /** Horizontal page offset in pixels while switching to a neighbouring tab. */
    val slide = Animatable(0f)

    /** 0 shows the deck, 1 shows the grid in which tabs are put in order. */
    val grid = Animatable(0f)
    val gridState = LazyGridState()
    var organizing by mutableStateOf(false)
        private set
    var lastMoved: Long? = null
    private var gridJob: Job? = null
    val gridVisible: Boolean by derivedStateOf { organizing || grid.value > 0f }
    private val enter = Animatable(1f)
    private val pageAlpha = Animatable(1f)
    private val coverAlpha = Animatable(0f)

    var open by mutableStateOf(false)
        private set
    var geometry by mutableStateOf<DeckGeometry?>(null)

    /** Set to make every unpinned card fly away before the tabs are closed. */
    var closeAll by mutableStateOf(false)

    /** Set to bring the closed tabs back from where they flew to. */
    var undoClose by mutableStateOf(false)
    var neighbour by mutableStateOf<BrowserTab?>(null)
        private set
    var cover by mutableStateOf<BrowserTab?>(null)
        private set
    private var pendingId by mutableStateOf<Long?>(null)
    private var entering by mutableStateOf(false)
    private var emptied by mutableStateOf(false)
    private var revealing by mutableStateOf(false)
    private var rawSlide = 0f
    private var rawOverview = 0f
    private var settling: Job? = null
    private var reveal: Job? = null

    val tabs: List<BrowserTab> get() = controller.tabs

    /** The tab the user is heading to, which the address bar should already describe. */
    val currentTab: BrowserTab? by derivedStateOf {
        pendingId?.let { id -> controller.tabs.firstOrNull { it.id == id } } ?: controller.activeTab
    }
    val currentIndex: Int by derivedStateOf {
        tabs.indexOfFirst { it.id == currentTab?.id }.takeIf { it >= 0 } ?: tabs.lastIndex.coerceAtLeast(0)
    }
    val deckVisible: Boolean by derivedStateOf { overview.value > 0f || open }

    /** Set shortly after the start: building the hidden deck takes long and would hold up the first frame. */
    var deckPrepared by mutableStateOf(false)
    val deckComposed: Boolean get() = deckPrepared || deckVisible
    val pageVisible: Boolean by derivedStateOf { pageAlpha.value > 0f }

    fun pageCovers(id: Long): Boolean = pageAlpha.value == 1f && !entering && currentTab?.id == id

    /** A finger is down on the shield that covers the page while the deck opens. */
    var shieldHeld by mutableStateOf(false)

    /** The card at this point of the screen, also while the deck is still moving. */
    fun cardAt(x: Float, y: Float): BrowserTab? {
        val g = geometry ?: return null
        val p = overview.value
        val scale = (g.width + (g.cardWidth - g.width) * p) / g.cardWidth
        val anchor = g.leading(currentIndex - scroll.value)
        val deckX = (x - anchor * p) / scale + anchor
        val deckY = (y - g.cardTop * p) / scale + g.cardTop
        if (deckY < g.cardTop || deckY > g.cardTop + g.cardHeight) return null
        val index = tabs.indices.firstOrNull { index ->
            val left = g.leading(index - scroll.value)
            deckX in left..left + g.cardWidth
        }
        return index?.let(tabs::get)
    }

    /** How far the deck controls replace the address bar. */
    val chrome: Float get() = if (entering) overview.value * (1f - enter.value) else overview.value

    /** [cover] hides the page of the last tab. */
    val pageCovered: Boolean by derivedStateOf { cover != null && pendingId != null }

    private val pageAtRest: Boolean get() = overview.value == 0f && slide.value == 0f && !open

    private val slideSpan: Float get() = (geometry?.width ?: 1f) * SLIDE_SPAN

    // ---- Page and deck ----

    private var copied = false

    /** A finger is on the address bar: copying the page takes several frames, so do it before anything moves. */
    fun touchBar() {
        if (!pageAtRest) return
        controller.copyPage()
        copied = true
    }

    /** The finger is up; without a movement nobody needs the copy. */
    fun releaseBar() {
        if (copied && pageAtRest) controller.dropPageCopy()
        copied = false
    }

    private fun copyPage() {
        if (pageAtRest && !copied) controller.copyPage()
        copied = false
    }

    fun startOverviewDrag() {
        settlePending()
        rawOverview = overview.value
        copyPage()
        if (overview.value == 0f) scope.launch { scroll.snapTo(currentIndex.toFloat()) }
    }

    fun dragOverview(dy: Float) {
        val g = geometry ?: return
        rawOverview = (rawOverview - dy / g.travel).coerceIn(0f, 1f)
        val value = rawOverview
        scope.launch { overview.snapTo(value) }
    }

    fun endOverviewDrag(velocityY: Float) {
        val velocity = -velocityY / (geometry?.travel ?: 1f)
        val up = if (abs(velocity) > 1.2f) velocity > 0f else rawOverview > 0.35f
        if (up) openDeck(velocity) else closeDeck(velocity = velocity)
    }

    /** [clear] is false while something, such as the suggestions, still covers the page. */
    fun openDeck(velocity: Float = 0f, clear: Boolean = true) {
        settlePending()
        if (clear) copyPage()
        open = true
        move {
            if (overview.value == 0f) scroll.snapTo(currentIndex.toFloat())
            overview.animateTo(1f, settleSpring(0.003f), velocity)
            // One frame at rest first: taking the picture blocks the main thread.
            withFrameNanos { }
            controller.captureActiveThumbnail()
            controller.deckOpen = true
            pageAlpha.animateTo(0f, tween(FADE_MS))
        }
    }

    /** Returns to the page of tab [id], growing it out of its card. */
    fun closeDeck(id: Long? = currentTab?.id, velocity: Float = 0f) {
        val tab = controller.tabs.firstOrNull { it.id == id } ?: return
        val index = tabs.indexOfFirst { it.id == id }
        open = false
        organizing = false
        if (grid.value > 0f) scope.launch { grid.snapTo(0f) }
        controller.dropPageCopy()
        pendingId = tab.id
        if (!controller.isPageAttached(tab.id)) showCover(tab)
        move {
            // Building the cover takes a long frame; start moving after it.
            if (cover != null) repeat(2) { withFrameNanos { } }
            launch { pageAlpha.animateTo(1f, tween(FADE_MS)) }
            if (index >= 0) launch { scroll.animateTo(index.toFloat(), settleSpring(0.001f)) }
            overview.animateTo(0f, settleSpring(0.003f), velocity)
            commit(tab.id)
        }
    }

    fun openNewTab(clear: Boolean = true) {
        settlePending()
        val fromDeck = open
        if (!fromDeck) {
            if (clear) copyPage()
            controller.captureActiveThumbnail()
        }
        open = false
        entering = true
        controller.deckOpen = false
        clearCover()
        controller.newTab(openerId = controller.activeTabId)
        enterPage(fromDeck)
    }

    fun closeTab(id: Long) = close { controller.closeTab(id, undoable = true) }

    fun closeAllTabs() = close(controller::closeAllTabs)

    /** When nothing is left the deck gives way to the home page: a new card in it looks like a tab that will not close. */
    private fun close(block: () -> Unit) {
        val before = tabs.map { it.id }
        block()
        // An incognito session ends with its last tab and has no home page to show.
        val home = tabs.singleOrNull()?.takeIf { it.id !in before } ?: return
        settlePending()
        emptied = true
        open = false
        organizing = false
        scope.launch { grid.snapTo(0f) }
        entering = true
        controller.deckOpen = false
        clearCover()
        controller.selectTab(home.id, capture = false)
        enterPage(fromDeck = true)
    }

    private fun enterPage(fromDeck: Boolean) {
        move {
            enter.snapTo(0f)
            pageAlpha.snapTo(1f)
            if (!fromDeck) overview.snapTo(0f)
            enter.animateTo(1f, tween(ENTER_MS, easing = LinearOutSlowInEasing))
            overview.snapTo(0f)
            entering = false
            emptied = false
        }
    }

    // ---- Deck and grid ----

    /** Turns the deck into the grid, with tab [id] on the screen. */
    fun organize(id: Long? = currentTab?.id) {
        if (!open) return
        gridJob?.cancel()
        lastMoved = null
        organizing = true
        gridState.requestScrollToItem((tabs.indexOfFirst { it.id == id } - 2).coerceAtLeast(0))
        gridJob = scope.launch {
            // Building the grid takes a long frame; start moving after it.
            repeat(2) { withFrameNanos { } }
            grid.animateTo(1f, settleSpring(0.001f))
        }
    }

    /** Back to the deck, at the tab that was moved last. */
    fun stopOrganizing() {
        val focus = tabs.firstOrNull { it.id == lastMoved } ?: currentTab
        leaveGrid(focus?.id) { grid.animateTo(0f, settleSpring(0.001f)) }
    }

    fun selectFromGrid(id: Long, onSelect: (Long) -> Unit) = leaveGrid(id) {
        grid.animateTo(0f, tween(160))
        onSelect(id)
    }

    private fun leaveGrid(id: Long?, block: suspend () -> Unit) {
        organizing = false
        gridJob?.cancel()
        gridJob = scope.launch {
            scroll.snapTo(tabs.indexOfFirst { it.id == id }.coerceAtLeast(0).toFloat())
            block()
        }
    }

    // ---- Neighbouring tabs ----

    fun startSlideDrag() {
        val running = slide.value
        val target = pendingId
        if (target != null && neighbour != null) {
            // Grabbed before the last switch came to rest: finish it and carry on from the same place.
            settling?.cancel()
            val rest = running - sign(running) * slideSpan
            commit(target)
            rawSlide = rest
        } else {
            settlePending()
            copyPage()
            rawSlide = running
        }
        dragSlide(0f)
    }

    fun dragSlide(dx: Float) {
        rawSlide += dx
        val next = neighbourAt(if (rawSlide < 0f) 1 else -1)
        neighbour = next
        val value = if (next != null) rawSlide.coerceIn(-slideSpan, slideSpan) else rubberBand(rawSlide, slideSpan)
        scope.launch { slide.snapTo(value) }
    }

    fun endSlideDrag(velocityX: Float, flingVelocity: Float) {
        val next = neighbour
        val offset = if (next == null) 0f else rawSlide
        val go = offset != 0f &&
            if (abs(velocityX) > flingVelocity) sign(velocityX) == sign(offset) else abs(offset) > slideSpan * 0.4f
        if (next != null && go) finishSlide(next, sign(offset), velocityX) else cancelSlide(velocityX)
    }

    private fun finishSlide(next: BrowserTab, direction: Float, velocity: Float) {
        pendingId = next.id
        move {
            slide.animateTo(direction * slideSpan, settleSpring(0.5f), velocity)
            showCover(next)
            slide.snapTo(0f)
            neighbour = null
            // Let the cover reach the screen before the main thread is busy with the WebView.
            repeat(2) { withFrameNanos { } }
            commit(next.id)
        }
    }

    private fun cancelSlide(velocity: Float) {
        controller.dropPageCopy()
        move {
            slide.animateTo(0f, settleSpring(0.5f), velocity)
            neighbour = null
        }
    }

    private fun currentIndexOfAll() = controller.tabs.indexOfFirst { it.id == controller.activeTabId }

    private fun neighbourAt(delta: Int): BrowserTab? = controller.tabs.getOrNull(currentIndexOfAll() + delta)

    // ---- Shared ----

    /** Runs one movement at a time; a new one takes over from wherever the last one was. */
    private fun move(block: suspend CoroutineScope.() -> Unit) {
        settling?.cancel()
        settling = scope.launch(block = block)
    }

    /** Applies a switch that is still waiting for its movement to end. */
    private fun settlePending() {
        val id = pendingId
        settling?.cancel()
        if (entering) {
            entering = false
            emptied = false
            scope.launch { overview.snapTo(0f) }
        }
        if (id != null) {
            if (neighbour != null) {
                controller.tabs.firstOrNull { it.id == id }?.let(::showCover)
                neighbour = null
                scope.launch { slide.snapTo(0f) }
            }
            commit(id)
        }
    }

    private fun commit(id: Long) {
        val fromDeck = controller.deckOpen
        controller.deckOpen = false
        pendingId = null
        controller.selectTab(id, capture = !fromDeck)
        val covered = cover ?: return
        reveal?.cancel()
        reveal = scope.launch {
            withTimeoutOrNull(REVEAL_TIMEOUT_MS) {
                suspendCancellableCoroutine { drawn -> controller.afterPageDraw(id) { if (drawn.isActive) drawn.resume(Unit) } }
            }
            coverAlpha.snapTo(1f)
            revealing = true
            coverAlpha.animateTo(0f, tween(FADE_MS))
            if (cover === covered) cover = null
        }
    }

    private fun showCover(tab: BrowserTab) {
        reveal?.cancel()
        revealing = false
        cover = tab
    }

    private fun clearCover() {
        reveal?.cancel()
        cover = null
    }

    // ---- Layers, read while drawing so that no frame recomposes ----

    fun pageLayer(layer: GraphicsLayerScope) = with(layer) {
        val g = geometry
        val p = overview.value
        alpha = pageAlpha.value
        if (entering) {
            alpha = enter.value
            translationY = (1f - enter.value) * ENTER_OFFSET.toPx()
        } else if (g != null && p > 0f) {
            val relative = currentIndex - scroll.value
            val scale = 1f + (g.cardWidth / g.width - 1f) * p
            transformOrigin = TransformOrigin(0f, 0f)
            scaleX = scale
            scaleY = scale
            translationX = g.leading(relative) * p
            translationY = g.cardTop * p
            shape = PageShape(g.width, DECK_CORNER.toPx() * p / scale)
            clip = true
        } else {
            translationX = slide.value
        }
    }

    fun coverLayer(layer: GraphicsLayerScope) {
        layer.alpha = if (revealing) coverAlpha.value else 1f
    }

    fun neighbourLayer(layer: GraphicsLayerScope) {
        val offset = slide.value
        layer.translationX = offset - sign(offset) * slideSpan
    }

    /** Zooms the whole deck so that the current card and the page always cover each other. */
    fun deckLayer(layer: GraphicsLayerScope) = with(layer) {
        val g = geometry
        val p = overview.value
        if (g == null || p <= 0f || emptied) {
            alpha = 0f
            return@with
        }
        val scale = (g.width + (g.cardWidth - g.width) * p) / g.cardWidth
        val x = g.leading(currentIndex - scroll.value)
        transformOrigin = TransformOrigin(0f, 0f)
        scaleX = scale
        scaleY = scale
        translationX = x * p - x * scale
        translationY = g.cardTop * p - g.cardTop * scale
    }

    private companion object {
        const val SLIDE_SPAN = 1.04f
        const val FADE_MS = 100
        const val ENTER_MS = 200
        const val REVEAL_TIMEOUT_MS = 500L
        val ENTER_OFFSET = 32.dp
    }
}

internal val DECK_CORNER = 28.dp

internal class PageShape(private val width: Float, private val radius: Float, private val height: Float = Float.MAX_VALUE) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(0f, 0f, max(width, 0f), min(size.height, height), CornerRadius(radius)))
}

private fun settleSpring(threshold: Float) =
    spring(Spring.DampingRatioNoBouncy, stiffness = 420f, visibilityThreshold = threshold)

private fun rubberBand(offset: Float, span: Float): Float = sign(offset) * span * 0.12f * (1f - 1f / (abs(offset) / span * 4f + 1f))

/** Where the deck comes to rest and the spring that gets it there without a change of speed at release. */
internal data class DeckSettle(val target: Int, val stiffness: Float)

/** [velocity] is in cards per second. */
internal fun deckSettle(scroll: Float, velocity: Float, count: Int): DeckSettle {
    val last = (count - 1).coerceAtLeast(0)
    var target = (scroll + velocity / FLING_FRICTION).roundToInt()
    // A flick always reaches at least the next card.
    if (velocity > MIN_FLING) target = max(target, ceil(scroll).toInt())
    if (velocity < -MIN_FLING) target = min(target, floor(scroll).toInt())
    target = target.coerceIn(0, last)
    val distance = target - scroll
    // A critically damped spring starts without a jolt when omega = 2v / distance.
    val omega = if (distance * velocity > 0f) (2f * abs(velocity / distance)).coerceIn(10f, 24f) else 18f
    return DeckSettle(target, omega.pow(2))
}

private const val FLING_FRICTION = 5f
private const val MIN_FLING = 0.8f
