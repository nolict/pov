package com.pov.browser

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pov.browser.adblock.SiteKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun InstallDialog(controller: BrowserController, request: InstallRequest, shortcuts: ProfileShortcuts, profileId: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val offer by produceState<InstallOffer?>(null, request) { value = withContext(Dispatchers.IO) { request.offer.get() } }
    var typed by remember { mutableStateOf<String?>(null) }
    var waiting by remember { mutableStateOf(false) }
    val ready = offer
    val name = typed ?: ready?.name.orEmpty()

    AlertDialog(
        onDismissRequest = controller::dismissInstall,
        title = { Text(stringResource(R.string.install)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                        contentAlignment = Alignment.Center,
                    ) {
                        val icon = ready?.icon
                        if (icon != null) {
                            Image(icon.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        } else {
                            Icon(painterResource(R.drawable.ic_install), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Column {
                        Text(SiteKey.hostFromUrl(request.pageUrl).orEmpty(), style = MaterialTheme.typography.bodyLarge)
                        if (ready != null) {
                            Text(
                                stringResource(if (ready.scope != null) R.string.install_window else R.string.install_tab),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
                if (ready == null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { typed = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.profile_name)) },
                        singleLine = true,
                    )
                }
            }
        },
        confirmButton = {
            val window = LocalWindowInfo.current
            TextButton(
                enabled = ready != null && name.isNotBlank() && !waiting,
                onClick = {
                    if (ready == null) return@TextButton
                    waiting = true
                    scope.launch {
                        val added = shortcuts.pinAndWait(window) { size ->
                            installShortcut(context, profileId, ready, name.trim(), size)
                        }
                        if (!added) Toast.makeText(context, R.string.profile_not_added_to_home, Toast.LENGTH_LONG).show()
                        controller.dismissInstall()
                    }
                },
            ) { Text(stringResource(R.string.install_confirm)) }
        },
        dismissButton = { TextButton(onClick = controller::dismissInstall) { Text(stringResource(R.string.cancel)) } },
    )
}
