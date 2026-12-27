package com.pov.browser

import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.WebView
import androidx.compose.runtime.mutableStateMapOf
import androidx.webkit.JavaScriptReplyProxy
import java.util.concurrent.CompletableFuture
import org.json.JSONObject

/** What the pages of the tabs play, and the media notification for it. */
class TabMedia(
    private val activity: Activity,
    private val incognito: Boolean,
    private val openIntent: (Long) -> Intent,
    private val viewOf: (Long) -> WebView?,
    private val activeTab: () -> Long,
    private val iconOf: (Long) -> Bitmap?,
    private val headersFor: (Long, WebView) -> ((String) -> Map<String, String>)?,
    private val onChange: () -> Unit,
    /** Width by height of the video that fills the screen, 0 when there is none in it, or -1 until it has loaded. */
    private val onFullscreenShape: (tabId: Long, ratio: Float) -> Unit,
) {
    internal class Playing(val frame: String, val source: MediaSource, var now: NowPlaying) {
        var place: VideoPlace? = null
        var art: Bitmap? = null
        /** Empty until the first look for a picture. */
        var artUrl: String? = ""
    }

    /** Only the one behind the media notification is here. */
    private val playing = mutableStateMapOf<Long, Playing>()
    private val playback = MediaPlayback.get(activity)
    val any: Boolean get() = playing.isNotEmpty()
    val tabs: Set<Long> get() = playing.keys

    /** The video that plays in a tab. */
    internal fun video(tabId: Long): Playing? = playing[tabId]?.takeIf { it.now.playing && it.now.ratio > 0f }

    fun pause(tabId: Long) {
        playing[tabId]?.source?.send?.invoke("pause", 0.0)
    }

    fun onMessage(tabId: Long, view: WebView, message: String?, fromPage: Boolean, reply: JavaScriptReplyProxy) {
        val data = runCatching { JSONObject(message.orEmpty()) }.getOrNull() ?: return
        val known = playing[tabId]
        val frame = data.optString("frame")
        when (data.optString("type")) {
            "gone" -> if (known?.frame == frame) end(tabId)
            "shape" -> onFullscreenShape(tabId, data.optDouble("ratio", 0.0).toFloat())
            "place" -> if (known != null && fromPage) {
                known.place = parseVideoPlace(data)
                onChange()
            }
            "state" -> {
                val now = parseNowPlaying(data).let {
                    // The notification can be read by anyone who sees the phone.
                    if (incognito) it.copy(title = activity.getString(R.string.incognito_mode), artist = "", album = "", art = null) else it
                }
                val media = known?.takeIf { it.frame == frame } ?: run {
                    if (!now.playing) return
                    Playing(frame, mediaSource(tabId, reply), now).also {
                        it.place = known?.place
                        playing[tabId] = it
                    }
                }
                media.now = now
                (view as? PullRefreshWebView)?.keepsPlaying = true
                playback.update(media.source, now, media.art)
                loadArt(tabId, media, view)
                onChange()
            }
        }
    }

    private fun mediaSource(tabId: Long, reply: JavaScriptReplyProxy): MediaSource {
        lateinit var source: MediaSource
        source = MediaSource(
            open = PendingIntent.getActivity(activity, 0, openIntent(tabId), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
            send = { action, time -> reply.postMessage(JSONObject().put("action", action).put("time", time).toString()) },
            released = {
                // Another frame of the same page may have taken over.
                if (playing[tabId]?.source === source) {
                    playing.remove(tabId)
                    val view = viewOf(tabId) as? PullRefreshWebView
                    view?.keepsPlaying = false
                    if (view != null && tabId != activeTab()) (view.parent as? ViewGroup)?.removeView(view)
                    onChange()
                }
            },
        )
        return source
    }

    private fun loadArt(tabId: Long, media: Playing, view: WebView) {
        val url = media.now.art
        if (url == media.artUrl) return
        media.artUrl = url
        media.art = null
        val headers = headersFor(tabId, view) ?: return
        val icon = if (incognito) null else iconOf(tabId)
        CompletableFuture.supplyAsync { url?.let { runCatching { loadHeldImage(it, headers)?.preview }.getOrNull() } ?: icon }
            .thenAccept { art ->
                activity.runOnUiThread {
                    if (art == null || playing[tabId] !== media || media.artUrl != url) return@runOnUiThread
                    media.art = art
                    playback.update(media.source, media.now, art)
                }
            }
    }

    fun end(tabId: Long) {
        playing[tabId]?.let { playback.end(it.source) }
    }

    fun endAll() = playing.keys.toList().forEach(::end)
}
