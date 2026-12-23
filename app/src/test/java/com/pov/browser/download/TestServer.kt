package com.pov.browser.download

import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** A small HTTP/1.1 file server whose faults can be switched on per test. */
class TestServer(@Volatile var body: ByteArray) : AutoCloseable {
    private val socket = ServerSocket(0, 100, InetAddress.getLoopbackAddress())
    private val active = AtomicInteger()
    val maxActive = AtomicInteger()
    val requests = CopyOnWriteArrayList<Map<String, String>>()

    @Volatile var etag: String? = "\"v1\""
    @Volatile var ranges = true
    @Volatile var sendLength = true
    @Volatile var connectionLimit = Int.MAX_VALUE
    @Volatile var contentType = "application/zip"
    @Volatile var redirectFirst = false
    @Volatile var bytesPerChunkDelayMs = 0L

    /** All connections share one line that sends a chunk per this many milliseconds. */
    @Volatile var sharedLineDelayMs = 0L
    private val sharedLine = Any()

    /** Returns a status to answer with, or null to serve normally. */
    @Volatile var fault: (Int) -> Int? = { null }

    /** Cuts the connection after this many bytes, for the given request number. */
    @Volatile var cutAfter: (Int) -> Int? = { null }

    val url get() = "http://127.0.0.1:${socket.localPort}/file.zip"

    init {
        thread(isDaemon = true) {
            while (!socket.isClosed) {
                val client = try { socket.accept() } catch (_: Exception) { break }
                thread(isDaemon = true) { client.use { runCatching { serve(it) } } }
            }
        }
    }

    private fun serve(client: Socket) {
        val reader = client.getInputStream().bufferedReader(Charsets.ISO_8859_1)
        val line = reader.readLine() ?: return
        val headers = generateSequence { reader.readLine()?.takeIf(String::isNotEmpty) }
            .associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() } + ("path" to line.split(' ')[1])
        requests.add(headers)
        val number = requests.size
        val out = client.getOutputStream()
        fun head(status: String, vararg lines: String?) =
            out.write((listOf("HTTP/1.1 $status", "Connection: close") + lines.filterNotNull()).joinToString("\r\n", postfix = "\r\n\r\n").toByteArray())

        if (redirectFirst && headers["path"] == "/file.zip") {
            head("302 Found", "Location: /real.zip", "Content-Length: 0")
            return
        }
        val count = active.incrementAndGet()
        try {
            maxActive.accumulateAndGet(count, ::maxOf)
            val status = fault(number) ?: if (count > connectionLimit) 503 else null
            if (status != null) {
                head("$status Nope", "Content-Length: 0")
                return
            }
            val data = body
            val tag = etag?.let { "ETag: $it" }
            val range = headers["range"]?.takeIf { ranges && (headers["if-range"] == null || headers["if-range"] == etag) }
            val (from, to) = if (range != null) {
                val (a, b) = range.removePrefix("bytes=").split('-')
                a.toInt() to (b.toIntOrNull()?.plus(1) ?: data.size)
            } else 0 to data.size
            if (range != null) {
                if (from >= data.size) return head("416 Range", "Content-Length: 0")
                head("206 Partial", "Content-Range: bytes $from-${to - 1}/${data.size}", "Content-Length: ${to - from}", "Content-Type: $contentType", tag)
            } else {
                head("200 OK", if (sendLength) "Content-Length: ${data.size}" else null, "Content-Type: $contentType", tag)
            }
            val limit = cutAfter(number)?.let { minOf(to, from + it) } ?: to
            var at = from
            while (at < limit) {
                val size = minOf(32 * 1024, limit - at)
                out.write(data, at, size)
                at += size
                if (sharedLineDelayMs > 0) synchronized(sharedLine) { Thread.sleep(sharedLineDelayMs) }
                if (bytesPerChunkDelayMs > 0) Thread.sleep(bytesPerChunkDelayMs)
            }
        } finally {
            active.decrementAndGet()
        }
    }

    override fun close() = socket.close()
}
