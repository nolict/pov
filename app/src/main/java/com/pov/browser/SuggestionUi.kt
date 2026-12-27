package com.pov.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

/** The searchable history while the address bar is in use; null until it is ready. */
@Composable
fun rememberSuggestionIndex(controller: BrowserController, active: Boolean): State<SuggestionIndex?> =
    produceState<SuggestionIndex?>(null, controller, active) {
        val engine = controller.searchSuggestions.engine
        if (!active) {
            value = null
            return@produceState
        }
        snapshotFlow { controller.history.toList() to controller.bookmarks.toList() }.collectLatest { (history, bookmarks) ->
            value = withContext(Dispatchers.Default) { SuggestionIndex(history, bookmarks, System.currentTimeMillis(), engine) }
        }
    }

/** What the search engine suggests for [typed]. Until the answer is here, the older rows that still fit stay. */
@Composable
fun rememberSearchSuggestions(search: SearchSuggestions, typed: String, active: Boolean): List<String> {
    val query = typed.trim()
    var answer by remember { mutableStateOf("" to emptyList<String>()) }
    val ask = active && search.enabled && search.available && maySuggest(query)
    LaunchedEffect(query, ask) {
        if (!ask) return@LaunchedEffect
        delay(TYPING_PAUSE_MS)
        search.fetch(query)?.let { answer = query to it }
    }
    return when {
        !ask -> emptyList()
        // A corrected spelling does not start with the typed text.
        answer.first == query -> answer.second
        else -> answer.second.filter { it.startsWith(query, ignoreCase = true) }
    }
}

private const val TYPING_PAUSE_MS = 90L

/** The rows, best one at the bottom, next to the address bar and the thumb. */
@Composable
fun SuggestionList(
    controller: BrowserController,
    rows: List<Suggestion>,
    previousUrl: String,
    onEditPrevious: () -> Unit,
    onCopyPrevious: () -> Unit,
    highlightFirst: Boolean,
    maxHeight: Dp,
    onOpen: (Suggestion) -> Unit,
    onRemove: (Suggestion) -> Unit,
    onFill: (Suggestion) -> Unit,
) {
    val clipboardIndex = rows.indexOfFirst { it.kind == SuggestionKind.CLIPBOARD }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            .verticalScroll(rememberScrollState(), reverseScrolling = true)
            .padding(start = 8.dp, end = 8.dp, top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(GROUP_GAP),
    ) {
        var previousShown = false
        for (index in rows.indices.reversed()) {
            val row = rows[index]
            if (previousUrl.isNotEmpty() && !previousShown && index == clipboardIndex) {
                PreviousAddressRow(controller, previousUrl, onEditPrevious, onCopyPrevious)
                previousShown = true
            }
            key(row.kind, row.url) {
                SuggestionRow(
                    controller = controller,
                    row = row,
                    highlighted = highlightFirst && index == 0,
                    onOpen = { onOpen(row) },
                    onRemove = { onRemove(row) },
                    onFill = { onFill(row) },
                )
            }
        }
        if (previousUrl.isNotEmpty() && !previousShown) {
            PreviousAddressRow(controller, previousUrl, onEditPrevious, onCopyPrevious)
        }
    }
}

@Composable
private fun PreviousAddressRow(
    controller: BrowserController,
    url: String,
    onEdit: () -> Unit,
    onCopy: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(SmallShape)
            .padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
            LaunchedEffect(url) { controller.requestSiteIcon(url, fetch = false) }
            TabFavicon(controller.siteIconFor(url), isHome = false, title = shortAddress(url), size = 20.dp)
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = url,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        IconButton(
            onClick = onEdit,
            modifier = Modifier.size(40.dp),
        ) {
            Icon(
                painterResource(R.drawable.ic_edit),
                contentDescription = stringResource(R.string.edit_previous_address),
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
        IconButton(
            onClick = onCopy,
            modifier = Modifier.size(40.dp),
        ) {
            Icon(
                painterResource(R.drawable.ic_copy),
                contentDescription = stringResource(R.string.copy_address),
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
        Spacer(Modifier.width(4.dp))
    }
}

@Composable
private fun SuggestionRow(
    controller: BrowserController,
    row: Suggestion,
    highlighted: Boolean,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
    onFill: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val content = if (highlighted) scheme.onPrimaryContainer else scheme.onSurface
    val dim = if (highlighted) scheme.onPrimaryContainer.copy(alpha = 0.75f) else scheme.onSurfaceVariant
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(SmallShape)
            .then(if (highlighted) Modifier.background(scheme.primaryContainer) else Modifier)
            .clickable(onClick = onOpen)
            .padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
            when {
                row.kind == SuggestionKind.PAGE -> {
                    LaunchedEffect(row.url) { controller.requestSiteIcon(row.url, fetch = false) }
                    TabFavicon(controller.siteIconFor(row.url), isHome = false, title = row.detail.ifEmpty { row.text }, size = 20.dp)
                }
                row.kind == SuggestionKind.SITE -> SiteSearchIcon(controller, row.url, row.detail, 20.dp)
                row.kind == SuggestionKind.CLIPBOARD ->
                    Icon(painterResource(R.drawable.ic_paste), contentDescription = null, tint = scheme.primary, modifier = Modifier.size(18.dp))
                row.historyUrls.isNotEmpty() ->
                    Icon(painterResource(R.drawable.ic_history), contentDescription = null, tint = dim, modifier = Modifier.size(18.dp))
                else -> Icon(Icons.Filled.Search, contentDescription = null, tint = dim, modifier = Modifier.size(18.dp))
            }
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = buildAnnotatedString {
                append(row.text)
                if (row.detail.isNotEmpty() && row.detail != row.text) {
                    withStyle(SpanStyle(color = dim)) { append(" - " + row.detail) }
                }
            },
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (row.tabId != null) {
            Text(
                text = stringResource(R.string.switch_to_tab),
                modifier = Modifier.padding(start = 8.dp),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.primary,
                maxLines = 1,
            )
        }
        when {
            row.historyUrls.isNotEmpty() -> IconButton(onClick = onRemove) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = stringResource(R.string.remove_from_history, row.text),
                    tint = dim,
                    modifier = Modifier.size(18.dp),
                )
            }
            row.kind != SuggestionKind.PAGE && row.kind != SuggestionKind.SITE && !highlighted -> IconButton(onClick = onFill) {
                Icon(
                    painterResource(R.drawable.ic_arrow_back),
                    contentDescription = if (row.kind == SuggestionKind.CLIPBOARD) {
                        stringResource(R.string.clipboard_paste)
                    } else {
                        stringResource(R.string.fill_suggestion, row.text)
                    },
                    tint = dim,
                    // Points at the address bar below.
                    modifier = Modifier
                        .size(18.dp)
                        .graphicsLayer { rotationZ = -45f },
                )
            }
            else -> Spacer(Modifier.width(12.dp))
        }
    }
}
