package com.pov.browser

import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Build
import android.util.Rational
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import androidx.lifecycle.Lifecycle

/** Picture-in-picture: Android shows the video that was offered last when the user leaves the app. */
class SmallWindow(private val activity: ComponentActivity, private val onLeft: (closed: Boolean) -> Unit) {
    var open by mutableStateOf(false)
        private set

    private class Offer(val page: View, val place: VideoPlace, val width: Int, val height: Int, val params: PictureInPictureParams?)

    private val supported = activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    private var offer: Offer? = null
    private var offered: Any? = null
    private var shrunk: Offer? = null

    private val onChange = Consumer<PictureInPictureModeChangedInfo> { info ->
        if (info.isInPictureInPictureMode) enter() else leave()
    }

    // Android 12 and later enter by themselves, also with a swipe up.
    private val onLeaveHint = Runnable {
        val offer = offer
        if (offer?.params != null && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            runCatching { activity.enterPictureInPictureMode(offer.params) }
        }
    }

    private val onLayout = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> fit() }

    init {
        if (supported) {
            activity.addOnPictureInPictureModeChangedListener(onChange)
            activity.addOnUserLeaveHintListener(onLeaveHint)
        }
    }

    /** [page] is what shows the video, at [place]; without them leaving the app opens no window. */
    fun offer(page: View?, place: VideoPlace?) {
        if (!supported) return
        val shown = place?.takeIf { it.shown && page != null && page.width > 0 }
        if (open) {
            // The page left fullscreen or moved the video; the window itself stays as it is.
            if (page != null && shown != null) shrink(page, shown)
            return
        }
        val key = shown?.let { listOf(page, it, page?.width, page?.height) }
        if (key == offered) return
        offered = key
        if (shown == null || page == null) {
            offer = null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setParams(PictureInPictureParams.Builder().setAutoEnterEnabled(false).build())
            }
            return
        }
        val ratio = (shown.width * page.width / (shown.height * page.height)).coerceIn(MIN_RATIO, MAX_RATIO)
        val params = PictureInPictureParams.Builder()
            .setAspectRatio(Rational((ratio * 1000).toInt(), 1000))
            .setSourceRectHint(boundsOf(page, shown))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) params.setAutoEnterEnabled(true)
        offer = Offer(page, shown, page.width, page.height, params.build()).also { setParams(params.build()) }
    }

    fun close() {
        if (!supported) return
        offer(null, null)
        activity.removeOnPictureInPictureModeChangedListener(onChange)
        activity.removeOnUserLeaveHintListener(onLeaveHint)
    }

    private fun setParams(params: PictureInPictureParams) {
        // Some phones forbid it although they report the feature.
        runCatching { activity.setPictureInPictureParams(params) }
    }

    private fun boundsOf(page: View, place: VideoPlace): Rect {
        val at = IntArray(2).also(page::getLocationInWindow)
        val left = at[0] + (place.left * page.width).toInt()
        val top = at[1] + (place.top * page.height).toInt()
        return Rect(left, top, left + (place.width * page.width).toInt(), top + (place.height * page.height).toInt())
    }

    /** The page keeps its size, so that it does not rearrange itself, and only its video is moved into the window. */
    private fun enter() {
        open = true
        offer?.let(::shrink)
    }

    private fun shrink(page: View, place: VideoPlace) {
        val current = shrunk
        when {
            current?.page !== page -> {
                restore()
                shrink(Offer(page, place, page.width, page.height, null))
            }
            current.place != place -> {
                shrunk = Offer(page, place, current.width, current.height, null)
                fit()
            }
        }
    }

    private fun shrink(current: Offer) {
        val page = current.page
        shrunk = current
        page.pivotX = 0f
        page.pivotY = 0f
        page.layoutParams = page.layoutParams.apply {
            width = current.width
            height = current.height
        }
        (page.parent as? View)?.addOnLayoutChangeListener(onLayout)
        fit()
    }

    private fun fit() {
        val current = shrunk ?: return
        val page = current.page
        val window = page.parent as? View ?: return
        val place = current.place
        val width = place.width * current.width
        val height = place.height * current.height
        val scale = minOf(window.width / width, window.height / height)
        page.scaleX = scale
        page.scaleY = scale
        page.translationX = (window.width - width * scale) / 2 - place.left * current.width * scale
        page.translationY = (window.height - height * scale) / 2 - place.top * current.height * scale
    }

    private fun leave() {
        if (!open) return
        open = false
        restore()
        // Back in the app it is at least started; otherwise the user closed the window.
        onLeft(!activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }

    private fun restore() {
        val page = shrunk?.page ?: return
        shrunk = null
        (page.parent as? View)?.removeOnLayoutChangeListener(onLayout)
        page.scaleX = 1f
        page.scaleY = 1f
        page.translationX = 0f
        page.translationY = 0f
        page.layoutParams = page.layoutParams?.apply {
            width = ViewGroup.LayoutParams.MATCH_PARENT
            height = ViewGroup.LayoutParams.MATCH_PARENT
        } ?: return
    }

    private companion object {
        // What Android accepts, with some room for rounding.
        const val MIN_RATIO = 0.42f
        const val MAX_RATIO = 2.38f
    }
}
