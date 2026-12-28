package com.pov.browser

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.pov.browser.download.DownloadRecord
import com.pov.browser.download.DownloadState
import kotlin.math.abs
import kotlinx.coroutines.launch

private val MASCOT_SIZE = 120.dp
private val MascotShape = RoundedCornerShape(percent = 25)

/** [profiles] is empty when the WebView knows only one profile. */
@Composable
fun HomePage(
    profile: BrowserProfile,
    profiles: List<BrowserProfile>,
    recent: List<HistoryEntry>,
    iconFor: (String) -> Bitmap?,
    onRequestIcon: (String) -> Unit,
    onOpen: (String) -> Unit,
    onSwitch: (BrowserProfile) -> Unit,
    onProfiles: () -> Unit,
    onAddProfile: () -> Unit,
    onHistory: () -> Unit,
    update: AppUpdate?,
    updateDownload: DownloadRecord?,
    onUpdate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
            .padding(bottom = BOTTOM_BAR_DP.dp),
    ) {
        // Fills the screen, and scrolls when that is too low, as in landscape.
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .fillMaxWidth()
                .heightIn(min = maxHeight),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            if (profile.incognito) {
                Spacer(Modifier)
                IncognitoNote()
                Spacer(Modifier)
            } else {
                if (update != null) {
                    UpdateBanner(
                        update = update,
                        download = updateDownload,
                        onClick = onUpdate,
                        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp),
                    )
                } else {
                    Spacer(Modifier)
                }
                if (profiles.isEmpty()) {
                    Column(
                        modifier = Modifier.padding(vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        ProfileAvatar(profile, MASCOT_SIZE)
                        MascotLabel(profile.name)
                    }
                } else {
                    ProfileCarousel(profile, profiles, onSwitch, onProfiles, onAddProfile)
                }
                if (recent.isEmpty()) {
                    Spacer(Modifier)
                } else {
                    RecentHistory(recent, iconFor, onRequestIcon, onOpen, onHistory)
                }
            }
        }
    }
}

/** Shows a newer stable release, or the state of the update download behind it. */
@Composable
private fun UpdateBanner(
    update: AppUpdate,
    download: DownloadRecord?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val fraction = download?.fraction
    val detail = if (download == null) {
        stringResource(R.string.update_tap_download)
    } else when (download.state) {
        DownloadState.COMPLETED -> stringResource(R.string.update_tap_install)
        DownloadState.FAILED -> stringResource(R.string.update_download_failed)
        DownloadState.PAUSED -> stringResource(R.string.update_paused)
        DownloadState.WAITING_NETWORK -> stringResource(R.string.update_waiting_network)
        else -> if (fraction != null) {
            stringResource(R.string.update_downloading, (fraction * 100).toInt())
        } else {
            stringResource(R.string.update_downloading_unknown)
        }
    }
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = GroupShape,
        color = scheme.surfaceContainerHighest,
        contentColor = scheme.onSurface,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_download),
                contentDescription = null,
                tint = scheme.primary,
                modifier = Modifier.size(24.dp),
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.update_available, update.tag),
                    style = MaterialTheme.typography.titleSmall,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Swiping only looks around; a tap on another mascot changes the profile. */
@Composable
private fun ProfileCarousel(
    active: BrowserProfile,
    profiles: List<BrowserProfile>,
    onSwitch: (BrowserProfile) -> Unit,
    onProfiles: () -> Unit,
    onAdd: () -> Unit,
) {
    // The last page adds a profile.
    val activePage = profiles.indexOfFirst { it.id == active.id }.coerceAtLeast(0)
    val pager = rememberPagerState(activePage) { profiles.size + 1 }
    val scope = rememberCoroutineScope()
    // Whoever comes back, perhaps through a profile icon, must see the profile that is in use.
    LifecycleResumeEffect(activePage) {
        scope.launch { pager.scrollToPage(activePage) }
        onPauseOrDispose { }
    }
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            HorizontalPager(
                state = pager,
                pageSize = PageSize.Fixed(MASCOT_SIZE),
                contentPadding = PaddingValues(horizontal = ((maxWidth - MASCOT_SIZE) / 2).coerceAtLeast(0.dp)),
                beyondViewportPageCount = 1,
                key = { profiles.getOrNull(it)?.id ?: "add" },
            ) { page ->
                val profile = profiles.getOrNull(page)
                val label = when {
                    profile == null -> stringResource(R.string.profile_add)
                    profile.id == active.id -> stringResource(R.string.profile_current, profile.name)
                    else -> stringResource(R.string.profile_switch_to, profile.name)
                }
                val item = Modifier
                    .size(MASCOT_SIZE)
                    .graphicsLayer {
                        val away = abs(pager.getOffsetDistanceInPages(page)).coerceAtMost(1f)
                        scaleX = 1f - 0.3f * away
                        scaleY = scaleX
                        alpha = 1f - 0.45f * away
                    }
                    .clip(MascotShape)
                    .clickable(role = Role.Button) {
                        when {
                            profile == null -> onAdd()
                            profile.id == active.id -> onProfiles()
                            else -> onSwitch(profile)
                        }
                    }
                    .semantics { contentDescription = label }
                if (profile != null) {
                    ProfileAvatar(profile, MASCOT_SIZE, item)
                } else {
                    Box(
                        modifier = item.background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_add),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(40.dp),
                        )
                    }
                }
            }
        }
        MascotLabel(profiles.getOrNull(pager.currentPage)?.name ?: stringResource(R.string.profile_add))
    }
}

@Composable
private fun MascotLabel(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onBackground,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun RecentHistory(
    entries: List<HistoryEntry>,
    iconFor: (String) -> Bitmap?,
    onRequestIcon: (String) -> Unit,
    onOpen: (String) -> Unit,
    onSeeAll: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.recent_history),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onBackground,
            )
            TextButton(onClick = onSeeAll) {
                Text(stringResource(R.string.see_all), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(entries, key = { it.url }) { entry ->
                HistoryCard(entry, iconFor(entry.url), onRequestIcon) { onOpen(entry.url) }
            }
        }
    }
}

@Composable
private fun HistoryCard(entry: HistoryEntry, icon: Bitmap?, onRequestIcon: (String) -> Unit, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val host = hostOf(entry.url)
    val title = entry.title.trim().ifBlank { host }
    LaunchedEffect(entry.url) {
        if (icon == null) onRequestIcon(entry.url)
    }
    Surface(onClick = onClick, shape = GroupShape, color = scheme.surfaceContainerHigh) {
        Column(Modifier.width(150.dp).padding(12.dp)) {
            Box(Modifier.size(24.dp).clip(RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
                if (icon != null && !icon.isRecycled) {
                    Image(icon.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize())
                } else {
                    Icon(
                        painter = painterResource(R.drawable.ic_globe),
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurface,
                minLines = 2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = host,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun IncognitoNote() {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.padding(horizontal = 36.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            painterResource(R.drawable.ic_incognito),
            contentDescription = null,
            tint = scheme.onSurfaceVariant,
            modifier = Modifier.size(56.dp),
        )
        Text(
            text = stringResource(R.string.incognito_title),
            style = MaterialTheme.typography.titleMedium,
            color = scheme.onSurface,
        )
        Text(
            text = stringResource(R.string.incognito_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

private fun hostOf(url: String): String = runCatching { Uri.parse(url).host }
    .getOrNull()
    ?.removePrefix("www.")
    ?.takeIf { it.isNotBlank() }
    ?: url
