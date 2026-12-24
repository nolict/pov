package com.pov.browser.download

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.IOException
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

enum class DownloadState { QUEUED, RUNNING, WAITING_NETWORK, SAVING, PAUSED, COMPLETED, FAILED }

data class DownloadRecord(
    val id: Long,
    val url: String,
    val pageUrl: String?,
    val fileName: String,
    val mimeType: String?,
    val userAgent: String?,
    /** Whose login fetches the file; null for downloads from before there were profiles. */
    val profileId: String?,
    val state: DownloadState = DownloadState.QUEUED,
    val error: DownloadError? = null,
    val checkpoint: DownloadCheckpoint? = null,
    val contentUri: String? = null,
    val downloaded: Long = 0,
    val total: Long = -1,
    /** Live values, not stored. */
    val bytesPerSecond: Long = 0,
    val activeConnections: Int = 0,
) {
    val isActive: Boolean
        get() = state == DownloadState.QUEUED || state == DownloadState.RUNNING ||
            state == DownloadState.WAITING_NETWORK || state == DownloadState.SAVING
    val fraction: Float?
        get() = if (total > 0) (downloaded.toFloat() / total).coerceIn(0f, 1f) else null
}

/** Cookies are never stored; they are read from the browser again for every request. */
class DownloadStore(context: Context) {
    private val file = AtomicFile(File(context.filesDir, "downloads.json"))
    private val prefs = context.getSharedPreferences("pov_downloads", Context.MODE_PRIVATE)

    var maxFiles: Int
        get() = prefs.getInt("max_files", 3)
        set(value) = prefs.edit().putInt("max_files", value).apply()
    var wifiOnly: Boolean
        get() = prefs.getBoolean("wifi_only", false)
        set(value) = prefs.edit().putBoolean("wifi_only", value).apply()

    fun load(): List<DownloadRecord> = try {
        val array = JSONArray(String(file.readFully(), Charsets.UTF_8))
        List(array.length()) { read(array.getJSONObject(it)) }
    } catch (_: IOException) {
        emptyList()
    } catch (_: JSONException) {
        emptyList()
    } catch (_: IllegalArgumentException) {
        emptyList()
    }

    @Synchronized
    fun save(records: List<DownloadRecord>) {
        val bytes = JSONArray(records.map(::write)).toString().toByteArray(Charsets.UTF_8)
        val out = try {
            file.startWrite()
        } catch (_: IOException) {
            return
        }
        try {
            out.write(bytes)
            file.finishWrite(out)
        } catch (_: IOException) {
            file.failWrite(out)
        }
    }

    private fun write(r: DownloadRecord) = JSONObject().apply {
        put("id", r.id)
        put("url", r.url)
        putOpt("page", r.pageUrl)
        put("name", r.fileName)
        putOpt("mime", r.mimeType)
        putOpt("agent", r.userAgent)
        putOpt("profile", r.profileId)
        put("state", r.state.name)
        putOpt("error", r.error?.name)
        putOpt("uri", r.contentUri)
        put("downloaded", r.downloaded)
        put("total", r.total)
        r.checkpoint?.let { saved ->
            put("size", saved.total)
            putOpt("validator", saved.validator)
            put("segments", JSONArray(saved.segments.map { JSONArray(listOf(it.start, it.end, it.pos)) }))
        }
    }

    private fun read(o: JSONObject): DownloadRecord {
        fun text(key: String) = if (o.has(key)) o.getString(key) else null
        val checkpoint = o.optJSONArray("segments")?.let { list ->
            DownloadCheckpoint(
                total = o.getLong("size"),
                validator = text("validator"),
                segments = List(list.length()) {
                    val s = list.getJSONArray(it)
                    SegmentState(s.getLong(0), s.getLong(1), s.getLong(2))
                },
            )
        }
        return DownloadRecord(
            id = o.getLong("id"),
            url = o.getString("url"),
            pageUrl = text("page"),
            fileName = o.getString("name"),
            mimeType = text("mime"),
            userAgent = text("agent"),
            profileId = text("profile"),
            state = DownloadState.valueOf(o.getString("state")),
            error = text("error")?.let(DownloadError::valueOf),
            checkpoint = checkpoint,
            contentUri = text("uri"),
            downloaded = o.optLong("downloaded"),
            total = o.optLong("total", -1),
        )
    }
}
