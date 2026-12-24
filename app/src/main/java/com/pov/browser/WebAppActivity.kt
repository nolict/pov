package com.pov.browser

import android.app.ActivityManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import com.pov.browser.adblock.SiteKey

/** An installed site in a window of its own. Not exported: only home screen icons made by Pov start it. */
class WebAppActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = WebApp.of(intent)
        val profile = app?.let { Profiles.get(this).list.profiles.firstOrNull { it.id == app.profileId } }
        if (profile == null) {
            Toast.makeText(this, R.string.profile_gone, Toast.LENGTH_SHORT).show()
            finishAndRemoveTask()
            return
        }
        @Suppress("DEPRECATION")
        setTaskDescription(ActivityManager.TaskDescription(app.name))
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced = false
        setContent { PovTheme { WebAppScreen(this, app, profile) } }
    }
}

@Composable
private fun WebAppScreen(activity: ComponentActivity, app: WebApp, profile: BrowserProfile) {
    val controller = remember { BrowserController(activity, profile, app) }
    DisposableEffect(controller) {
        controller.onNoTabs = activity::finishAndRemoveTask
        onDispose { controller.dispose() }
    }
    LifecycleStartEffect(controller) {
        controller.onVisible()
        onStopOrDispose { controller.onHidden() }
    }
    var pageHost by remember { mutableStateOf<View?>(null) }
    val tab = controller.activeTab
    val url = tab?.url.orEmpty()
    // Away from the app the user must see where they are, as anything could look like the app.
    val outside = !app.contains(url)

    KeepPlayingOnBack(controller)
    BackHandler(enabled = controller.canStepBack()) { controller.goBack() }
    SideEffect { controller.pageInFront = !controller.isFullscreen }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))) {
            if (outside && !controller.inSmallWindow) OutsideBar(url, onClose = controller::returnToApp)
            Box(Modifier.fillMaxWidth().weight(1f)) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context ->
                        PageFrame(context).also {
                            controller.attachHost(it)
                            pageHost = it
                        }
                    },
                )
                if (tab?.loading == true) {
                    LinearProgressIndicator(
                        progress = { (controller.activeTab?.progress ?: 0) / 100f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        StatusBarBackground(activity.window, pageHost.takeIf { !outside && !controller.isFullscreen })
        PageNotices(
            controller,
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp),
        )
        PageDialogs(controller, onOpenInIncognito = null)
        BackHandler(enabled = controller.isFullscreen) { controller.exitFullscreen() }
    }
}

@Composable
private fun OutsideBar(url: String, onClose: () -> Unit) {
    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            modifier = Modifier.padding(end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, stringResource(R.string.web_app_return)) }
            if (url.startsWith("https://")) {
                Icon(
                    Icons.Filled.Lock,
                    stringResource(R.string.secure_connection),
                    Modifier.padding(end = 6.dp).size(16.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                // The end of a host tells whose it is.
                text = SiteKey.hostFromUrl(url) ?: url,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.StartEllipsis,
            )
        }
    }
}
