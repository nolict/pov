package com.pov.browser.download

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.annotation.RequiresApi
import com.pov.browser.MainActivity
import com.pov.browser.R

/**
 * Keeps the process running while downloads are active: a user-initiated transfer job on Android 14+,
 * where data-sync services are limited to six hours a day, and a foreground service before that.
 */
object DownloadKeepAlive {
    private const val JOB_ID = 7001

    fun start(context: Context) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val scheduler = context.getSystemService(JobScheduler::class.java)
                if (scheduler.getPendingJob(JOB_ID) == null) scheduler.schedule(job(context))
            } else if (!DownloadService.started) {
                context.startForegroundService(Intent(context, DownloadService::class.java))
            }
        } catch (_: RuntimeException) {
            // Not allowed from the background; downloads still run while the app is open.
        }
    }

    fun stop(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            DownloadJobService.finish()
            context.getSystemService(JobScheduler::class.java).cancel(JOB_ID)
        } else if (DownloadService.started) {
            context.stopService(Intent(context, DownloadService::class.java))
        }
    }

    /** Applies a changed network requirement. */
    fun restart(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        val scheduler = context.getSystemService(JobScheduler::class.java)
        if (scheduler.getPendingJob(JOB_ID) != null) scheduler.cancel(JOB_ID)
    }

    fun update(context: Context, notification: Notification) {
        val shown = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            DownloadJobService.isRunning
        } else {
            DownloadService.started
        }
        if (shown) {
            context.getSystemService(NotificationManager::class.java)
                .notify(DownloadNotifications.PROGRESS_ID, notification)
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun job(context: Context): JobInfo {
        val network = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
        if (DownloadStore(context).wifiOnly) {
            network.addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
        }
        return JobInfo.Builder(JOB_ID, ComponentName(context, DownloadJobService::class.java))
            .setUserInitiated(true)
            .setRequiredNetwork(network.build())
            .build()
    }
}

@SuppressLint("SpecifyJobSchedulerIdRange")
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
class DownloadJobService : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        val downloads = Downloads.getInstance(this)
        setNotification(
            params,
            DownloadNotifications.PROGRESS_ID,
            downloads.progressNotification(),
            JOB_END_NOTIFICATION_POLICY_REMOVE,
        )
        current = this to params
        downloads.onHostStarted()
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        current = null
        if (params.stopReason == JobParameters.STOP_REASON_CANCELLED_BY_APP) return false
        return Downloads.getInstance(this).onHostStopped()
    }

    companion object {
        // Used on the main thread; only read elsewhere.
        @SuppressLint("StaticFieldLeak")
        @Volatile private var current: Pair<DownloadJobService, JobParameters>? = null
        val isRunning: Boolean get() = current != null

        fun finish() {
            val (service, params) = current ?: return
            current = null
            service.jobFinished(params, false)
        }
    }
}

class DownloadService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val downloads = Downloads.getInstance(this)
        startForeground(DownloadNotifications.PROGRESS_ID, downloads.progressNotification())
        started = true
        if (downloads.hasActive()) downloads.onHostStarted() else stopSelf()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        started = false
    }

    companion object {
        @Volatile var started = false
            private set
    }
}

class DownloadActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Downloads.getInstance(context).pauseAll()
}

class DownloadNotifications(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    init {
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.downloads), NotificationManager.IMPORTANCE_LOW),
        )
    }

    fun progress(records: List<DownloadRecord>): Notification {
        val active = records.filter { it.isActive }
        val running = active.filter { it.state == DownloadState.RUNNING }
        val total = running.sumOf { it.total.coerceAtLeast(0) }
        val known = running.isNotEmpty() && running.all { it.total > 0 }
        val waiting = active.isNotEmpty() && active.all { it.state == DownloadState.WAITING_NETWORK }
        val pause = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, DownloadActionReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return base()
            .setContentTitle(
                active.singleOrNull()?.fileName
                    ?: context.resources.getQuantityString(R.plurals.downloads_active, active.size, active.size),
            )
            .setContentText(
                if (waiting) {
                    context.getString(R.string.download_status_waiting_network)
                } else {
                    context.getString(R.string.download_speed, formatBytes(context, running.sumOf { it.bytesPerSecond }))
                },
            )
            .setProgress(
                if (waiting) 0 else 1000,
                if (known) (running.sumOf { it.downloaded } * 1000 / total).toInt() else 0,
                !known && !waiting,
            )
            .setOngoing(true)
            .setContentIntent(openApp())
            .addAction(Notification.Action.Builder(null, context.getString(R.string.download_pause), pause).build())
            .build()
    }

    fun showCompleted(record: DownloadRecord) {
        val open = record.contentUri?.let {
            PendingIntent.getActivity(
                context,
                record.id.hashCode(),
                viewIntent(context, Uri.parse(it), record.mimeType),
                PendingIntent.FLAG_IMMUTABLE,
            )
        }
        manager.notify(
            record.id.toString(),
            COMPLETED_ID,
            base()
                .setContentTitle(record.fileName)
                .setContentText(context.getString(R.string.download_status_successful))
                .setContentIntent(open ?: openApp())
                .setAutoCancel(true)
                .build(),
        )
    }

    private fun base() = Notification.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.ic_download)
        .setOnlyAlertOnce(true)

    private fun openApp() = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        const val PROGRESS_ID = 7001
        private const val COMPLETED_ID = 7002
        private const val CHANNEL = "downloads"

        fun viewIntent(context: Context, uri: Uri, mimeType: String?): Intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, context.contentResolver.getType(uri) ?: mimeType ?: "*/*")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

        fun formatBytes(context: Context, bytes: Long): String =
            android.text.format.Formatter.formatShortFileSize(context, bytes)
    }
}

private fun formatBytes(context: Context, bytes: Long) = DownloadNotifications.formatBytes(context, bytes)
