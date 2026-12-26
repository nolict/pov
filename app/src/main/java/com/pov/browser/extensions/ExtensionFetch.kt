package com.pov.browser.extensions

import androidx.annotation.WorkerThread
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.Charset
import org.json.JSONObject

/** One request of an extension. It carries no cookies: the extension does not act as the signed-in user. */
@WorkerThread
internal fun extensionFetch(args: JSONObject, userAgent: String, limit: Int): JSONObject {
    val url = args.getString("url")
    require(url.startsWith("https://") || url.startsWith("http://")) { "Only http and https" }
    val connection = URL(url).openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 15_000
        // Language models think before they answer.
        connection.readTimeout = 120_000
        connection.setRequestProperty("User-Agent", userAgent)
        args.optJSONObject("headers")?.let { headers -> for (name in headers.keys()) connection.setRequestProperty(name, headers.getString(name)) }
        connection.requestMethod = args.optString("method").ifEmpty { "GET" }.uppercase()
        if (args.has("body")) {
            connection.doOutput = true
            connection.outputStream.use { it.write(args.getString("body").toByteArray()) }
        }
        val status = connection.responseCode
        val bytes = (connection.errorStream ?: if (status < 400) connection.inputStream else null)?.use { it.readAtMost(limit) } ?: ByteArray(0)
        val type = connection.contentType.orEmpty()
        return JSONObject()
            .put("ok", status in 200..299)
            .put("status", status)
            .put("url", connection.url.toString())
            .put("type", type)
            .put("text", bytes.toString(charsetOf(type)))
    } finally {
        connection.disconnect()
    }
}

internal fun charsetOf(contentType: String): Charset {
    val name = Regex("""charset\s*=\s*"?([^\s;"]+)""", RegexOption.IGNORE_CASE).find(contentType)?.groupValues?.get(1)
    return name?.let { runCatching { Charset.forName(it) }.getOrNull() } ?: Charsets.UTF_8
}

private fun InputStream.readAtMost(limit: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(16 shl 10)
    while (true) {
        val read = read(buffer)
        if (read < 0) return out.toByteArray()
        if (out.size() + read > limit) throw IOException("The answer is larger than ${limit shr 20} MB")
        out.write(buffer, 0, read)
    }
}
