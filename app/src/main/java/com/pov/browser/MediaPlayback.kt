package com.pov.browser

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.graphics.drawable.toBitmap

/** The page behind the media notification. */
class MediaSource(
    /** Shows the page. */
    val open: PendingIntent,
    /** Gives the page an order, with a time in seconds for "seekto". */
    val send: (action: String, time: Double) -> Unit,
    /** Something else plays now, or the user swiped the notification away. */
    val released: () -> Unit,
)

/** The media notification of Android and what keeps Pov running while something plays. For the main thread only. */
class MediaPlayback private constructor(private val context: Context) {
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var session: MediaSession? = null
    private var source: MediaSource? = null
    private var now: NowPlaying? = null
    private var art: Bitmap? = null
    private var listening = false
    private val appIcon by lazy { context.packageManager.getApplicationIcon(context.packageName).toBitmap(256, 256) }
    private var starting = false
    val active: Boolean get() = source != null
    val playing: Boolean get() = now?.playing == true

    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = order("pause")
    }

    // Not at once: the next song must be able to start, which Android forbids to an app that left the foreground.
    private val rest = Runnable { if (!playing) service?.rest() }

    init {
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.media_channel), NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            },
        )
    }

    /** Only something that plays can take the place of another page. */
    fun update(from: MediaSource, playing: NowPlaying, picture: Bitmap?) {
        val before = source
        if (before !== from) {
            if (!playing.playing) return
            source = from
            before?.send("pause", 0.0)
            before?.released()
        }
        now = playing
        art = picture ?: appIcon
        val session = session ?: MediaSession(context, "Pov").also {
            it.setCallback(callback, handler)
            session = it
        }
        session.setSessionActivity(from.open)
        session.setMetadata(metadata(playing, art))
        session.setPlaybackState(state(playing))
        session.isActive = true
        listen(playing.playing)
        handler.removeCallbacks(rest)
        if (playing.playing) keepRunning() else handler.postDelayed(rest, REST_MS)
        notifications.notify(ID, notification())
    }

    fun end(from: MediaSource) {
        if (source !== from) return
        source = null
        now = null
        art = null
        handler.removeCallbacks(rest)
        listen(false)
        session?.release()
        session = null
        // Android ends the app when a service is stopped before it could show its notification; that one stops itself.
        if (!starting) context.stopService(Intent(context, MediaService::class.java))
        notifications.cancel(ID)
        from.released()
    }

    internal fun onStarted() {
        starting = false
    }

    fun order(action: String) {
        val source = source ?: return
        // Nothing may play on without the controls for it.
        source.send(if (action == DISMISS) "pause" else action, 0.0)
        if (action == DISMISS) end(source)
    }

    private val callback = object : MediaSession.Callback() {
        override fun onPlay() = order("play")
        override fun onPause() = order("pause")
        override fun onStop() = order("pause")
        override fun onSkipToNext() = order("nexttrack")
        override fun onSkipToPrevious() = order("previoustrack")
        override fun onSeekTo(position: Long) {
            source?.send("seekto", position / 1000.0)
        }
    }

    private fun listen(on: Boolean) {
        if (on == listening) return
        listening = on
        if (on) {
            context.registerReceiver(unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        } else {
            context.unregisterReceiver(unplugged)
        }
    }

    private fun keepRunning() {
        if (starting || service?.inFront == true) return
        try {
            context.startForegroundService(Intent(context, MediaService::class.java))
            starting = true
        } catch (e: IllegalStateException) {
            // Android refuses this to an app in the background; the page plays on for as long as Android lets it.
            Log.w("MediaPlayback", "Not allowed to keep running", e)
        }
    }

    private fun metadata(now: NowPlaying, art: Bitmap?) = MediaMetadata.Builder()
        .putString(MediaMetadata.METADATA_KEY_TITLE, now.title)
        .putString(MediaMetadata.METADATA_KEY_ARTIST, now.artist)
        .putString(MediaMetadata.METADATA_KEY_ALBUM, now.album)
        .putLong(MediaMetadata.METADATA_KEY_DURATION, now.duration)
        .apply { if (art != null) putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art) }
        .build()

    private fun state(now: NowPlaying): PlaybackState {
        var actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE
        if (now.duration > 0) actions = actions or PlaybackState.ACTION_SEEK_TO
        if (now.next) actions = actions or PlaybackState.ACTION_SKIP_TO_NEXT
        if (now.previous) actions = actions or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        return PlaybackState.Builder()
            .setActions(actions)
            .setState(if (now.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, now.position, if (now.playing) now.speed else 0f)
            .build()
    }

    /** From Android 13 on the buttons come from [state]; older versions show these actions. */
    fun notification(): Notification {
        val now = now
        val builder = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_play)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
        if (now == null) return builder.build()
        val actions = listOfNotNull(
            action(R.drawable.ic_previous, R.string.media_previous, "previoustrack").takeIf { now.previous },
            if (now.playing) action(R.drawable.ic_pause, R.string.media_pause, "pause") else action(R.drawable.ic_play, R.string.media_play, "play"),
            action(R.drawable.ic_next, R.string.media_next, "nexttrack").takeIf { now.next },
        )
        return builder
            .setContentTitle(now.title)
            .setContentText(now.artist)
            .setLargeIcon(art)
            .setContentIntent(source?.open)
            .setDeleteIntent(orderIntent(DISMISS))
            .setOngoing(now.playing)
            .setActions(*actions.toTypedArray())
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(session?.sessionToken)
                    .setShowActionsInCompactView(*actions.indices.toList().toIntArray()),
            )
            .build()
    }

    private fun action(icon: Int, label: Int, order: String) =
        Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(context, icon), context.getString(label), orderIntent(order)).build()

    private fun orderIntent(order: String) = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, MediaOrderReceiver::class.java).setAction(order),
        PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        const val ID = 7003
        private const val CHANNEL = "media"
        private const val DISMISS = "dismiss"
        private const val REST_MS = 60_000L

        @SuppressLint("StaticFieldLeak")
        internal var service: MediaService? = null

        // Holds the application's context only.
        @SuppressLint("StaticFieldLeak")
        private var instance: MediaPlayback? = null

        fun get(context: Context): MediaPlayback =
            instance ?: MediaPlayback(context.applicationContext).also { instance = it }
    }
}

class MediaOrderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = MediaPlayback.get(context).order(intent.action.orEmpty())
}

/** Keeps Pov running while a page plays behind other apps or with the screen off. */
class MediaService : Service() {
    var inFront = false
        private set

    override fun onCreate() {
        MediaPlayback.service = this
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val playback = MediaPlayback.get(this)
        // Android demands this after every start, even when the page has stopped in the meantime.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(MediaPlayback.ID, playback.notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(MediaPlayback.ID, playback.notification())
        }
        inFront = true
        playback.onStarted()
        if (!playback.active) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    fun rest() {
        stopForeground(STOP_FOREGROUND_DETACH)
        inFront = false
    }

    override fun onDestroy() {
        if (MediaPlayback.service === this) MediaPlayback.service = null
    }
}

/** On an intent to [MainActivity]: the tab whose media notification was tapped. */
internal const val EXTRA_MEDIA_TAB = "media_tab"
