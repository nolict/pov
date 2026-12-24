package com.pov.browser

import android.graphics.Color as AndroidColor
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.pov.browser.adblock.SiteKey
import java.util.Locale

@Composable
fun ReaderPanel(controller: BrowserController, article: ReaderArticle, onClose: () -> Unit, onOpen: (String) -> Unit) {
    val settings = controller.readerSettings
    val colors = readerPalette(settings.colors)
    val info = listOfNotNull(
        SiteKey.hostFromUrl(article.url)?.removePrefix("www."),
        article.byline.takeIf { it.isNotEmpty() },
        stringResource(R.string.reader_minutes, readingMinutes(article)),
    ).joinToString(" · ")
    val html = remember(article, colors, info) { readerHtml(article, colors, info) }
    val textZoom = (settings.zoom * LocalConfiguration.current.fontScale).toInt()

    Column(Modifier.fillMaxSize()) {
        PanelHeader(
            title = stringResource(R.string.reader_mode),
            onClose = onClose,
            action = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ZoomButton("A-", stringResource(R.string.reader_smaller), settings.zoom > ReaderSettings.ZOOM_RANGE.first) {
                        settings.changeZoom(-1)
                    }
                    ZoomButton("A+", stringResource(R.string.reader_larger), settings.zoom < ReaderSettings.ZOOM_RANGE.last) {
                        settings.changeZoom(1)
                    }
                    ColorsButton(settings)
                    Spacer(Modifier.width(8.dp))
                }
            },
        )
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { controller.createReaderWebView() },
            update = { view ->
                view.settings.textZoom = textZoom
                view.setBackgroundColor(AndroidColor.parseColor(colors.background))
                if (view.tag != html) {
                    val scroll = if (view.tag == null) 0 else view.scrollY
                    view.tag = html
                    view.webViewClient = ReaderClient(scroll, onOpen)
                    view.loadDataWithBaseURL(article.url, html, "text/html", "utf-8", null)
                }
            },
            onRelease = { it.destroy() },
        )
    }
}

@Composable
private fun readerPalette(colors: ReaderColors): ReaderPalette {
    // Paper is no color of the system.
    if (colors == ReaderColors.SEPIA) return ReaderPalette("#F5ECD9", "#43382A", "#75664F", "#8A4B14")
    val scheme = systemColors(dark = if (colors == ReaderColors.AUTO) isSystemInDarkTheme() else colors == ReaderColors.DARK)
    return ReaderPalette(css(scheme.background), css(scheme.onBackground), css(scheme.onSurfaceVariant), css(scheme.primary))
}

private fun css(color: Color): String = "#%06X".format(Locale.ROOT, color.toArgb() and 0xFFFFFF)

private class ReaderClient(private var scroll: Int, private val onOpen: (String) -> Unit) : WebViewClient() {
    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val url = request.url.toString()
        // Only a tap leaves the article, and only for the web.
        if (request.hasGesture() && request.isForMainFrame && (url.startsWith("https://") || url.startsWith("http://"))) onOpen(url)
        return true
    }

    override fun onPageFinished(view: WebView, url: String?) {
        // New colors load the article again; stay at the same place.
        val target = scroll
        scroll = 0
        if (target == 0) return
        view.postVisualStateCallback(0, object : WebView.VisualStateCallback() {
            override fun onComplete(requestId: Long) = view.scrollTo(0, target)
        })
    }
}

@Composable
private fun ZoomButton(text: String, label: String, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.semantics { contentDescription = label }) {
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun ColorsButton(settings: ReaderSettings) {
    var open by remember { mutableStateOf(false) }
    Box {
        val label = stringResource(R.string.reader_colors)
        IconButton(onClick = { open = true }, modifier = Modifier.semantics { contentDescription = label }) {
            Swatch(settings.colors)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (colors in ReaderColors.entries) {
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(
                                when (colors) {
                                    ReaderColors.AUTO -> R.string.reader_colors_auto
                                    ReaderColors.LIGHT -> R.string.reader_colors_light
                                    ReaderColors.SEPIA -> R.string.reader_colors_sepia
                                    ReaderColors.DARK -> R.string.reader_colors_dark
                                },
                            ),
                        )
                    },
                    leadingIcon = { Swatch(colors) },
                    trailingIcon = {
                        if (settings.colors == colors) {
                            Icon(painterResource(R.drawable.ic_check), contentDescription = stringResource(R.string.active))
                        }
                    },
                    onClick = {
                        settings.pick(colors)
                        open = false
                    },
                )
            }
        }
    }
}

@Composable
private fun Swatch(colors: ReaderColors) {
    Box(
        Modifier
            .size(22.dp)
            .background(Color(AndroidColor.parseColor(readerPalette(colors).background)), CircleShape)
            .border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape),
    )
}
