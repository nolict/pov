package com.pov.browser

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import android.webkit.WebView
import androidx.compose.runtime.mutableStateMapOf
import kotlin.math.sqrt

/** The last picture of every tab, for the cards of the tab deck. */
class TabPictures(private val activity: Activity, private val isOpen: (Long) -> Boolean) {
    private val thumbnails = mutableStateMapOf<Long, Bitmap>()

    fun of(id: Long): Bitmap? = thumbnails[id]

    fun restore(id: Long, picture: Bitmap) {
        thumbnails[id] = picture
    }

    fun remove(id: Long) {
        thumbnails.remove(id)
    }

    fun clear() = thumbnails.clear()

    /** Up to 7 MB each; a small one still shows which tab it is. */
    fun shrinkExcept(activeId: Long) {
        for ((id, picture) in thumbnails.toMap()) {
            if (id == activeId || picture.width <= SMALL_PICTURE_WIDTH) continue
            thumbnails[id] = Bitmap.createScaledBitmap(picture, SMALL_PICTURE_WIDTH, picture.height * SMALL_PICTURE_WIDTH / picture.width, true)
        }
    }

    /** The page as it was on the screen, with the address bar still over its lower edge. */
    private class PageCopy(val tabId: Long, val bitmap: Bitmap) {
        var ready = false

        /** Drawn in the meantime when the picture could not wait; its lower edge completes the copy. */
        var drawn: Bitmap? = null
    }

    private var pageCopy: PageCopy? = null

    /**
     * Copies the pixels of the page from the screen. Call before anything moves or covers it. Drawing the
     * WebView into a bitmap instead leaves out videos and WebGL.
     */
    fun copy(tabId: Long, view: WebView) {
        dropCopy()
        if (!view.isAttachedToWindow || view.width <= 0 || view.height <= 0) return
        val frame = view.parent as? PageFrame ?: return
        val (x, y) = IntArray(2).also(frame::getLocationInWindow)
        val copy = PageCopy(tabId, pictureFor(frame))
        pageCopy = copy
        // The window has no surface while the app is in the background.
        runCatching {
            PixelCopy.request(activity.window, Rect(x, y, x + frame.width, y + frame.height), copy.bitmap, { result ->
                val drawn = copy.drawn
                when {
                    result != PixelCopy.SUCCESS -> if (pageCopy === copy) pageCopy = null
                    drawn == null -> copy.ready = true
                    isOpen(copy.tabId) && thumbnails[copy.tabId] in setOf(drawn, null) -> {
                        val top = barTop(frame, copy.bitmap)
                        val edge = Rect(0, top, copy.bitmap.width, copy.bitmap.height)
                        Canvas(copy.bitmap).drawBitmap(drawn, edge, edge, null)
                        thumbnails[copy.tabId] = copy.bitmap
                    }
                }
            }, Handler(Looper.getMainLooper()))
        }.onFailure { pageCopy = null }
    }

    /** The page went on without a new picture, so the copy is out of date. */
    fun dropCopy() {
        pageCopy = null
    }

    fun copies(tabId: Long): Boolean = pageCopy?.tabId == tabId

    /** Draws the page, or completes the copy made of it. */
    fun capture(tabId: Long, view: WebView) {
        if (!view.isAttachedToWindow || view.width <= 0 || view.height <= 0) return
        val frame = view.parent as? PageFrame ?: return
        val copy = pageCopy?.takeIf { it.tabId == tabId }
        pageCopy = null
        if (copy?.ready == true) {
            val canvas = Canvas(copy.bitmap)
            canvas.clipRect(0, barTop(frame, copy.bitmap), copy.bitmap.width, copy.bitmap.height)
            canvas.drawColor(frame.barColor)
            drawPage(view, canvas)
            thumbnails[tabId] = copy.bitmap
            return
        }
        val bitmap = pictureFor(frame)
        val canvas = Canvas(bitmap)
        canvas.drawColor(frame.barColor)
        drawPage(view, canvas)
        copy?.drawn = bitmap
        if (isBlankThumbnail(bitmap, barTop(frame, bitmap))) return
        thumbnails[tabId] = bitmap
    }

    private fun pictureFor(view: View): Bitmap {
        val budgetWidth = sqrt(PICTURE_PIXEL_BUDGET.toDouble() * view.width / view.height).toInt()
        val width = minOf(view.width, budgetWidth).coerceAtLeast(1)
        val height = (view.height.toFloat() * width / view.width).toInt().coerceAtLeast(1)
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    }

    private fun drawPage(view: WebView, canvas: Canvas) {
        val scale = canvas.width.toFloat() / view.width
        canvas.scale(scale, scale)
        canvas.clipRect(0, 0, view.width, view.height)
        // A view draws its whole content; its parent normally applies the scroll position.
        canvas.translate(-view.scrollX.toFloat(), -view.scrollY.toFloat())
        view.draw(canvas)
    }

    /** Where the address bar, or its shadow on a page behind it, starts in a [picture] of [frame]. */
    private fun barTop(frame: PageFrame, picture: Bitmap): Int {
        val covered = if (frame.paddingBottom > 0) frame.paddingBottom else frame.barSpace + (6 * activity.resources.displayMetrics.density).toInt()
        return picture.height - covered * picture.width / frame.width
    }

    private fun isBlankThumbnail(bitmap: Bitmap, height: Int): Boolean {
        val stepX = (bitmap.width / 6).coerceAtLeast(1)
        val stepY = (height / 6).coerceAtLeast(1)
        val first = bitmap.getPixel(0, 0)
        for (y in stepY until height step stepY) {
            for (x in stepX until bitmap.width step stepX) {
                if (bitmap.getPixel(x, y) != first) return false
            }
        }
        return true
    }

    private companion object {
        /** Enough for a card to be as sharp as the page. */
        const val PICTURE_PIXEL_BUDGET = 1_700_000
        const val SMALL_PICTURE_WIDTH = 360
    }
}
