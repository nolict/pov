package com.pov.browser.adblock

import android.content.Context
import com.pov.browser.R
import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.URL
import java.util.Locale
import javax.net.ssl.HttpsURLConnection

sealed interface FetchResult {
    data class Ok(
        val text: String,
        val etag: String?,
        val lastModified: String?,
    ) : FetchResult

    data object NotModified : FetchResult

    data class Error(val message: String) : FetchResult
}

/** Small HTTPS-only fetcher for filter lists with conditional request support. */
object AdblockFetch {
    private const val MAX_REDIRECTS = 3
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 20_000

    fun fetchHttps(
        context: Context,
        url: String,
        etag: String?,
        lastModified: String?,
        maxBytes: Int,
        userAgent: String,
    ): FetchResult {
        var current = url.trim()
        var redirects = 0
        while (true) {
            if (!isHttpsUrl(current)) {
                return FetchResult.Error(context.getString(R.string.adblock_fetch_not_https))
            }
            val connection = try {
                URL(current).openConnection() as? HttpsURLConnection
                    ?: return FetchResult.Error(context.getString(R.string.adblock_fetch_no_https))
            } catch (e: Exception) {
                return FetchResult.Error(e.message ?: context.getString(R.string.adblock_fetch_invalid))
            }
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = CONNECT_TIMEOUT_MS
                connection.readTimeout = READ_TIMEOUT_MS
                connection.requestMethod = "GET"
                connection.setRequestProperty("User-Agent", userAgent)
                connection.setRequestProperty("Accept", "text/plain,*/*")
                if (!etag.isNullOrBlank()) connection.setRequestProperty("If-None-Match", etag)
                if (!lastModified.isNullOrBlank()) {
                    connection.setRequestProperty("If-Modified-Since", lastModified)
                }
                val code = connection.responseCode
                when {
                    code == HttpsURLConnection.HTTP_NOT_MODIFIED -> return FetchResult.NotModified
                    code in 300..399 -> {
                        val location = connection.getHeaderField("Location")
                            ?: return FetchResult.Error(context.getString(R.string.adblock_fetch_redirect_empty))
                        if (redirects >= MAX_REDIRECTS) {
                            return FetchResult.Error(context.getString(R.string.adblock_fetch_redirects))
                        }
                        current = try {
                            URI(current).resolve(location).toString()
                        } catch (_: Exception) {
                            return FetchResult.Error(context.getString(R.string.adblock_fetch_redirect_invalid))
                        }
                        redirects++
                    }
                    code == HttpsURLConnection.HTTP_OK -> {
                        val contentLength = connection.contentLengthLong
                        if (contentLength > maxBytes) {
                            return FetchResult.Error(context.getString(R.string.adblock_fetch_too_large))
                        }
                        val bytes = try {
                            readLimited(connection, maxBytes)
                        } catch (e: Exception) {
                            return FetchResult.Error(e.message ?: context.getString(R.string.adblock_fetch_unreadable))
                        }
                        if (bytes == null) return FetchResult.Error(context.getString(R.string.adblock_fetch_too_large))
                        if (bytes.isEmpty()) return FetchResult.Error(context.getString(R.string.adblock_fetch_empty))
                        val text = String(bytes, Charsets.UTF_8)
                        return FetchResult.Ok(
                            text = text,
                            etag = connection.getHeaderField("ETag"),
                            lastModified = connection.getHeaderField("Last-Modified"),
                        )
                    }
                    else -> return FetchResult.Error("HTTP $code")
                }
            } catch (e: Exception) {
                return FetchResult.Error(e.message ?: context.getString(R.string.adblock_fetch_failed))
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun readLimited(connection: HttpsURLConnection, maxBytes: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        connection.inputStream.use { input ->
            var total = 0
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                if (total > maxBytes) return null
                out.write(buffer, 0, count)
            }
        }
        return out.toByteArray()
    }

    private fun isHttpsUrl(url: String): Boolean {
        if (!url.startsWith("https://", ignoreCase = true)) return false
        return try {
            val uri = URI(url)
            uri.scheme?.lowercase(Locale.ROOT) == "https" &&
                !uri.host.isNullOrBlank() &&
                !url.any { it.isWhitespace() || it.isISOControl() }
        } catch (_: Exception) {
            false
        }
    }
}
