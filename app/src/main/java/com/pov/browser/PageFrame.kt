package com.pov.browser

import android.content.Context
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout

/** Holds the pages of the tabs. */
class PageFrame(context: Context) : FrameLayout(context) {
    /** Pixels the address bar covers at the lower edge. The page runs behind it, or ends above it with a bottom padding. */
    var barSpace = 0

    /** A video plays at the lower edge, so its color changes all the time. */
    var edgeMoves = false

    /** Fills the space of the address bar when the page ends above it. */
    var barColor = Color.TRANSPARENT
        set(value) {
            field = value
            setBackgroundColor(value)
        }

    /**
     * Moves [view] here. From another [PageFrame] of the same window it does so without leaving the window, as
     * Chromium would take that for a page that was hidden and pause what it plays.
     */
    fun take(view: View) {
        val from = view.parent as? ViewGroup
        val params = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        if (from is PageFrame && from.windowToken != null && from.windowToken == windowToken) {
            from.detachViewFromParent(view)
            attachViewToParent(view, childCount, params)
            requestLayout()
        } else {
            from?.removeView(view)
            addView(view, params)
        }
    }
}

/** Holds the video that fills the screen, which would tell the page itself that Pov went to the background. */
class FullscreenFrame(context: Context, private val keepsPlaying: () -> Boolean) : FrameLayout(context) {
    override fun dispatchWindowVisibilityChanged(visibility: Int) {
        if (visibility == VISIBLE || !keepsPlaying()) super.dispatchWindowVisibilityChanged(visibility)
    }
}
