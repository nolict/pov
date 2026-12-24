package com.pov.browser

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.webkit.WebView
import androidx.compose.ui.graphics.toArgb
import kotlin.math.abs

/**
 * WebView with pull-to-refresh at the top of the page. A downward drag is taken over only when it started
 * there and the page had no use for it, so sliders, maps and lists inside the page keep their drags.
 */
class PullRefreshWebView(context: Context, private val onRefresh: () -> Unit) : WebView(context) {
    private val density = resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val refreshAt = 56f * density
    private val maxPull = 96f * density

    private var startX = 0f
    private var startY = 0f
    private var pull = 0f
    private var pulling = false
    private var startedAtTop = false
    private var unused = false
    private var refreshing = false
    private var refreshStartedAt = 0L
    private var settle: ValueAnimator? = null
    private var refreshTimeout: Runnable? = null

    private val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val arcBounds = RectF()

    /**
     * Chromium pauses the video of a page that is out of sight, and pages do so themselves. While this is set they
     * are not told that they are hidden, neither behind another tab nor when Pov itself is in the background.
     */
    var keepsPlaying = false
        set(value) {
            if (field == value) return
            field = value
            if (value) return
            super.onWindowVisibilityChanged(windowVisibility)
            super.onVisibilityChanged(this, visibility)
        }

    override fun onWindowVisibilityChanged(visibility: Int) {
        if (!keepsPlaying || visibility == VISIBLE) super.onWindowVisibilityChanged(visibility)
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        if (!keepsPlaying || visibility == VISIBLE) super.onVisibilityChanged(changedView, visibility)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (refreshing) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                settle?.cancel()
                startX = event.x
                startY = event.y
                pulling = false
                pull = 0f
                startedAtTop = !canScrollVertically(-1)
                unused = false
            }

            MotionEvent.ACTION_MOVE -> {
                val dy = event.y - startY
                val dx = event.x - startX
                if (!pulling && startedAtTop && unused && event.pointerCount == 1 && dy > touchSlop && dy > abs(dx) && !canScrollVertically(-1)) {
                    pulling = true
                    useThemeColors()
                    // The page already saw the down event; cancel its own drag before taking over.
                    val cancel = MotionEvent.obtain(event)
                    cancel.action = MotionEvent.ACTION_CANCEL
                    super.onTouchEvent(cancel)
                    cancel.recycle()
                }
                if (pulling) {
                    pull = (dy * 0.5f).coerceIn(0f, maxPull)
                    invalidate()
                    return true
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (pulling) {
                    pulling = false
                    if (event.actionMasked == MotionEvent.ACTION_UP && pull >= refreshAt) startRefresh() else settleBack()
                    return true
                }
            }
        }
        return super.onTouchEvent(event)
    }

    /** Chromium reports here the part of a drag that neither a script nor any scrolling element took. */
    override fun onOverScrolled(scrollX: Int, scrollY: Int, clampedX: Boolean, clampedY: Boolean) {
        super.onOverScrolled(scrollX, scrollY, clampedX, clampedY)
        if (clampedY) unused = true
    }

    private fun useThemeColors() {
        val scheme = systemColors(context, dark = resources.configuration.isNight())
        circlePaint.color = scheme.surfaceContainerHighest.toArgb()
        arcPaint.color = scheme.primary.toArgb()
    }

    private fun settleBack() {
        settle = ValueAnimator.ofFloat(pull, 0f).apply {
            duration = 160L
            addUpdateListener {
                pull = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun startRefresh() {
        refreshing = true
        refreshStartedAt = SystemClock.uptimeMillis()
        pull = 0f
        settle?.cancel()
        invalidate()
        onRefresh()
        refreshTimeout?.let { removeCallbacks(it) }
        val timeout = Runnable { finishRefresh() }
        refreshTimeout = timeout
        postDelayed(timeout, 10_000L)
        postInvalidateOnAnimation()
    }

    /** Called when the page finishes loading or fails, ending the spinning indicator. */
    fun finishRefresh() {
        if (!refreshing) return
        refreshing = false
        refreshTimeout?.let { removeCallbacks(it) }
        refreshTimeout = null
        invalidate()
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (!refreshing && pull <= 0f) return
        val radius = 18f * density
        val cx = width / 2f
        val cy = if (refreshing) 20f * density + radius else 12f * density + pull * 0.6f + radius
        canvas.drawCircle(cx, cy, radius, circlePaint)
        val half = radius * 0.55f
        arcBounds.set(cx - half, cy - half, cx + half, cy + half)
        val sweep = if (refreshing) 280f else 30f + 330f * (pull / refreshAt).coerceIn(0f, 1f)
        val start = if (refreshing) {
            ((SystemClock.uptimeMillis() - refreshStartedAt) % 900L) * 360f / 900f
        } else {
            -90f
        }
        canvas.drawArc(arcBounds, start, sweep, false, arcPaint)
        if (refreshing) postInvalidateOnAnimation()
    }

    override fun onDetachedFromWindow() {
        finishRefresh()
        settle?.cancel()
        super.onDetachedFromWindow()
    }
}

private fun Configuration.isNight() = uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
