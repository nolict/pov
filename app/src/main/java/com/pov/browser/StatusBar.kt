package com.pov.browser

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import android.view.ViewTreeObserver
import android.view.Window
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.core.view.WindowCompat
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine

/** The space of the back, home and recents buttons; empty with gestures, where the page may run to the screen edge. */
val WindowInsets.Companion.navigationButtons: WindowInsets
    // The smaller of the two: before Android 11 tappableElement can contain the keyboard.
    @Composable get() = navigationBars.exclude(navigationBars.exclude(tappableElement))

/** Paints the status bar in the color at the top edge of [page], or the theme color when [page] is null. */
@Composable
fun StatusBarBackground(window: Window, page: View?) {
    var pageColor by remember { mutableStateOf<Color?>(null) }
    LaunchedEffect(page) {
        if (page == null) {
            pageColor = null
            return@LaunchedEffect
        }
        val draws = Channel<Unit>(Channel.CONFLATED)
        val listener = ViewTreeObserver.OnDrawListener { draws.trySend(Unit) }
        draws.trySend(Unit)
        page.viewTreeObserver.addOnDrawListener(listener)
        try {
            for (draw in draws) {
                // Wait first: the frame being drawn is not on screen yet.
                delay(SAMPLE_INTERVAL_MS)
                pageColor = topEdgeColor(window, page)
            }
        } finally {
            page.viewTreeObserver.removeOnDrawListener(listener)
        }
    }
    val target = pageColor ?: MaterialTheme.colorScheme.background
    val color by animateColorAsState(target, tween(200), label = "statusBar")
    val darkIcons = target.luminance() > 0.4f
    val darkTheme = isSystemInDarkTheme()
    // The navigation buttons stand on the theme background, not on the page.
    val darkButtons = MaterialTheme.colorScheme.background.luminance() > 0.4f
    LaunchedEffect(darkIcons, darkButtons, darkTheme) {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = darkIcons
            isAppearanceLightNavigationBars = darkButtons
        }
    }
    Spacer(
        Modifier
            .fillMaxWidth()
            .windowInsetsTopHeight(WindowInsets.statusBars)
            .background(color),
    )
}

private suspend fun topEdgeColor(window: Window, page: View): Color? {
    if (!page.isAttachedToWindow || page.width <= 0 || page.height <= EDGE_OFFSET_PX) return null
    val (x, y) = IntArray(2).also(page::getLocationInWindow)
    val edge = Rect(x, y + EDGE_OFFSET_PX, x + page.width, y + EDGE_OFFSET_PX + 1)
    val bitmap = Bitmap.createBitmap(SAMPLES, 1, Bitmap.Config.ARGB_8888)
    val copied = suspendCancellableCoroutine { result ->
        // The window has no surface while the app is in the background.
        runCatching {
            PixelCopy.request(window, edge, bitmap, { result.resume(it == PixelCopy.SUCCESS) }, Handler(Looper.getMainLooper()))
        }.onFailure { result.resume(false) }
    }
    if (!copied) return null
    val pixels = IntArray(SAMPLES).also { bitmap.getPixels(it, 0, SAMPLES, 0, 0, SAMPLES, 1) }
    return dominantColor(pixels)?.let(::Color)
}

/** The color shared by most of [pixels], or null for images and gradients. */
internal fun dominantColor(pixels: IntArray): Int? {
    fun near(a: Int, b: Int) = intArrayOf(16, 8, 0).all { abs((a shr it and 0xFF) - (b shr it and 0xFF)) <= 10 }
    val best = pixels.maxByOrNull { color -> pixels.count { near(color, it) } } ?: return null
    return best.takeIf { pixels.count { near(best, it) } >= pixels.size * 0.6f }
}

private const val SAMPLE_INTERVAL_MS = 200L
private const val EDGE_OFFSET_PX = 2
private const val SAMPLES = 20
