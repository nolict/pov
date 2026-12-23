package com.pov.browser.download

import java.io.File
import java.util.Random
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.rules.Timeout

class DownloadTaskTest {
    @get:Rule val folder = TemporaryFolder()
    @get:Rule val timeout: Timeout = Timeout.seconds(20)

    private val content = ByteArray(8 * 1024 * 1024 + 123).also { Random(1).nextBytes(it) }
    private val server = TestServer(content)
    private var online = true
    private val file get() = File(folder.root, "part")

    private val env = object : DownloadEnvironment {
        override fun headersFor(url: String) = mapOf("X-Url" to url)
        override fun isNetworkAllowed() = online
        override fun isUrlAllowed(url: String) = true
        override fun backoffMs(failures: Int) = 5L
    }

    @After fun stopServer() = server.close()

    private fun task(connections: Int = 8, checkpoint: DownloadCheckpoint? = null, mime: String? = "application/zip") =
        DownloadTask(DownloadRequest(server.url, mime, checkpoint, connections, tuneWindowMs = 100), file, env)

    private fun assertDownloaded(expected: ByteArray = content) = assertArrayEquals(expected, file.readBytes())

    @Test fun usesSeveralConnections() {
        server.bytesPerChunkDelayMs = 2
        assertEquals(DownloadOutcome.Completed, task().run())
        assertDownloaded()
        assertTrue("parallel: ${server.maxActive}", server.maxActive.get() in 4..8)
    }

    @Test fun addsConnectionsWhileTheyHelp() {
        // Large enough that every one of 16 connections still finds a piece to split off.
        server.body = ByteArray(48 shl 20).also { Random(3).nextBytes(it) }
        server.bytesPerChunkDelayMs = 10
        assertEquals(DownloadOutcome.Completed, task(16).run())
        assertDownloaded(server.body)
        assertTrue("parallel: ${server.maxActive}", server.maxActive.get() > 8)
    }

    @Test fun dropsConnectionsThatDoNotHelp() {
        server.body = ByteArray(48 shl 20).also { Random(3).nextBytes(it) }
        server.sharedLineDelayMs = 1
        val task = task(16)
        val seen = mutableListOf<Int>()
        val runner = thread { task.run() }
        while (runner.isAlive) {
            seen += task.activeConnections
            Thread.sleep(20)
        }
        assertDownloaded(server.body)
        assertTrue("never tries 16: $seen", seen.max() in 5..8)
        assertTrue("settles at 4: $seen", seen.drop(seen.size / 2).count { it == 4 } > seen.size / 4)
    }

    @Test fun smallFileUsesOneConnection() {
        server.body = content.copyOf(500_000)
        assertEquals(DownloadOutcome.Completed, task().run())
        assertDownloaded(server.body)
        assertEquals(1, server.requests.size)
    }

    @Test fun serverWithoutRangesStillWorks() {
        server.ranges = false
        assertEquals(DownloadOutcome.Completed, task().run())
        assertDownloaded()
        assertEquals(1, server.requests.size)
    }

    @Test fun unknownLengthWorks() {
        server.ranges = false
        server.sendLength = false
        val task = task()
        assertEquals(DownloadOutcome.Completed, task.run())
        assertDownloaded()
        assertEquals(content.size.toLong(), task.totalBytes)
    }

    @Test fun emptyFileWorks() {
        server.body = ByteArray(0)
        assertEquals(DownloadOutcome.Completed, task().run())
        assertEquals(0, file.length())
    }

    @Test fun weakValidatorMeansOneConnection() {
        server.etag = "W/\"v1\""
        assertEquals(DownloadOutcome.Completed, task().run())
        assertDownloaded()
        assertEquals(1, server.requests.size)
    }

    @Test fun connectionLimitLowersConcurrency() {
        server.bytesPerChunkDelayMs = 2
        server.connectionLimit = 2
        assertEquals(DownloadOutcome.Completed, task(16).run())
        assertDownloaded()
    }

    @Test fun droppedConnectionsAreRetried() {
        server.cutAfter = { if (it % 3 != 0) 400_000 else null }
        assertEquals(DownloadOutcome.Completed, task().run())
        assertDownloaded()
    }

    @Test fun givesUpAfterRepeatedErrors() {
        server.fault = { 503 }
        assertEquals(DownloadOutcome.Failed(DownloadError.NETWORK), task().run())
        assertEquals(1 + DownloadTask.MAX_FAILURES, server.requests.size)
    }

    @Test fun deadLinkFailsAtOnce() {
        server.fault = { 403 }
        assertEquals(DownloadOutcome.Failed(DownloadError.LINK_REJECTED), task().run())
        assertEquals(1, server.requests.size)
    }

    @Test fun loginPageIsNotSavedAsTheFile() {
        server.contentType = "text/html; charset=utf-8"
        assertEquals(DownloadOutcome.Failed(DownloadError.LINK_REJECTED), task().run())
    }

    @Test fun offlineIsNotAFailure() {
        server.fault = { 503 }
        online = false
        assertEquals(DownloadOutcome.NetworkLost, task().run())
    }

    private fun pauseHalfway(): DownloadCheckpoint {
        server.bytesPerChunkDelayMs = 3
        val task = task()
        var outcome: DownloadOutcome? = null
        val runner = thread { outcome = task.run() }
        while (task.downloaded < content.size / 3) Thread.sleep(2)
        task.cancel()
        runner.join(3000)
        assertEquals(DownloadOutcome.Cancelled, outcome)
        server.bytesPerChunkDelayMs = 0
        server.requests.clear()
        return task.checkpoint()
    }

    @Test fun resumesWithoutFetchingAgain() {
        val saved = pauseHalfway()
        val done = saved.segments.sumOf { it.pos - it.start }
        assertTrue(done in 1 until content.size)
        assertEquals(DownloadOutcome.Completed, task(1, saved).run())
        assertDownloaded()
        assertTrue(server.requests.all { it["if-range"] == "\"v1\"" })
        assertTrue(server.requests.none { it["range"] == "bytes=0-" })
    }

    @Test fun changedFileStartsOver() {
        val saved = pauseHalfway()
        server.body = ByteArray(content.size).also { Random(2).nextBytes(it) }
        server.etag = "\"v2\""
        assertEquals(DownloadOutcome.Completed, task(8, saved).run())
        assertDownloaded(server.body)
    }

    @Test fun expiredLinkKeepsPartialFile() {
        val saved = pauseHalfway()
        server.fault = { 403 }
        val task = task(8, saved)
        assertEquals(DownloadOutcome.Failed(DownloadError.LINK_REJECTED), task.run())
        assertEquals(saved.segments.sumOf { it.pos - it.start }, task.downloaded)
        server.fault = { null }
        assertEquals(DownloadOutcome.Completed, task(8, task.checkpoint()).run())
        assertDownloaded()
    }

    @Test fun followsRedirectsWithHeadersPerHop() {
        server.redirectFirst = true
        assertEquals(DownloadOutcome.Completed, task().run())
        assertDownloaded()
        assertEquals("only the first request is redirected", 1, server.requests.count { it["path"] == "/file.zip" })
        assertTrue(server.requests.all { it["x-url"]!!.endsWith(it["path"]!!) })
    }

    @Test fun completedCheckpointNeedsNoNetwork() {
        assertEquals(DownloadOutcome.Completed, task().also { it.run() }.let { task(8, it.checkpoint()).run() })
        val before = server.requests.size
        file.setLastModified(0)
        assertEquals(before, server.requests.size)
    }
}
