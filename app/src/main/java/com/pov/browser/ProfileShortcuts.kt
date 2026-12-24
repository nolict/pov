package com.pov.browser

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Icon
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors

/** Home screen icons that open Pov in one profile. The shortcut id is the profile id. */
class ProfileShortcuts(private val context: Context) {
    private val manager: ShortcutManager? = context.getSystemService(ShortcutManager::class.java)
    private val worker = Executors.newSingleThreadExecutor()

    val canPin: Boolean get() = manager?.isRequestPinShortcutSupported == true

    /** Goes up each time the launcher reports a new icon. It reports nothing when the user or the system refuses. */
    var pinned by mutableIntStateOf(0)
        private set

    init {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                pinned++
                Toast.makeText(context, R.string.profile_added_to_home, Toast.LENGTH_SHORT).show()
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(ACTION_PINNED), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    /** Asks the launcher, which asks the user; false when it cannot even be asked. */
    fun pin(profile: BrowserProfile): Boolean = runCatching {
        val done = Intent(ACTION_PINNED).setPackage(context.packageName)
        val callback = PendingIntent.getBroadcast(context, 0, done, PendingIntent.FLAG_IMMUTABLE)
        manager?.requestPinShortcut(shortcut(profile, 0), callback.intentSender)
    }.getOrNull() == true

    /** Fills the menu of the app icon and brings the icons on the home screen up to date. */
    fun sync(profiles: List<BrowserProfile>) {
        val manager = manager ?: return
        worker.execute {
            // The launcher may refuse, for example while the device is locked. The next start tries again.
            runCatching {
                val shortcuts = profiles.mapIndexed { rank, profile -> shortcut(profile, rank) }
                manager.dynamicShortcuts = shortcuts.take(manager.maxShortcutCountPerActivity)
                val pinned = manager.pinnedShortcuts
                val pinnedIds = pinned.map { it.id }
                manager.updateShortcuts(shortcuts.filter { it.id in pinnedIds })
                // Only the user can remove these; without this they would open somebody else's profile.
                val gone = pinned.filter { it.isEnabled && profiles.none { profile -> profile.id == it.id } }.map { it.id }
                if (gone.isNotEmpty()) manager.disableShortcuts(gone, context.getString(R.string.profile_gone))
            }
        }
    }

    private fun shortcut(profile: BrowserProfile, rank: Int): ShortcutInfo =
        ShortcutInfo.Builder(context, profile.id)
            .setShortLabel(profile.name)
            .setIcon(Icon.createWithAdaptiveBitmap(icon(profile.color)))
            .setIntent(Intent(Intent.ACTION_MAIN).setComponent(ComponentName(context, ENTRY)).putExtra(EXTRA_PROFILE, profile.id))
            .setRank(rank)
            .build()

    /** The launcher shows the middle two thirds; the rest only gets the color of the mascot's background. */
    private fun icon(color: Int): Bitmap {
        val size = manager?.iconMaxWidth?.takeIf { it > 0 } ?: 256
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val mascot = checkNotNull(context.getDrawable(mascotRes(color)))
        val canvas = Canvas(bitmap)
        val inset = size / 6
        mascot.setBounds(inset, inset, size - inset, size - inset)
        mascot.draw(canvas)
        canvas.drawColor(bitmap.getPixel(inset + 2, inset + 2))
        mascot.draw(canvas)
        return bitmap
    }

    companion object {
        /** Not exported, so other apps cannot choose the profile. */
        private const val ENTRY = "com.pov.browser.ProfileEntry"
        private const val ACTION_PINNED = "com.pov.browser.PROFILE_PINNED"
        private const val EXTRA_PROFILE = "profile"

        fun profileOf(intent: Intent): String? =
            if (intent.component?.className == ENTRY) intent.getStringExtra(EXTRA_PROFILE) else null
    }
}
