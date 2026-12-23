package com.pov.browser.download

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.channels.ClosedByInterruptException
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

enum class DownloadError { NETWORK, LINK_REJECTED, NO_SPACE, STORAGE, INSECURE }

sealed interface DownloadOutcome {
    data object Completed : DownloadOutcome
    data object Cancelled : DownloadOutcome
    data object NetworkLost : DownloadOutcome
    data class Failed(val error: DownloadError) : DownloadOutcome
}

data class DownloadCheckpoint(
    val total: Long,
    val validator: String?,
    val segments: List<SegmentState>,
)

data class DownloadRequest(
    val url: String,
    val expectedMime: String?,
    val checkpoint: DownloadCheckpoint? = null,
    val maxConnections: Int = 16,
    /** How long each connection count is measured before trying the next. */
    val tuneWindowMs: Long = 2_000,
)

interface DownloadEnvironment {
    /** Request headers for one hop; called again for every redirect so cookies stay with their host. */
    fun headersFor(url: String): Map<String, String>
    fun onResponse(url: String, headers: Map<String?, List<String>>) = Unit
    fun isNetworkAllowed(): Boolean
    fun isUrlAllowed(url: String): Boolean = url.startsWith("https://", ignoreCase = true)

    /** Whether [file] can grow to [total] bytes and still be copied to its final place. */
    fun hasSpaceFor(file: File, total: Long): Boolean = true
    fun backoffMs(failures: Int): Long = 1000L shl (failures - 1).coerceIn(0, 4)
}

/** Downloads one file into [file]. [run] blocks; every other member may be called from any thread. */
class DownloadTask(
    private val request: DownloadRequest,
    private val file: File,
    private val env: DownloadEnvironment,
) {
    private class Rejected(val code: Int, val retryAfterMs: Long?) : IOException("HTTP $code")
    private class Surplus : IOException("Too many connections")
    private class ContentChanged : IOException("Content changed")
    private class Fatal(val error: DownloadError) : IOException(error.name)
    private class Response(val connection: HttpURLConnection, val url: String) {
        val code: Int = connection.responseCode
        fun header(name: String): String? = connection.getHeaderField(name)
    }

    private val lock = Any()
    private val connections: MutableSet<HttpURLConnection> =
        Collections.newSetFromMap(ConcurrentHashMap<HttpURLConnection, Boolean>())
    private val threads: MutableSet<Thread> = Collections.newSetFromMap(ConcurrentHashMap<Thread, Boolean>())

    @Volatile private var plan = SegmentPlan.whole(-1)
    @Volatile private var total = -1L
    @Volatile private var validator: String? = null
    @Volatile private var resolvedUrl: String? = null
    @Volatile private var cancelled = false
    @Volatile private var stop: DownloadOutcome? = null
    @Volatile private var restart = false
    @Volatile private var output: RandomAccessFile? = null
    @Volatile private var finished = false
    private var workers = 0
    private var target = 1
    private var serverLimited = false
    private val extra = mutableListOf<Thread>()

    init {
        restore()
    }

    val downloaded: Long get() = plan.downloaded
    val totalBytes: Long get() = total
    val activeConnections: Int get() = connections.size

    /** Progress that is certainly on disk: positions are read first, then the data is flushed. */
    fun checkpoint(): DownloadCheckpoint {
        val state = synchronized(lock) { DownloadCheckpoint(total, validator, plan.snapshot()) }
        try {
            output?.channel?.takeIf { it.isOpen }?.force(false)
        } catch (_: IOException) {
        }
        return state
    }

    fun cancel() {
        cancelled = true
        interruptAll()
    }

    fun run(): DownloadOutcome {
        if (total >= 0 && plan.isComplete) return DownloadOutcome.Completed
        return try {
            file.parentFile?.mkdirs()
            RandomAccessFile(file, "rw").use { out ->
                output = out
                repeat(MAX_RESTARTS) {
                    restart = false
                    val outcome = runOnce(out)
                    if (!restart || cancelled) return@use outcome
                    reset()
                    out.setLength(0)
                }
                DownloadOutcome.Failed(DownloadError.LINK_REJECTED)
            }
        } catch (_: IOException) {
            if (cancelled) DownloadOutcome.Cancelled else DownloadOutcome.Failed(DownloadError.STORAGE)
        } finally {
            output = null
            // cancel() may have interrupted the caller's thread, which is reused for other work.
            Thread.interrupted()
        }
    }

    private fun restore() {
        val saved = request.checkpoint ?: return
        val complete = saved.total >= 0 && saved.segments.all { it.pos >= it.end }
        val usable = saved.total >= 0 && saved.segments.isNotEmpty() && file.length() == saved.total
        if (!usable || (saved.validator == null && !complete)) return
        total = saved.total
        validator = saved.validator
        plan = SegmentPlan(saved.segments)
    }

    private fun reset() = synchronized(lock) {
        total = -1
        validator = null
        resolvedUrl = null
        plan = SegmentPlan.whole(-1)
        stop = null
    }

    private fun runOnce(out: RandomAccessFile): DownloadOutcome {
        threads.add(Thread.currentThread())
        try {
            if (cancelled) return DownloadOutcome.Cancelled
            synchronized(lock) {
                finished = false
                workers = 1
                target = 1
                serverLimited = false
                extra.clear()
            }
            var tuner: Thread? = null
            work(out) { tuner = startParallel(out) }
            joinWorkers()
            finished = true
            tuner?.let {
                it.interrupt()
                joinFully(it)
            }
            // The tuner may have added workers just before it stopped.
            joinWorkers()
        } finally {
            threads.remove(Thread.currentThread())
        }
        return when {
            cancelled -> DownloadOutcome.Cancelled
            stop != null -> stop!!
            total >= 0 && plan.isComplete -> DownloadOutcome.Completed
            else -> DownloadOutcome.Failed(DownloadError.NETWORK)
        }
    }

    private fun joinWorkers() = synchronized(lock) { extra.toList() }.forEach(::joinFully)

    private fun joinFully(thread: Thread) {
        while (thread.isAlive) {
            try {
                thread.join()
            } catch (_: InterruptedException) {
                // Only cancel() and halt() interrupt, and both stop the workers too.
            }
        }
    }

    private fun startParallel(out: RandomAccessFile): Thread? {
        if (request.maxConnections <= 1 || validator == null || total < MIN_PARALLEL_SIZE) return null
        growTo(minOf(START_CONNECTIONS, request.maxConnections), out)
        return Thread({ tune(out) }, "download-tuner").also { it.start() }
    }

    private fun growTo(count: Int, out: RandomAccessFile) = synchronized(lock) {
        target = count
        repeat(count - workers) {
            workers++
            extra += Thread({
                threads.add(Thread.currentThread())
                try {
                    work(out) {}
                } finally {
                    threads.remove(Thread.currentThread())
                }
            }, "download-worker").also { it.start() }
        }
    }

    /**
     * Doubles the connections while that makes the download clearly faster, and goes back when it does
     * not. More connections only help when the server or a long route limits each one; on a line that is
     * already full they just get in each other's way.
     */
    private fun tune(out: RandomAccessFile) {
        try {
            var speed = measure() ?: return
            while (target < request.maxConnections) {
                val previous = target
                growTo(minOf(previous * 2, request.maxConnections), out)
                val faster = measure() ?: return
                if (faster < speed * MIN_GAIN) {
                    synchronized(lock) { target = previous }
                    return
                }
                speed = faster
            }
        } catch (_: InterruptedException) {
            // Finished or stopped.
        }
    }

    /** Bytes per window at the current connection count, or null when there is nothing left to tune. */
    private fun measure(): Long? {
        // New connections need a moment to reach their speed.
        Thread.sleep(request.tuneWindowMs / 2)
        val before = plan.downloaded
        Thread.sleep(request.tuneWindowMs)
        val done = synchronized(lock) { finished || halted || serverLimited || workers < target }
        return if (done) null else plan.downloaded - before
    }

    /** Takes this worker out of the count when the tuner asked for fewer; the caller must then stop. */
    private fun retireIfSurplus(segment: SegmentPlan.Segment): Boolean = synchronized(lock) {
        if (workers <= target) return false
        plan.release(segment)
        workers--
        true
    }

    private val halted: Boolean get() = cancelled || restart || stop != null

    /** Downloads segments until none is left. [onFirstResponse] runs once the server accepted a range. */
    private fun work(out: RandomAccessFile, onFirstResponse: () -> Unit) {
        var announce: (() -> Unit)? = onFirstResponse
        var segment = claimOrLeave() ?: return
        var failures = 0
        while (true) {
            if (halted) return leave(segment)
            val before = segment.pos
            var delay: Long? = null
            try {
                val (response, ranged) = connect(segment, out)
                try {
                    // A fresh plan replaces the placeholder once the size is known. This response starts at byte 0,
                    // so claim that segment before the extra workers can.
                    if (before == 0L && total >= 0 && segment.end == SegmentPlan.UNKNOWN_END) {
                        segment = claimOrLeave() ?: return
                    }
                    if (ranged) announce?.invoke()
                    announce = null
                    transfer(response, segment, out)
                } finally {
                    close(response.connection)
                }
                failures = 0
                segment = claimOrLeave() ?: return
                continue
            } catch (e: Fatal) {
                halt(DownloadOutcome.Failed(e.error))
                return leave(segment)
            } catch (_: Surplus) {
                return
            } catch (_: ContentChanged) {
                if (leaveIfOthersWork(segment)) return
                restart = true
                interruptAll()
                return leave(segment)
            } catch (e: Rejected) {
                // Servers that limit connections refuse the extra ones; carry on with the rest.
                if (leaveIfOthersWork(segment)) {
                    synchronized(lock) { serverLimited = true }
                    return
                }
                delay = e.retryAfterMs
                val hadResolved = resolvedUrl != null
                resolvedUrl = null
                if (e.code !in RETRYABLE && !hadResolved) {
                    halt(DownloadOutcome.Failed(DownloadError.LINK_REJECTED))
                    return leave(segment)
                }
            } catch (_: ClosedByInterruptException) {
                return leave(segment)
            } catch (_: IOException) {
                if (halted) return leave(segment)
            }
            if (!env.isNetworkAllowed()) {
                halt(DownloadOutcome.NetworkLost)
                return leave(segment)
            }
            if (segment.pos - before >= PROGRESS_RESETS_FAILURES) failures = 0
            failures++
            if (failures > MAX_FAILURES) {
                if (leaveIfOthersWork(segment)) return
                halt(DownloadOutcome.Failed(DownloadError.NETWORK))
                return leave(segment)
            }
            try {
                Thread.sleep(delay ?: env.backoffMs(failures))
            } catch (_: InterruptedException) {
                return leave(segment)
            }
        }
    }

    private fun claimOrLeave(): SegmentPlan.Segment? = synchronized(lock) {
        val segment = if (halted) null else plan.claim()
        if (segment == null) workers--
        segment
    }

    private fun leave(segment: SegmentPlan.Segment? = null) = synchronized(lock) {
        segment?.let(plan::release)
        workers--
        Unit
    }

    private fun leaveIfOthersWork(segment: SegmentPlan.Segment): Boolean = synchronized(lock) {
        if (workers <= 1) return false
        plan.release(segment)
        workers--
        true
    }

    private fun halt(outcome: DownloadOutcome) {
        synchronized(lock) { if (stop == null) stop = outcome }
        interruptAll()
    }

    private fun interruptAll() {
        // disconnect() can block on a socket close, so it must not run on the main thread.
        // toList() crashes when a worker empties the set meanwhile; toTypedArray() copies it atomically.
        val open = connections.toTypedArray()
        if (open.isNotEmpty()) Thread { open.forEach { runCatching { it.disconnect() } } }.start()
        // Interrupting a thread inside FileChannel.write would close the shared file, so only sleepers.
        threads.filter { it !== Thread.currentThread() && it.state == Thread.State.TIMED_WAITING }
            .forEach(Thread::interrupt)
    }

    /** Opens a connection for [segment]; the flag says whether the server honoured the range. */
    private fun connect(segment: SegmentPlan.Segment, out: RandomAccessFile): Pair<Response, Boolean> {
        val fresh = total < 0
        val guard = validator
        // Without proof that the file is unchanged, a partly received file cannot be continued.
        if (!fresh && guard == null && segment.pos > 0) throw ContentChanged()
        if (fresh && segment.pos > 0) throw ContentChanged()
        val end = if (segment.end == SegmentPlan.UNKNOWN_END) "" else (segment.end - 1).toString()
        var response = open("bytes=${segment.pos}-$end", guard)
        try {
            if (response.code == 416 && fresh) {
                close(response.connection)
                response = open(null, null)
            }
            when (response.code) {
                206 -> acceptPartial(response, segment, fresh, out)
                200 -> {
                    if (!fresh) {
                        if (looksLikePage(response)) throw Rejected(403, null)
                        throw ContentChanged()
                    }
                    if (looksLikePage(response)) throw Fatal(DownloadError.LINK_REJECTED)
                    begin(response, response.connection.contentLengthLong, null, out)
                }
                416 -> throw ContentChanged()
                else -> throw Rejected(response.code, HttpRules.retryAfterMs(response.header("Retry-After")))
            }
            return response to (response.code == 206)
        } catch (e: IOException) {
            close(response.connection)
            throw e
        }
    }

    private fun acceptPartial(
        response: Response,
        segment: SegmentPlan.Segment,
        fresh: Boolean,
        out: RandomAccessFile,
    ) {
        if (looksLikePage(response)) throw Fatal(DownloadError.LINK_REJECTED)
        val range = HttpRules.parseContentRange(response.header("Content-Range"))
        val served = HttpRules.strongValidator(
            response.header("ETag"),
            response.header("Last-Modified"),
            response.header("Date"),
        )
        if (fresh) {
            if (range == null || range.start != 0L) throw Fatal(DownloadError.LINK_REJECTED)
            begin(response, range.total, served, out)
            return
        }
        if (range == null || range.start != segment.pos || range.total != total) throw ContentChanged()
        val etag = response.header("ETag")
        if (etag != null && validator?.startsWith("\"") == true && etag.trim() != validator) throw ContentChanged()
    }

    private fun begin(response: Response, size: Long, guard: String?, out: RandomAccessFile) {
        if (size > 0 && !env.hasSpaceFor(file, size)) throw Fatal(DownloadError.NO_SPACE)
        try {
            out.setLength(size.coerceAtLeast(0))
        } catch (_: IOException) {
            throw Fatal(DownloadError.NO_SPACE)
        }
        synchronized(lock) {
            validator = guard
            resolvedUrl = response.url
            if (size >= 0) {
                total = size
                plan = SegmentPlan.whole(size)
            }
        }
    }

    /** An expired link often answers with a login or error page instead of the file. */
    private fun looksLikePage(response: Response): Boolean {
        val expected = request.expectedMime?.substringBefore(';')?.trim()?.lowercase()
        val actual = response.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase()
        return !expected.isNullOrEmpty() && expected !in PAGE_TYPES && actual in PAGE_TYPES
    }

    private fun transfer(response: Response, segment: SegmentPlan.Segment, out: RandomAccessFile) {
        val input = response.connection.inputStream
        val buffer = ByteArray(BUFFER_SIZE)
        while (segment.remaining > 0) {
            if (halted) throw IOException("Stopped")
            if (retireIfSurplus(segment)) throw Surplus()
            val read = input.read(buffer)
            if (read < 0) {
                if (segment.end != SegmentPlan.UNKNOWN_END) throw IOException("Connection closed early")
                synchronized(lock) {
                    plan.finishUnknown(segment)
                    total = segment.end
                }
                return
            }
            val size = plan.accept(segment, read)
            val bytes = ByteBuffer.wrap(buffer, 0, size)
            var at = segment.pos
            try {
                while (bytes.hasRemaining()) at += out.channel.write(bytes, at)
            } catch (e: ClosedByInterruptException) {
                throw e
            } catch (_: IOException) {
                throw Fatal(DownloadError.NO_SPACE)
            }
            plan.advance(segment, size)
        }
    }

    private fun open(range: String?, ifRange: String?): Response {
        var url = resolvedUrl ?: request.url
        repeat(MAX_REDIRECTS) {
            if (!env.isUrlAllowed(url)) throw Fatal(DownloadError.INSECURE)
            val connection = URL(url).openConnection() as HttpURLConnection
            connections.add(connection)
            try {
                if (halted) throw IOException("Stopped")
                connection.instanceFollowRedirects = false
                connection.connectTimeout = CONNECT_TIMEOUT_MS
                connection.readTimeout = READ_TIMEOUT_MS
                env.headersFor(url).forEach(connection::setRequestProperty)
                // Offsets must count the bytes of the file itself, not of a compressed transfer.
                connection.setRequestProperty("Accept-Encoding", "identity")
                range?.let { connection.setRequestProperty("Range", it) }
                ifRange?.let { connection.setRequestProperty("If-Range", it) }
                val response = Response(connection, url)
                env.onResponse(url, connection.headerFields)
                val location = response.header("Location")
                if (response.code !in REDIRECTS || location == null) return response
                url = URL(URL(url), location).toString()
                close(connection)
            } catch (e: IOException) {
                close(connection)
                throw e
            } catch (e: RuntimeException) {
                close(connection)
                throw IOException(e)
            }
        }
        throw Rejected(310, null)
    }

    private fun close(connection: HttpURLConnection) {
        connections.remove(connection)
        runCatching { connection.disconnect() }
    }

    companion object {
        const val MAX_FAILURES = 5
        const val MIN_PARALLEL_SIZE = 2L shl 20
        const val START_CONNECTIONS = 4
        private const val MIN_GAIN = 1.15
        private const val MAX_RESTARTS = 3
        private const val MAX_REDIRECTS = 10
        private const val BUFFER_SIZE = 64 * 1024
        private const val PROGRESS_RESETS_FAILURES = 256 * 1024L
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 20_000
        private val REDIRECTS = setOf(301, 302, 303, 307, 308)
        private val RETRYABLE = setOf(408, 425, 429, 500, 502, 503, 504)
        private val PAGE_TYPES = setOf("text/html", "application/xhtml+xml")
    }
}
