package com.pov.browser

import android.content.ActivityNotFoundException
import android.text.format.DateFormat
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

/** The language of the texts, which is not the phone's when Pov does not speak that. */
@Composable
internal fun appLocale(): Locale = Locale.forLanguageTag(stringResource(R.string.language_tag))

internal fun dateOf(time: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()

/** Entries come newest first and stay that way. */
internal fun historyByDay(entries: List<HistoryEntry>, zone: ZoneId): Map<LocalDate, List<HistoryEntry>> =
    entries.groupBy { dateOf(it.timestamp, zone) }

/** The address without the parts that are the same for every site. */
internal fun shortUrl(url: String): String = url.substringAfter("://").removePrefix("www.").removeSuffix("/")

@Composable
fun HistoryPanel(controller: BrowserController, onClose: () -> Unit, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val timeFormat = remember(context, appLocale()) { DateFormat.getTimeFormat(context) }
    val days by remember(controller) { derivedStateOf { historyByDay(controller.history, ZoneId.systemDefault()) } }
    Column(Modifier.fillMaxSize()) {
        PanelHeader(
            title = stringResource(R.string.history),
            onClose = onClose,
            action = {
                if (days.isNotEmpty()) {
                    TextButton(onClick = { controller.clearHistory() }) {
                        Text(stringResource(R.string.clear_all))
                    }
                }
            },
        )
        if (days.isEmpty()) {
            EmptyHint(stringResource(R.string.history_empty))
            return@Column
        }
        PageList {
            for ((day, entries) in days) {
                stickyHeader(key = day.toEpochDay()) { DayHeader(day) }
                itemsIndexed(entries, key = { _, entry -> entry.url }) { index, entry ->
                    val visits = if (entry.visits > 1) pluralStringResource(R.plurals.visit_count, entry.visits, entry.visits) else null
                    PageRow(
                        controller = controller,
                        url = entry.url,
                        title = entry.title,
                        time = timeFormat.format(Date(entry.timestamp)),
                        note = visits,
                        first = index == 0,
                        last = index == entries.lastIndex,
                        deleteLabel = R.string.remove_from_history,
                        onClick = { onOpen(entry.url) },
                        onDelete = { controller.removeHistory(listOf(entry.url)) },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }
}

@Composable
fun BookmarksPanel(controller: BrowserController, onClose: () -> Unit, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val timeFormat = remember(context, appLocale()) { DateFormat.getTimeFormat(context) }
    val bookmarks = controller.bookmarks
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(controller::importBookmarks) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/html")) { it?.let(controller::exportBookmarks) }
    fun launch(picker: () -> Unit) = try {
        picker()
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, R.string.file_picker_missing, Toast.LENGTH_SHORT).show()
    }
    Column(Modifier.fillMaxSize()) {
        PanelHeader(
            title = stringResource(R.string.bookmarks),
            onClose = onClose,
            action = {
                TextButton(onClick = { launch { importer.launch(arrayOf("text/html", "text/plain", "application/octet-stream")) } }) {
                    Text(stringResource(R.string.bookmarks_import))
                }
                if (bookmarks.isNotEmpty()) {
                    TextButton(onClick = { launch { exporter.launch("pov-bookmarks-${LocalDate.now()}.html") } }) {
                        Text(stringResource(R.string.bookmarks_export))
                    }
                }
            },
        )
        if (bookmarks.isEmpty()) {
            EmptyHint(stringResource(R.string.bookmarks_empty))
            return@Column
        }
        PageList {
            itemsIndexed(bookmarks, key = { _, bookmark -> bookmark.url }) { index, bookmark ->
                val added = if (bookmark.added > 0) {
                    stringResource(
                        R.string.bookmark_added,
                        dateOf(bookmark.added, ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM yyyy", appLocale())),
                        timeFormat.format(Date(bookmark.added)),
                    )
                } else {
                    null
                }
                PageRow(
                    controller = controller,
                    url = bookmark.url,
                    title = bookmark.title,
                    time = null,
                    note = added,
                    first = index == 0,
                    last = index == bookmarks.lastIndex,
                    deleteLabel = R.string.remove_from_bookmarks,
                    onClick = { onOpen(bookmark.url) },
                    onDelete = { controller.removeBookmark(bookmark.url) },
                    modifier = Modifier.animateItem(),
                )
            }
        }
    }
}

@Composable
internal fun PageList(content: LazyListScope.() -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(GROUP_GAP),
        content = content,
    )
}

/** The rows of one group look like one card. */
internal fun rowShape(first: Boolean, last: Boolean): Shape {
    val top = if (first) 20.dp else 4.dp
    val bottom = if (last) 20.dp else 4.dp
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

@Composable
internal fun DayHeader(day: LocalDate) {
    val today = LocalDate.now()
    ListHeader(
        when (day) {
            today -> stringResource(R.string.today)
            today.minusDays(1) -> stringResource(R.string.yesterday)
            else -> day.format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", appLocale()))
        },
    )
}

@Composable
internal fun ListHeader(text: String) {
    Text(
        text = text,
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .padding(start = 4.dp, top = 16.dp, bottom = 8.dp)
            .semantics { heading() },
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun PageRow(
    controller: BrowserController,
    url: String,
    title: String,
    time: String?,
    note: String?,
    first: Boolean,
    last: Boolean,
    deleteLabel: Int,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val address = shortUrl(url)
    val name = title.trim().takeIf { it.isNotEmpty() && it != url } ?: address
    // Only saved icons: looking up missing ones would tell the icon service which sites are in this list.
    LaunchedEffect(url) { controller.requestSiteIcon(url, fetch = false) }
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = rowShape(first, last),
        color = scheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 68.dp)
                .padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TabFavicon(controller.siteIconFor(url), isHome = false, title = name, size = 28.dp)
            Column(Modifier.weight(1f).padding(start = 14.dp, end = 8.dp)) {
                Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    text = address,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (note != null) {
                    Text(note, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            }
            if (time != null) Text(time, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
            IconButton(onClick = onDelete) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = stringResource(deleteLabel, name),
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
