package com.pov.browser.extensions

import android.app.ActivityManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.PixelCopy
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.webkit.JavaScriptExecutionException
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewOutcomeReceiver
import com.pov.browser.BrowserController
import com.pov.browser.HeldImage
import com.pov.browser.PageFrame
import com.pov.browser.R
import com.pov.browser.SharedImages
import com.pov.browser.adblock.SiteKey
import com.pov.browser.toast
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

/** A part of a page in CSS pixels from its upper left corner. */
internal data class PageArea(val x: Double, val y: Double, val width: Double, val height: Double) {
    fun toJson(): JSONObject = JSONObject().put("x", x).put("y", y).put("width", width).put("height", height)

    companion object {
        fun parse(json: JSONObject): PageArea {
            val area = PageArea(json.getDouble("x"), json.getDouble("y"), json.getDouble("width"), json.getDouble("height"))
            if (listOf(area.x, area.y, area.width, area.height).any { !it.isFinite() } || area.width < 1 || area.height < 1) {
                throw InvalidExtension("The area is empty")
            }
            return area
        }
    }
}

/** [strips] are for the preview, from top to bottom; [file] is the picture itself. */
class CapturedPage(val file: File, val name: String, val pageUrl: String?, val width: Int, val height: Int, val truncated: Boolean, val strips: List<Bitmap>)

/** Takes pictures of the open page, also of parts that are longer than the screen. */
class PageCapture(private val activity: ComponentActivity, private val browser: BrowserController) {
    private val scope = MainScope()
    private var job: Job? = null

    /** The page is being scrolled; the user must not touch it. */
    var scrolling by mutableStateOf(false)
        private set
    var result by mutableStateOf<CapturedPage?>(null)
        private set

    internal fun start(
        page: JavaScriptReplyProxy,
        script: String,
        wholePage: Boolean,
        area: PageArea?,
        respond: (Any?) -> Unit,
        fail: (String) -> Unit,
    ) {
        if (job?.isActive == true || result != null) return fail("Another capture is not finished")
        val view = browser.activeWebView ?: return fail("The page is not open")
        val frame = view.parent as? PageFrame ?: return fail("The page is not open")
        val url = browser.activeTab?.url
        job = scope.launch {
            try {
                val shot = take(page, script, view, frame, wholePage, area)
                val captured = withContext(Dispatchers.IO) { finish(shot, url) }
                result = captured
                respond(JSONObject().put("width", captured.width).put("height", captured.height).put("truncated", captured.truncated))
            } catch (_: TimeoutCancellationException) {
                failed(fail, "The page did not answer")
            } catch (e: CancellationException) {
                fail("Cancelled")
                throw e
            } catch (e: CaptureFailed) {
                failed(fail, e.message.orEmpty())
            } catch (_: IOException) {
                failed(fail, "Could not write the picture")
            } catch (_: OutOfMemoryError) {
                failed(fail, "Not enough memory")
            } finally {
                scrolling = false
            }
        }
    }

    /** What is seen of the page, for the extension itself. JPEG, so that it fits in a message. */
    internal fun read(respond: (Any?) -> Unit, fail: (String) -> Unit) {
        val view = browser.activeWebView ?: return fail("The page is not open")
        val frame = view.parent as? PageFrame ?: return fail("The page is not open")
        scope.launch {
            try {
                settle(view)
                val bitmap = copyScreen(frame, Rect(0, 0, frame.width, seenHeight(frame)))
                val picture = withContext(Dispatchers.Default) {
                    ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }.toByteArray()
                }
                respond("data:image/jpeg;base64," + Base64.encodeToString(picture, Base64.NO_WRAP))
            } catch (_: TimeoutCancellationException) {
                fail("The page did not answer")
            } catch (e: CaptureFailed) {
                fail(e.message.orEmpty())
            } catch (_: OutOfMemoryError) {
                fail("Not enough memory")
            }
        }
    }

    private fun failed(fail: (String) -> Unit, reason: String) {
        activity.toast(R.string.capture_failed)
        fail(reason)
    }

    fun cancel() {
        job?.cancel()
    }

    fun dismiss() {
        result?.file?.delete()
        result = null
    }

    fun save() {
        val picture = result ?: return
        result = null
        browser.savePicture(picture.file, picture.name, picture.pageUrl)
    }

    /** The preview stays, as the user may want to save it too. */
    fun share() {
        val picture = result ?: return
        scope.launch {
            val uri = withContext(Dispatchers.IO) {
                runCatching { SharedImages.save(activity, HeldImage("image/png", picture.file.readBytes(), null), incognito = false) }.getOrNull()
            }
            if (uri == null) activity.toast(R.string.image_failed) else browser.links.shareImage(uri, "image/png")
        }
    }

    fun dispose() {
        scope.cancel()
        dismiss()
    }

    private class CaptureFailed(message: String) : Exception(message)

    private class Shot(val bitmap: Bitmap, val truncated: Boolean)

    private suspend fun take(page: JavaScriptReplyProxy, script: String, view: WebView, frame: PageFrame, wholePage: Boolean, area: PageArea?): Shot {
        view.isVerticalScrollBarEnabled = false
        view.isHorizontalScrollBarEnabled = false
        try {
            // Lets the page draw what the extension just hid.
            settle(view)
            if (!wholePage && area == null) return Shot(copyScreen(frame, Rect(0, 0, frame.width, seenHeight(frame))), truncated = false)
            val now = ask(page, "$script;__povCapture.measure()")
            val scale = view.width / now.getDouble("width")
            val target = area ?: PageArea(now.getDouble("x"), 0.0, now.getDouble("width"), now.getDouble("pageHeight"))
            val left = (target.x * scale).roundToInt()
            val top = (target.y * scale).roundToInt()
            val width = (target.width * scale).roundToInt().coerceIn(1, view.width)
            val height = (target.height * scale).roundToInt().coerceAtLeast(1)

            tell(page, "__povCapture.hide(${area?.toJson()}, $wholePage)")
            settle(view)
            // From the screen when possible: only there are videos and WebGL.
            val inView = Rect(left - view.scrollX, top - view.scrollY, left - view.scrollX + width, top - view.scrollY + height)
            if (Rect(0, 0, frame.width, seenHeight(frame)).contains(inView)) return Shot(copyScreen(frame, inView), truncated = false)

            scrolling = true
            return scrollThrough(page, view, scale, left, top, width, height, wholePage)
        } finally {
            // Also after the user cancelled.
            view.isVerticalScrollBarEnabled = true
            view.isHorizontalScrollBarEnabled = true
            // Without a receiver the WebView crashes, although the parameter may be null.
            runCatching { page.executeJavaScript("globalThis.__povCapture?.restore()", WebViewOutcomeReceiver { }) }
        }
    }

    private suspend fun scrollThrough(page: JavaScriptReplyProxy, view: WebView, scale: Double, left: Int, top: Int, width: Int, height: Int, wholePage: Boolean): Shot {
        val limit = longestPicture(view, width)
        val bitmap = Bitmap.createBitmap(width, minOf(height, limit), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        var done = 0
        while (done < bitmap.height) {
            if (browser.activeWebView !== view) throw CaptureFailed("The page was closed")
            tell(page, "__povCapture.scroll(${left / scale}, ${(top + done) / scale})")
            settle(view)
            // Pictures that load once they are in sight.
            delay(LAZY_LOAD_MS)
            // At the end of the page it does not scroll as far as asked.
            val shownTop = view.scrollY - top
            val shownBottom = shownTop + view.height
            if (shownBottom <= done) break
            canvas.save()
            canvas.clipRect(0, done, width, shownBottom)
            // A WebView draws its whole content where it is on the page.
            canvas.translate(-left.toFloat(), -top.toFloat())
            canvas.clipRect(view.scrollX, view.scrollY, view.scrollX + view.width, view.scrollY + view.height)
            view.draw(canvas)
            canvas.restore()
            if (done == 0 && wholePage) tell(page, "__povCapture.hide(null, false)")
            done = shownBottom
        }
        if (done <= 0) throw CaptureFailed("The page could not be scrolled")
        val real = minOf(done, bitmap.height)
        // The page became shorter while it was scrolled.
        val cut = if (real < bitmap.height) Bitmap.createBitmap(bitmap, 0, 0, width, real) else bitmap
        return Shot(cut, truncated = height > limit)
    }

    /** About [MAX_SCREENS], less when the phone is short of memory. */
    private fun longestPicture(view: WebView, width: Int): Int {
        val memory = ActivityManager.MemoryInfo().also(activity.getSystemService(ActivityManager::class.java)::getMemoryInfo)
        val free = (memory.availMem - memory.threshold).coerceAtLeast(0) / 3
        val rows = minOf(free / 4 / width, MAX_SCREENS.toLong() * view.height)
        if (rows < view.height) throw CaptureFailed("Not enough memory")
        return rows.toInt()
    }

    /** The part of the page above the address bar. */
    private fun seenHeight(frame: PageFrame): Int = frame.height - maxOf(frame.paddingBottom, frame.barSpace)

    private suspend fun copyScreen(frame: PageFrame, part: Rect): Bitmap {
        if (part.isEmpty) throw CaptureFailed("Nothing to see")
        val (x, y) = IntArray(2).also(frame::getLocationInWindow)
        val bitmap = Bitmap.createBitmap(part.width(), part.height(), Bitmap.Config.ARGB_8888)
        val window = Rect(part).apply { offset(x, y) }
        val copied = suspendCancellableCoroutine { answer ->
            // The window has no surface while the app is in the background.
            runCatching {
                PixelCopy.request(activity.window, window, bitmap, { answer.resume(it == PixelCopy.SUCCESS) }, Handler(Looper.getMainLooper()))
            }.onFailure { answer.resume(false) }
        }
        if (!copied) throw CaptureFailed("The screen could not be read")
        return bitmap
    }

    /** Waits until what the page is now is on the screen. */
    private suspend fun settle(view: WebView) {
        withTimeout(ANSWER_MS) {
            suspendCancellableCoroutine { drawn ->
                view.postVisualStateCallback(0, object : WebView.VisualStateCallback() {
                    override fun onComplete(requestId: Long) {
                        if (drawn.isActive) drawn.resume(Unit)
                    }
                })
            }
        }
        // The callback comes before the frame itself.
        delay(FRAMES_MS)
    }

    private suspend fun ask(page: JavaScriptReplyProxy, script: String): JSONObject =
        runCatching { JSONObject(execute(page, script)) }.getOrElse { if (it is CancellationException) throw it else throw CaptureFailed("The page did not answer") }

    private suspend fun tell(page: JavaScriptReplyProxy, script: String) {
        execute(page, script)
    }

    private suspend fun execute(page: JavaScriptReplyProxy, script: String): String = withTimeout(ANSWER_MS) {
        suspendCancellableCoroutine<Result<String>> { answer ->
            page.executeJavaScript(script, object : WebViewOutcomeReceiver<String, JavaScriptExecutionException> {
                override fun onResult(result: String?) {
                    if (answer.isActive) answer.resume(Result.success(result.orEmpty()))
                }

                override fun onError(error: JavaScriptExecutionException) {
                    if (answer.isActive) answer.resume(Result.failure(CaptureFailed(error.message.orEmpty())))
                }
            })
        }.getOrThrow()
    }

    private fun finish(shot: Shot, url: String?): CapturedPage {
        val bitmap = shot.bitmap
        val file = browser.downloads.newPageFile()
        try {
            file.outputStream().use { if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) throw IOException("PNG") }
        } catch (e: IOException) {
            file.delete()
            throw e
        }
        val site = SiteKey.hostFromUrl(url).orEmpty()
        val time = SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.US).format(Date())
        val strips = previewStrips(bitmap)
        return CapturedPage(file, "Screenshot $site $time.png", url, bitmap.width, bitmap.height, shot.truncated, strips)
            .also { if (strips.none { strip -> strip === bitmap }) bitmap.recycle() }
    }

    /** Android refuses to draw one bitmap of more than 100 MB. */
    private fun previewStrips(bitmap: Bitmap): List<Bitmap> {
        val pixels = bitmap.width.toLong() * bitmap.height
        if (pixels <= PREVIEW_PIXELS) return listOf(bitmap)
        val scale = sqrt(PREVIEW_PIXELS.toDouble() / pixels)
        val width = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
        return (0 until bitmap.height step STRIP_ROWS).map { top ->
            val rows = minOf(STRIP_ROWS, bitmap.height - top)
            val strip = Bitmap.createBitmap(width, (rows * scale).roundToInt().coerceAtLeast(1), Bitmap.Config.RGB_565)
            Canvas(strip).drawBitmap(bitmap, Rect(0, top, bitmap.width, top + rows), Rect(0, 0, strip.width, strip.height), SMOOTH)
            strip
        }
    }

    private companion object {
        const val MAX_SCREENS = 20
        const val ANSWER_MS = 5_000L
        const val FRAMES_MS = 50L
        const val LAZY_LOAD_MS = 150L
        const val PREVIEW_PIXELS = 12_000_000L
        const val STRIP_ROWS = 2_000
        val SMOOTH = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
    }
}
