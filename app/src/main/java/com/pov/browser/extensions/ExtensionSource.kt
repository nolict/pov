package com.pov.browser.extensions

import androidx.annotation.WorkerThread
import com.pov.browser.loadBytes
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Everything of one release. */
class ExtensionPackage(val repo: String, val manifestText: String, val manifest: ExtensionManifest, val files: Map<String, ByteArray>)

/** The repository has no release with an extension in it. */
class NoRelease : Exception()

private val REPO = Regex("""(?:https?://(?:www\.)?github\.com/)?([A-Za-z0-9][A-Za-z0-9-]{0,38})/([A-Za-z0-9._-]{1,100}?)(?:\.git)?(?:/.*)?""")

/** `owner/name` from what the user typed, which may be the address of the repository. */
internal fun repoOf(input: String): String? {
    val (owner, name) = REPO.matchEntire(input.trim())?.destructured ?: return null
    return "$owner/$name".takeUnless { name == "." || name == ".." }
}

/** Reads extensions from the newest GitHub release of a repository. */
class ExtensionSource(
    private val releaseFolder: (String) -> String = ::latestReleaseFolder,
    private val load: (String, Int) -> ByteArray? = { url, limit -> loadBytes(url, limit) { emptyMap() } },
) {
    @WorkerThread
    fun manifest(repo: String): ExtensionManifest = ExtensionManifest.parse(manifestText(releaseFolder(repo)))

    @WorkerThread
    fun download(repo: String): ExtensionPackage {
        // One folder for all files, or a release made meanwhile would mix two versions.
        val folder = releaseFolder(repo)
        val text = manifestText(folder)
        val manifest = ExtensionManifest.parse(text)
        val files = manifest.files.distinct().associateWith { name ->
            load(folder + name, MAX_FILE_BYTES) ?: throw InvalidExtension("$name is missing in the release or larger than 2 MB")
        }
        return ExtensionPackage(repo, text, manifest, files)
    }

    private fun manifestText(folder: String): String = (load(folder + MANIFEST_FILE, MAX_MANIFEST_BYTES) ?: throw NoRelease()).decodeToString()

    companion object {
        const val MANIFEST_FILE = "manifest.json"
        private const val MAX_MANIFEST_BYTES = 64 shl 10
        private const val MAX_FILE_BYTES = 2 shl 20
    }
}

/** GitHub answers with the address in the release itself; unlike its API this has no limit of 60 requests an hour. */
private fun latestReleaseFolder(repo: String): String {
    var url = "https://github.com/$repo/releases/latest/download/${ExtensionSource.MANIFEST_FILE}"
    // More than one when the repository was renamed.
    repeat(4) {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 5_000
            connection.readTimeout = 10_000
            connection.instanceFollowRedirects = false
            val code = connection.responseCode
            if (code == HttpURLConnection.HTTP_NOT_FOUND) throw NoRelease()
            val next = connection.getHeaderField("Location")
            if (code !in 300..399 || next == null) throw IOException("HTTP $code")
            url = URL(URL(url), next).toString()
            if (!url.startsWith("https://github.com/")) throw IOException("Unexpected address")
            if ("/releases/download/" in url) return url.removeSuffix(ExtensionSource.MANIFEST_FILE)
        } finally {
            connection.disconnect()
        }
    }
    throw IOException("Too many redirects")
}

/** Whether [other] is newer than [version]. */
internal fun isNewer(other: String, version: String): Boolean {
    val a = other.split('.').map { it.toIntOrNull() ?: 0 }
    val b = version.split('.').map { it.toIntOrNull() ?: 0 }
    for (index in 0 until maxOf(a.size, b.size)) {
        val difference = a.getOrElse(index) { 0 } - b.getOrElse(index) { 0 }
        if (difference != 0) return difference > 0
    }
    return false
}
