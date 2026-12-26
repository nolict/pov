package com.pov.browser

import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.activity.ComponentActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Shows the browser of the active profile and covers the change from one profile to another. */
@Composable
fun BrowserApp(
    link: String? = null,
    onLinkOpened: () -> Unit = {},
    profileId: String? = null,
    onProfileOpened: () -> Unit = {},
    mediaTab: Long? = null,
    onMediaTabShown: () -> Unit = {},
) {
    val context = LocalContext.current
    val activity = remember { checkNotNull(context.findActivity() as? ComponentActivity) { "Activity context required" } }
    val profiles = remember { Profiles.get(context) }
    val incognitoName = stringResource(R.string.incognito_mode)
    val incognitoProfile = remember(incognitoName) {
        BrowserProfile(
            id = Profiles.INCOGNITO_ID,
            name = incognitoName,
            color = 0,
            webName = Profiles.INCOGNITO_ID,
            incognito = true,
        )
    }
    val activeProfile = profiles.list.active
    val mainController = remember(activeProfile.id) { BrowserController(activity, activeProfile) }
    DisposableEffect(mainController) {
        onDispose { mainController.dispose() }
    }
    // Stays alive while the user looks at normal tabs, so both tab stacks can be switched freely.
    val incognitoHolder = remember { mutableStateOf<BrowserController?>(null) }
    var showingIncognito by remember { mutableStateOf(false) }
    var switchingTo by remember { mutableStateOf<BrowserProfile?>(null) }
    var afterSwitch by remember { mutableStateOf<() -> Unit>({}) }

    fun show(incognito: Boolean) {
        if (incognito == showingIncognito) return
        (if (incognito) mainController else incognitoHolder.value)?.parkMedia()
        showingIncognito = incognito
    }

    fun openIncognito() {
        if (!profiles.supported) return
        if (incognitoHolder.value == null) {
            profiles.openIncognito()
            incognitoHolder.value = BrowserController(activity, incognitoProfile)
        }
        show(incognito = true)
    }

    fun openInIncognito(url: String) {
        val before = incognitoHolder.value
        openIncognito()
        val controller = incognitoHolder.value ?: return
        controller.newTab(url)
        // A new session starts with an empty tab, which nobody asked for here.
        if (before == null) controller.closeTab(controller.tabs.first().id)
    }

    fun closeIncognito() {
        val controller = incognitoHolder.value
        incognitoHolder.value = null
        showingIncognito = false
        controller?.dispose()
        if (controller != null) profiles.closeIncognito()
    }

    DisposableEffect(Unit) {
        onDispose {
            incognitoHolder.value?.dispose()
            if (incognitoHolder.value != null) profiles.closeIncognito()
        }
    }

    // A profile icon on the home screen.
    LaunchedEffect(profileId) {
        if (profileId == null) return@LaunchedEffect
        snapshotFlow { switchingTo }.first { it == null }
        val target = profiles.list.profiles.firstOrNull { it.id == profileId }
        if (target == null) {
            Toast.makeText(context, R.string.profile_gone, Toast.LENGTH_SHORT).show()
        } else {
            if (showingIncognito) {
                incognitoHolder.value?.exitFullscreen()
                show(incognito = false)
            }
            if (target.id != profiles.list.activeId) {
                mainController.exitFullscreen()
                afterSwitch = {}
                switchingTo = target
            }
        }
        // Last: it ends this effect.
        onProfileOpened()
    }

    // The media notification was tapped.
    LaunchedEffect(mediaTab) {
        val id = mediaTab ?: return@LaunchedEffect
        val private = incognitoHolder.value?.takeIf { controller -> controller.tabs.any { it.id == id } }
        if (private != null || mainController.tabs.any { it.id == id }) {
            show(incognito = private != null)
            (private ?: mainController).selectTab(id)
        }
        onMediaTabShown()
    }

    Box(Modifier.fillMaxSize()) {
        val active = if (showingIncognito) incognitoProfile else activeProfile
        val controller = if (showingIncognito) incognitoHolder.value else mainController
        // Each profile or tab stack gets a browser of its own; the one left behind is closed.
        if (controller != null) {
            key(if (showingIncognito) Profiles.INCOGNITO_ID else activeProfile.id) {
                PovTheme(theme = controller.extensions?.theme) {
                    BrowserScreen(
                        profiles = profiles,
                        profile = active,
                        controller = controller,
                        link = link,
                        onLinkOpened = onLinkOpened,
                        incognitoActive = !showingIncognito && incognitoHolder.value != null,
                        onSwitchProfile = { target, then ->
                            if (!showingIncognito && switchingTo == null) {
                                afterSwitch = then
                                switchingTo = target
                            }
                        },
                        onEnterIncognito = if (!showingIncognito && profiles.supported) {
                            { openIncognito() }
                        } else {
                            null
                        },
                        onOpenInIncognito = if (!showingIncognito && profiles.supported) {
                            { url -> openInIncognito(url) }
                        } else {
                            null
                        },
                        onShowIncognito = if (!showingIncognito && incognitoHolder.value != null) {
                            { show(incognito = true) }
                        } else {
                            null
                        },
                        onShowNormal = if (showingIncognito) {
                            { show(incognito = false) }
                        } else {
                            null
                        },
                        onLeaveIncognito = if (showingIncognito) {
                            { closeIncognito() }
                        } else {
                            null
                        },
                    )
                }
            }
        }
        switchingTo?.let { target ->
            val cover = remember { Animatable(0f) }
            LaunchedEffect(target) {
                cover.animateTo(1f, tween(140))
                profiles.activate(target.id)
                // Building the other browser takes a long frame; keep it covered.
                repeat(2) { withFrameNanos { } }
                afterSwitch()
                delay(260)
                cover.animateTo(0f, tween(200))
                switchingTo = null
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = cover.value }
                    .background(MaterialTheme.colorScheme.background)
                    .pointerInput(Unit) {
                        awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            ) {
                ProfileAvatar(target, 72.dp)
                Text(
                    target.name,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }
        }
    }
}

private val LightThemeColors = listOf(
    0xFF1E66D0, 0xFF2E7D32, 0xFF7B3FC4, 0xFFC62828, 0xFFB04A00, 0xFFB8256F, 0xFF00766C, 0xFF546E7A,
).map { Color(it) }
private val DarkThemeColors = listOf(
    0xFF6FA8FF, 0xFF6CCB78, 0xFFC09BFF, 0xFFFF8080, 0xFFFFAB5C, 0xFFFF8FC0, 0xFF45CFC1, 0xFFA7BAC4,
).map { Color(it) }

/** Deep tones on light, bright tones on dark, so the dot in the address bar stays readable. */
@Composable
@ReadOnlyComposable
fun profileColor(color: Int): Color =
    (if (isSystemInDarkTheme()) DarkThemeColors else LightThemeColors).let { it[color.mod(it.size)] }

@DrawableRes
internal fun mascotRes(color: Int): Int = Mascots[color.mod(Mascots.size)]

/** One mascot per profile color, in the same order. */
private val Mascots = listOf(
    R.drawable.mascot_blue,
    R.drawable.mascot_green,
    R.drawable.mascot_purple,
    R.drawable.mascot_red,
    R.drawable.mascot_orange,
    R.drawable.mascot_pink,
    R.drawable.mascot_teal,
    R.drawable.mascot_slate,
)

@Composable
fun ProfileAvatar(profile: BrowserProfile, size: Dp, modifier: Modifier = Modifier) =
    Mascot(profile.color, modifier.size(size))

@Composable
private fun Mascot(color: Int, modifier: Modifier = Modifier) {
    Image(
        painterResource(mascotRes(color)),
        contentDescription = null,
        modifier = modifier.clip(RoundedCornerShape(percent = 25)),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileSheet(
    profiles: Profiles,
    onSwitch: (BrowserProfile, () -> Unit) -> Unit,
    onClose: () -> Unit,
    onIncognito: (() -> Unit)? = null,
    incognitoActive: Boolean = false,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val list = profiles.list
    var managing by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<BrowserProfile?>(null) }
    var adding by remember { mutableStateOf(false) }

    fun switchTo(profile: BrowserProfile, then: () -> Unit = {}) {
        scope.launch { sheetState.hide() }.invokeOnCompletion {
            onClose()
            if (profile.id != profiles.list.activeId) onSwitch(profile, then)
        }
    }

    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheetState, dragHandle = null) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.profiles),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(start = 8.dp, top = 4.dp),
            )
            Column(
                modifier = Modifier.clip(GroupShape),
                verticalArrangement = Arrangement.spacedBy(GROUP_GAP),
            ) {
                for (profile in list.profiles) {
                    ProfileRow(
                        profile = profile,
                        active = profile.id == list.activeId,
                        managing = managing,
                        onClick = { if (managing) editing = profile else switchTo(profile) },
                    )
                }
            }
            Column(
                modifier = Modifier.clip(GroupShape),
                verticalArrangement = Arrangement.spacedBy(GROUP_GAP),
            ) {
                if (onIncognito != null) {
                    val label = stringResource(if (incognitoActive) R.string.incognito_return else R.string.incognito_enter)
                    MenuRow(R.drawable.ic_incognito, label) {
                        scope.launch { sheetState.hide() }.invokeOnCompletion {
                            onClose()
                            onIncognito()
                        }
                    }
                }
                MenuRow(R.drawable.ic_add, stringResource(R.string.profile_add), { adding = true })
                MenuRow(
                    if (managing) R.drawable.ic_check else R.drawable.ic_settings,
                    stringResource(if (managing) R.string.done else R.string.profile_manage),
                    { managing = !managing },
                )
            }
        }
    }
    if (adding) ProfileDialog(profiles, null, ::switchTo) { adding = false }
    editing?.let { ProfileDialog(profiles, it, ::switchTo) { editing = null } }
}

/** Adds a profile, or edits or deletes [profile]. */
@Composable
fun ProfileDialog(
    profiles: Profiles,
    profile: BrowserProfile?,
    onSwitch: (BrowserProfile, () -> Unit) -> Unit,
    onDismiss: () -> Unit,
) {
    val list = profiles.list
    ProfileEditor(
        list = list,
        profile = profile,
        onSave = { name, color ->
            onDismiss()
            if (profile == null) onSwitch(profiles.add(name, color)) {} else profiles.edit(profile.id, name, color)
        },
        onDelete = {
            onDismiss()
            val next = profile?.let { list.successorOf(it.id) }
            when {
                profile == null || next == null -> Unit
                profile.id == list.activeId -> onSwitch(next) { profiles.delete(profile.id) }
                else -> profiles.delete(profile.id)
            }
        },
        shortcuts = profiles.shortcuts.takeIf { profiles.supported && it.canPin },
        onDismiss = onDismiss,
    )
}

@Composable
private fun ProfileRow(profile: BrowserProfile, active: Boolean, managing: Boolean, onClick: () -> Unit) {
    Surface(shape = InnerShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .selectable(selected = active, role = Role.Button, onClick = onClick)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ProfileAvatar(profile, 36.dp)
            Spacer(Modifier.width(14.dp))
            Text(
                text = profile.name,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (managing) {
                Icon(
                    Icons.Filled.Edit,
                    contentDescription = stringResource(R.string.profile_edit),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            } else if (active) {
                Icon(
                    Icons.Filled.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

@Composable
private fun ProfileEditor(
    list: ProfileList,
    profile: BrowserProfile?,
    onSave: (String, Int) -> Unit,
    onDelete: () -> Unit,
    shortcuts: ProfileShortcuts?,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(profile?.name.orEmpty()) }
    var color by remember { mutableStateOf(profile?.color ?: list.freeColor()) }
    var confirming by remember { mutableStateOf(false) }
    val taken = !list.isNameFree(name, profile?.id)
    if (confirming && profile != null) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.profile_delete_title, profile.name)) },
            text = { Text(stringResource(R.string.profile_delete_text)) },
            confirmButton = {
                TextButton(onClick = onDelete) {
                    Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (profile == null) R.string.profile_add else R.string.profile_edit)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(PROFILE_NAME_MAX) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(stringResource(R.string.profile_name)) },
                    isError = taken,
                    supportingText = if (taken) {
                        { Text(stringResource(R.string.profile_name_taken)) }
                    } else {
                        null
                    },
                    shape = SmallShape,
                )
                MascotPicker(color, onPick = { color = it })
                if (profile != null && shortcuts != null) AddToHomeButton(shortcuts, profile)
                if (profile != null && list.profiles.size > 1) {
                    TextButton(onClick = { confirming = true }) {
                        Text(stringResource(R.string.profile_delete), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name, color) }, enabled = name.isNotBlank() && !taken) {
                Text(stringResource(if (profile == null) R.string.profile_create else R.string.save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun AddToHomeButton(shortcuts: ProfileShortcuts, profile: BrowserProfile) {
    val context = LocalContext.current
    val window = LocalWindowInfo.current
    val scope = rememberCoroutineScope()
    var waiting by remember { mutableStateOf(false) }
    TextButton(
        enabled = !waiting,
        onClick = {
            waiting = true
            scope.launch {
                if (!shortcuts.pinAndWait(window, profile)) {
                    Toast.makeText(context, R.string.profile_not_added_to_home, Toast.LENGTH_LONG).show()
                }
                waiting = false
            }
        },
    ) { Text(stringResource(R.string.profile_add_to_home)) }
}

@Composable
private fun MascotPicker(selected: Int, onPick: (Int) -> Unit) {
    val names = stringArrayResource(R.array.profile_mascots)
    Column(Modifier.selectableGroup()) {
        for (row in (0 until PROFILE_COLORS).chunked(4)) {
            Row(Modifier.fillMaxWidth()) {
                for (color in row) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(68.dp)
                            .selectable(selected = color == selected, role = Role.RadioButton) { onPick(color) }
                            .semantics { contentDescription = names[color] },
                        contentAlignment = Alignment.Center,
                    ) {
                        val ring = if (color == selected) MaterialTheme.colorScheme.primary else Color.Transparent
                        Mascot(
                            color,
                            Modifier
                                .size(60.dp)
                                .border(3.dp, ring, RoundedCornerShape(percent = 28))
                                .padding(5.dp),
                        )
                    }
                }
            }
        }
    }
}

/** The first row of the menu: which profile this is, and the way to the others. */
@Composable
fun ProfileMenuRow(profile: BrowserProfile, onClick: () -> Unit) {
    Surface(shape = InnerShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .clickable(role = Role.Button, onClickLabel = stringResource(R.string.profile_switch), onClick = onClick)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ProfileAvatar(profile, 30.dp)
            Spacer(Modifier.width(12.dp))
            Text(
                text = profile.name,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(R.string.profile_switch),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
