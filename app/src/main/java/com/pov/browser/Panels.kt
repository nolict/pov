package com.pov.browser

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

@Composable
fun PanelHeader(
    title: String,
    onClose: () -> Unit,
    action: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.weight(1f),
        )
        action?.invoke()
        IconButton(
            onClick = onClose,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            Icon(
                Icons.Filled.Close,
                contentDescription = stringResource(R.string.close),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
internal fun tabTitle(tab: BrowserTab): String = if (tab.url == HOME_PAGE) {
    stringResource(R.string.home_title)
} else {
    tab.title.ifBlank { tabHost(tab.url) }.ifBlank { stringResource(R.string.untitled_tab) }
}

/** Last picture of a tab, or its icon and name when there is none. */
@Composable
fun TabPreview(controller: BrowserController, tab: BrowserTab, modifier: Modifier = Modifier) {
    val thumbnail = controller.thumbnailFor(tab.id)?.takeIf { !it.isRecycled }
    when {
        thumbnail != null -> Image(
            bitmap = remember(thumbnail) { thumbnail.asImageBitmap() },
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = Alignment.TopCenter,
            modifier = modifier,
        )
        else -> TabFace(
            controller = controller,
            tab = tab,
            title = tab.title.ifBlank { tabHost(tab.url) }.ifBlank { stringResource(R.string.untitled_tab) },
            modifier = modifier,
        )
    }
}

@Composable
internal fun tabIcon(controller: BrowserController, tab: BrowserTab): Bitmap? {
    val icon = controller.iconFor(tab.id)
        ?: if (tab.url == HOME_PAGE) null else controller.siteIconFor(tab.url)
    LaunchedEffect(tab.url) {
        if (icon == null && tab.url != HOME_PAGE) controller.requestSiteIcon(tab.url)
    }
    return icon
}

@Composable
fun TabFavicon(
    icon: Bitmap?,
    isHome: Boolean,
    title: String,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    if (isHome) {
        Box(modifier.size(size), contentAlignment = Alignment.Center) {
            // The launcher drawing has wide empty edges: 48 of its 108 units hold the logo.
            Image(
                painter = painterResource(R.drawable.ic_launcher_foreground),
                contentDescription = null,
                modifier = Modifier.requiredSize(size * (108f / 48f)),
            )
        }
    } else if (icon != null && !icon.isRecycled) {
        Image(
            bitmap = icon.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier
                .size(size)
                .clip(RoundedCornerShape(size / 5)),
        )
    } else {
        Box(
            modifier = modifier
                .size(size)
                .clip(CircleShape)
                .background(scheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = title.trim().take(1).uppercase().ifEmpty { "?" },
                color = scheme.onSurfaceVariant,
                fontSize = (size.value * 0.6f).sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun TabFace(
    controller: BrowserController,
    tab: BrowserTab,
    title: String,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = modifier.background(
            Brush.verticalGradient(
                listOf(scheme.surfaceContainerHigh, scheme.surfaceContainerLow),
            ),
        ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(16.dp),
        ) {
            TabFavicon(
                icon = tabIcon(controller, tab),
                isHome = tab.url == HOME_PAGE,
                title = title,
                size = 40.dp,
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = scheme.onSurface,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
            Text(
                text = tabHost(tab.url),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The home page itself, made smaller; touches go to the card. */
@Composable
internal fun HomePreview(home: @Composable () -> Unit, pageWidth: Float, modifier: Modifier = Modifier) {
    Box(modifier.clearAndSetSemantics { }) {
        Box(
            Modifier.layout { measurable, constraints ->
                val scale = constraints.maxWidth / pageWidth
                val page = measurable.measure(
                    Constraints.fixed(pageWidth.roundToInt(), (constraints.maxHeight / scale).roundToInt()),
                )
                layout(constraints.maxWidth, constraints.maxHeight) {
                    page.placeWithLayer(0, 0) {
                        transformOrigin = TransformOrigin(0f, 0f)
                        scaleX = scale
                        scaleY = scale
                    }
                }
            },
        ) { home() }
        Box(Modifier.matchParentSize().pointerInput(Unit) { })
    }
}

private fun tabHost(url: String): String = runCatching { Uri.parse(url).host }
    .getOrNull()
    ?.removePrefix("www.")
    ?.takeIf { it.isNotEmpty() }
    ?: url

@Composable
fun EmptyHint(text: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
