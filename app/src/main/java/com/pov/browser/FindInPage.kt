package com.pov.browser

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first

/** A search in the page of [tabId]. */
class FindInPage(val tabId: Long) {
    var query by mutableStateOf("")

    /** The match that is marked, from 1; 0 without matches. */
    var current by mutableIntStateOf(0)
    var count by mutableIntStateOf(0)
}

/** Takes the place of the address bar while the user searches the page. */
@Composable
internal fun FindBar(controller: BrowserController, find: FindInPage, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val keyboard = LocalSoftwareKeyboardController.current
    val window = LocalWindowInfo.current
    val focus = remember { FocusRequester() }
    LaunchedEffect(find) {
        // The keyboard only opens once the menu has given the focus back.
        snapshotFlow { window.isWindowFocused }.first { it }
        focus.requestFocus()
        keyboard?.show()
    }
    Surface(
        modifier = modifier
            .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = scheme.surfaceContainerHigh,
        shadowElevation = 4.dp,
    ) {
        Row(
            modifier = Modifier.height(56.dp).padding(start = 20.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val hint = stringResource(R.string.find_in_page)
            BasicTextField(
                value = find.query,
                onValueChange = controller::findInPage,
                modifier = Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = hint },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = scheme.onSurface),
                cursorBrush = SolidColor(scheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                // Shows more of the page; the first match is marked already.
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                decorationBox = { field ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (find.query.isEmpty()) {
                            Text(hint, style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant, maxLines = 1)
                        }
                        field()
                    }
                },
            )
            if (find.query.isNotEmpty()) {
                val position = stringResource(R.string.find_position, find.current, find.count)
                Text(
                    text = "${find.current}/${find.count}",
                    modifier = Modifier
                        .padding(horizontal = 8.dp)
                        .semantics {
                            contentDescription = position
                            liveRegion = LiveRegionMode.Polite
                        },
                    style = MaterialTheme.typography.labelLarge,
                    color = if (find.count == 0) scheme.error else scheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = { controller.findNext(forward = false) }, enabled = find.count > 0) {
                Icon(Icons.Filled.KeyboardArrowUp, stringResource(R.string.find_previous))
            }
            IconButton(onClick = { controller.findNext(forward = true) }, enabled = find.count > 0) {
                Icon(Icons.Filled.KeyboardArrowDown, stringResource(R.string.find_next))
            }
            IconButton(onClick = controller::closeFind) {
                Icon(Icons.Filled.Close, stringResource(R.string.close), Modifier.size(20.dp))
            }
        }
    }
}
