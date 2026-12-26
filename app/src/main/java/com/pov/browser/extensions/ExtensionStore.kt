package com.pov.browser.extensions

import android.content.Context
import java.io.File
import java.io.IOException
import org.json.JSONObject

/** [latest] is the version of the newest release when that is newer than the installed one. */
data class InstalledExtension(val manifest: ExtensionManifest, val repo: String, val enabled: Boolean, val latest: String?) {
    val id: String get() = manifest.id
}

/**
 * The extensions of one profile on disk: `<id>/package/` is what was downloaded, beside it are the state and
 * the data of the extension, which an update keeps.
 */
class ExtensionStore(private val root: File) {
    fun load(): List<InstalledExtension> = root.listFiles().orEmpty().filter { it.isDirectory }.sortedBy { it.name }.mapNotNull { folder ->
        recover(folder)
        runCatching {
            val state = JSONObject(File(folder, STATE).readText())
            val manifest = ExtensionManifest.parse(File(folder, "$PACKAGE/${ExtensionSource.MANIFEST_FILE}").readText())
            if (manifest.id != folder.name) return@mapNotNull null
            InstalledExtension(
                manifest = manifest,
                repo = state.getString("repo"),
                enabled = state.getBoolean("enabled"),
                latest = state.optString("latest").takeIf { it.isNotEmpty() && isNewer(it, manifest.version) },
            )
        }.getOrNull()
    }

    /** The state goes last: without it the extension does not exist. */
    @Throws(IOException::class)
    fun install(extension: ExtensionPackage, enabled: Boolean): InstalledExtension {
        val folder = File(root, extension.manifest.id)
        val fresh = File(folder, PACKAGE_NEW)
        fresh.deleteRecursively()
        if (!fresh.mkdirs()) throw IOException("Cannot create ${fresh.name}")
        for ((name, bytes) in extension.files) File(fresh, name).writeBytes(bytes)
        File(fresh, ExtensionSource.MANIFEST_FILE).writeText(extension.manifestText)
        val current = File(folder, PACKAGE)
        current.deleteRecursively()
        if (!fresh.renameTo(current)) throw IOException("Cannot replace ${current.name}")
        return InstalledExtension(extension.manifest, extension.repo, enabled, latest = null).also(::save)
    }

    /** An update that stopped between deleting the old package and naming the new one is complete. */
    private fun recover(folder: File) {
        val fresh = File(folder, PACKAGE_NEW)
        val current = File(folder, PACKAGE)
        if (fresh.exists() && !current.exists()) fresh.renameTo(current) else fresh.deleteRecursively()
    }

    fun save(extension: InstalledExtension) = write(
        File(File(root, extension.id), STATE),
        JSONObject().put("repo", extension.repo).put("enabled", extension.enabled).putOpt("latest", extension.latest),
    )

    fun remove(id: String) {
        File(root, id).deleteRecursively()
    }

    fun read(id: String, file: String): String = File(root, "$id/$PACKAGE/$file").readText()

    fun readBytes(id: String, file: String): ByteArray = File(root, "$id/$PACKAGE/$file").readBytes()

    fun data(id: String): JSONObject = json(File(root, "$id/data.json"))

    fun saveData(id: String, data: JSONObject) = write(File(root, "$id/data.json"), data)

    fun timers(id: String): JSONObject = json(File(root, "$id/timers.json"))

    fun saveTimers(id: String, timers: JSONObject) = write(File(root, "$id/timers.json"), timers)

    /** What is not about one extension: the theme in use and the time of the last look for updates. */
    var settings: JSONObject
        get() = json(File(root, "settings.json"))
        set(value) {
            root.mkdirs()
            write(File(root, "settings.json"), value)
        }

    private fun json(file: File): JSONObject = runCatching { JSONObject(file.readText()) }.getOrDefault(JSONObject())

    private fun write(target: File, json: JSONObject) {
        // Removed meanwhile; its data must not come back.
        if (target.parentFile?.isDirectory != true) return
        // Renaming replaces the old file at once, so a crash leaves one of the two whole.
        val fresh = File(target.path + ".new")
        fresh.writeText(json.toString())
        if (!fresh.renameTo(target)) throw IOException("Cannot replace ${target.name}")
    }

    companion object {
        private const val PACKAGE = "package"
        private const val PACKAGE_NEW = "package.new"
        private const val STATE = "state.json"

        fun folder(context: Context, profileId: String) = File(File(context.filesDir, "extensions"), profileId)
    }
}
