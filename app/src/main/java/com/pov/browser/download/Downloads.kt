package com.pov.browser.download

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pov.browser.Profiles
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** The download queue. Lives as long as the process; [DownloadKeepAlive] keeps the process running. */
class Downloads private constructor(private val context: Context) {
    private class Running(val task: DownloadTask) {
        var lastBytes = task.downloaded
        var lastTime = SystemClock.elapsedRealtime()
        var speed = 0L
        var lastSave = lastTime
    }

    private val store = DownloadStore(context)
    private val publisher = DownloadPublisher(context)
    private val notifications = DownloadNotifications(context)
    private val main = Handler(Looper.getMainLooper())
    private val workers = Executors.newCachedThreadPool()
    private val clock = Executors.newSingleThreadScheduledExecutor()
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val lock = Any()

    // Guarded by lock.
    private val records = LinkedHashMap<Long, DownloadRecord>()
    private val running = HashMap<Long, Running>()
    private val interrupted = HashSet<Long>()
    private var ticker: ScheduledFuture<*>? = null

    /** Set when the system stopped our background job; cleared when it starts again or the user acts. */
    private var held = false

    var items by mutableStateOf<List<DownloadRecord>>(emptyList())
        private set
    var maxFiles by mutableStateOf(store.maxFiles)
        private set
    var wifiOnly by mutableStateOf(store.wifiOnly)
        private set

    init {
        for (saved in store.load()) {
            // The process died while this was active. Only the background job may resume it by itself.
            if (saved.isActive) interrupted.add(saved.id)
            records[saved.id] = if (saved.isActive) saved.copy(state = DownloadState.PAUSED) else saved
        }
        partialFolder().listFiles()?.forEach { file ->
            if (records[file.name.toLongOrNull()]?.state.let { it == null || it == DownloadState.COMPLETED }) file.delete()
        }
        publishItems()
        connectivity.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = onNetworkChanged()
            override fun onLost(network: Network) = onNetworkChanged()
        })
    }

    fun add(
        profileId: String,
        url: String,
        pageUrl: String?,
        fileName: String,
        mimeType: String?,
        userAgent: String?,
    ) = change {
        val id = maxOf(System.currentTimeMillis(), (records.keys.maxOrNull() ?: 0) + 1)
        records[id] = DownloadRecord(id, url, pageUrl, fileName, mimeType, userAgent, profileId)
    }

    /** For a file that is not finished yet; what stays behind is deleted at the next start. */
    fun newPageFile() = File(partialFolder().apply { mkdirs() }, "page-${UUID.randomUUID()}")

    /** Saves [file], which a page made itself, so there is nothing to fetch. */
    fun addFile(profileId: String, pageUrl: String?, fileName: String, mimeType: String?, file: File) {
        var id = 0L
        change {
            id = maxOf(System.currentTimeMillis(), (records.keys.maxOrNull() ?: 0) + 1)
            val size = file.length()
            records[id] = DownloadRecord(
                id, "blob:", pageUrl, fileName, mimeType, null, profileId, DownloadState.SAVING, downloaded = size, total = size,
            )
        }
        workers.execute {
            file.renameTo(partialFile(id))
            val done = publish(id)
            if (synchronized(lock) { id !in records }) partialFile(id).delete()
            done?.let(notifications::showCompleted)
            refresh()
        }
    }

    fun pause(id: Long) = change {
        val record = records[id] ?: return@change
        if (!record.isActive || record.state == DownloadState.SAVING) return@change
        records[id] = record.copy(state = DownloadState.PAUSED)
        running[id]?.task?.cancel()
    }

    fun pauseAll() = synchronized(lock) { records.keys.toList() }.forEach(::pause)

    fun resume(id: Long) = change {
        val record = records[id] ?: return@change
        if (record.isActive || record.state == DownloadState.COMPLETED) return@change
        records[id] = record.copy(state = DownloadState.QUEUED, error = null)
    }

    /** Continues [id] from a new link. The task itself starts over if the file behind it differs. */
    fun replaceLink(id: Long, profileId: String, url: String, userAgent: String?) = change {
        val record = records[id] ?: return@change
        if (record.isActive || record.state == DownloadState.COMPLETED) return@change
        records[id] = record.copy(url = url, userAgent = userAgent, profileId = profileId, state = DownloadState.QUEUED, error = null)
    }

    fun remove(id: Long, deleteFile: Boolean) = change {
        val record = records.remove(id) ?: return@change
        val task = running[id]?.task
        if (task != null) task.cancel() else workers.execute { partialFile(id).delete() }
        if (deleteFile && record.contentUri != null) {
            workers.execute { runCatching { context.contentResolver.delete(Uri.parse(record.contentUri), null, null) } }
        }
    }

    fun changeMaxFiles(value: Int) = change {
        store.maxFiles = value
        maxFiles = value
    }

    fun changeWifiOnly(value: Boolean) {
        store.wifiOnly = value
        wifiOnly = value
        DownloadKeepAlive.restart(context)
        onNetworkChanged()
    }

    /** The background job or service is up. */
    internal fun onHostStarted() {
        synchronized(lock) {
            held = false
            for (id in interrupted) {
                val record = records[id] ?: continue
                if (record.state == DownloadState.PAUSED) records[id] = record.copy(state = DownloadState.QUEUED)
            }
            interrupted.clear()
        }
        refresh()
    }

    /** The system wants the work to stop for now. Returns whether anything is left to do. */
    internal fun onHostStopped(): Boolean {
        synchronized(lock) {
            held = true
            running.values.forEach { it.task.cancel() }
        }
        return hasActive()
    }

    internal fun hasActive(): Boolean = synchronized(lock) { records.values.any { it.isActive } }

    private fun hasInterrupted(): Boolean = synchronized(lock) { interrupted.isNotEmpty() }

    internal fun progressNotification() = notifications.progress(synchronized(lock) { records.values.toList() })

    private fun change(edit: () -> Unit) {
        synchronized(lock) {
            held = false
            interrupted.clear()
            edit()
        }
        refresh()
    }

    private fun onNetworkChanged() {
        val allowed = isNetworkAllowed()
        synchronized(lock) { if (!allowed) running.values.forEach { it.task.cancel() } }
        refresh()
    }

    /** Starts what may start, then saves and shows the result. */
    private fun refresh() {
        val allowed = isNetworkAllowed()
        synchronized(lock) {
            if (!held) {
                for (record in records.values.toList()) {
                    if (record.id in running) continue
                    if (record.state != DownloadState.QUEUED && record.state != DownloadState.WAITING_NETWORK) continue
                    if (!allowed) {
                        records[record.id] = record.copy(state = DownloadState.WAITING_NETWORK)
                    } else if (running.size < store.maxFiles) {
                        start(record)
                    } else if (record.state == DownloadState.WAITING_NETWORK) {
                        records[record.id] = record.copy(state = DownloadState.QUEUED)
                    }
                }
            }
            if (running.isNotEmpty() && ticker == null) {
                ticker = clock.scheduleWithFixedDelay(::tick, TICK_MS, TICK_MS, TimeUnit.MILLISECONDS)
            } else if (running.isEmpty()) {
                ticker?.cancel(false)
                ticker = null
            }
        }
        save()
        publishItems()
        main.post {
            // An interrupted download may still have a rescheduled job on its way; leave that alone.
            if (hasActive()) DownloadKeepAlive.start(context) else if (!hasInterrupted()) DownloadKeepAlive.stop(context)
        }
    }

    private fun start(record: DownloadRecord) {
        val task = DownloadTask(
            DownloadRequest(record.url, record.mimeType, record.checkpoint),
            partialFile(record.id),
            Environment(record),
        )
        running[record.id] = Running(task)
        records[record.id] = record.copy(state = DownloadState.RUNNING, error = null)
        workers.execute {
            val outcome = try {
                task.run()
            } catch (_: RuntimeException) {
                DownloadOutcome.Failed(DownloadError.STORAGE)
            }
            finish(record.id, task, outcome)
        }
    }

    private fun finish(id: Long, task: DownloadTask, outcome: DownloadOutcome) {
        val checkpoint = task.checkpoint()
        fun update(edit: (DownloadRecord) -> DownloadRecord) = synchronized(lock) {
            records[id]?.let {
                records[id] = edit(
                    it.copy(
                        checkpoint = checkpoint,
                        downloaded = task.downloaded,
                        total = task.totalBytes,
                        bytesPerSecond = 0,
                        activeConnections = 0,
                    ),
                )
            }
        }
        var done: DownloadRecord? = null
        when (outcome) {
            DownloadOutcome.Completed -> {
                update { it.copy(state = DownloadState.SAVING) }
                save()
                publishItems()
                done = publish(id)
            }
            // Paused by the user, or stopped by the system and still wanted.
            DownloadOutcome.Cancelled, DownloadOutcome.NetworkLost -> update {
                if (it.state == DownloadState.RUNNING) it.copy(state = DownloadState.WAITING_NETWORK) else it
            }
            is DownloadOutcome.Failed -> update { it.copy(state = DownloadState.FAILED, error = outcome.error) }
        }
        val removed = synchronized(lock) {
            running.remove(id)
            id !in records
        }
        if (removed) partialFile(id).delete()
        done?.let(notifications::showCompleted)
        refresh()
    }

    /** Moves the finished file to the public folder; null when that failed. */
    private fun publish(id: Long): DownloadRecord? {
        val record = synchronized(lock) { records[id] } ?: return null
        val result = try {
            val uri = publisher.publish(partialFile(id), record.fileName, record.mimeType)
            partialFile(id).delete()
            record.copy(state = DownloadState.COMPLETED, checkpoint = null, contentUri = uri?.toString())
        } catch (_: IOException) {
            val noSpace = partialFile(id).usableSpace < record.total
            record.copy(state = DownloadState.FAILED, error = if (noSpace) DownloadError.NO_SPACE else DownloadError.STORAGE)
        }
        synchronized(lock) { if (id in records) records[id] = result }
        return result.takeIf { it.state == DownloadState.COMPLETED }
    }

    private fun tick() {
        val now = SystemClock.elapsedRealtime()
        val current = synchronized(lock) { running.toMap() }
        var dirty = false
        for ((id, run) in current) {
            val bytes = run.task.downloaded
            val sample = (bytes - run.lastBytes).coerceAtLeast(0) * 1000 / (now - run.lastTime).coerceAtLeast(1)
            run.speed = if (run.speed == 0L) sample else (run.speed * 7 + sample * 3) / 10
            run.lastBytes = bytes
            run.lastTime = now
            val checkpoint = if (now - run.lastSave >= SAVE_MS) run.task.checkpoint().also { run.lastSave = now } else null
            dirty = dirty || checkpoint != null
            synchronized(lock) {
                val record = records[id]
                if (record?.state == DownloadState.RUNNING) {
                    records[id] = record.copy(
                        checkpoint = checkpoint ?: record.checkpoint,
                        downloaded = bytes,
                        total = run.task.totalBytes,
                        bytesPerSecond = run.speed,
                        activeConnections = run.task.activeConnections,
                    )
                }
            }
        }
        if (dirty) save()
        publishItems()
        DownloadKeepAlive.update(context, progressNotification())
    }

    private fun save() {
        // Snapshot and write under one lock so an older list can never overwrite a newer one.
        synchronized(store) { store.save(synchronized(lock) { records.values.toList() }) }
    }

    private fun publishItems() {
        main.post { items = synchronized(lock) { records.values.sortedByDescending { it.id } } }
    }

    private fun isNetworkAllowed(): Boolean {
        val capabilities = connectivity.getNetworkCapabilities(connectivity.activeNetwork) ?: return false
        if (!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return false
        return !store.wifiOnly || capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    private fun partialFolder() = File(context.getExternalFilesDir(null) ?: context.filesDir, "partial")

    private fun partialFile(id: Long) = File(partialFolder(), id.toString())

    private inner class Environment(private val record: DownloadRecord) : DownloadEnvironment {
        override fun headersFor(url: String) = buildMap {
            put("Accept", "*/*")
            record.userAgent?.takeIf { it.isNotBlank() }?.let { put("User-Agent", it) }
            Profiles.cookiesFor(context, record.profileId)?.getCookie(url)?.takeIf { it.isNotBlank() }?.let { put("Cookie", it) }
            HttpRules.referer(record.pageUrl, url)?.let { put("Referer", it) }
        }

        override fun onResponse(url: String, headers: Map<String?, List<String>>) {
            val fresh = headers.filterKeys { it.equals("Set-Cookie", ignoreCase = true) }.values.flatten()
            if (fresh.isEmpty()) return
            val cookies = Profiles.cookiesFor(context, record.profileId) ?: return
            fresh.forEach { cookies.setCookie(url, it) }
        }

        override fun isNetworkAllowed() = this@Downloads.isNetworkAllowed()

        // The finished file is copied, so for a moment it exists twice.
        override fun hasSpaceFor(file: File, total: Long) =
            (file.parentFile ?: file).usableSpace > 2 * total + SPACE_MARGIN
    }

    companion object {
        private const val TICK_MS = 500L
        private const val SAVE_MS = 5_000L
        private const val SPACE_MARGIN = 32L shl 20

        @Volatile private var instance: Downloads? = null

        fun getInstance(context: Context): Downloads = instance ?: synchronized(this) {
            instance ?: Downloads(context.applicationContext).also { instance = it }
        }
    }
}
