package com.pov.browser.extensions

import androidx.annotation.StringRes
import com.pov.browser.R
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** The version of the `pov` API this browser offers; extensions for a newer one are refused. */
const val API_VERSION = 1

/** What an extension must ask for. [key] is its name in the manifest. */
enum class ExtensionPermission(val key: String, @param:StringRes val label: Int) {
    MENU("menu", R.string.extension_permission_menu),
    PANEL("panel", R.string.extension_permission_panel),
    THEME("theme", R.string.extension_permission_theme),
    STORAGE("storage", R.string.extension_permission_storage),
    CAPTURE("capture", R.string.extension_permission_capture),
    BACKGROUND("background", R.string.extension_permission_background),
    TABS("tabs", R.string.extension_permission_tabs),
    NETWORK("network", R.string.extension_permission_network),
    CLIPBOARD("clipboard", R.string.extension_permission_clipboard),
}

enum class MenuPlace(val key: String) { PAGE("page"), LINK("link"), IMAGE("image") }

data class ExtensionMenuItem(val id: String, val title: String, val places: Set<MenuPlace>, val opensPanel: Boolean)

/** [message] is for the author of the extension. */
class InvalidExtension(message: String) : Exception(message)

data class ExtensionManifest(
    val id: String,
    val name: String,
    val version: String,
    val description: String,
    val icon: String?,
    val matches: List<MatchPattern>,
    val permissions: Set<ExtensionPermission>,
    val script: String?,
    val style: String?,
    val panel: String?,
    /** A page that is opened from the list of extensions. */
    val settings: String?,
    /** Scripts, styles and pages beyond those named above. */
    val extraFiles: List<String>,
    val background: String?,
    /** Whether a page that finished loading wakes the background script. */
    val wakesOnPage: Boolean,
    val menu: List<ExtensionMenuItem>,
    val theme: ExtensionTheme?,
) {
    val files: List<String> get() = (listOfNotNull(icon, script, style, panel, settings, background) + extraFiles).distinct()
    val everySite: Boolean get() = matches.any { it.everySite }

    fun matches(url: String?): Boolean = url != null && matches.any { it.matches(url) }

    companion object {
        /** Also a host name, see [extensionOrigin]. */
        private val ID = Regex("[a-z0-9][a-z0-9-]{0,48}[a-z0-9]")
        private val VERSION = Regex("""\d{1,6}(\.\d{1,6}){0,3}""")

        /** Release files have no folders. */
        private val FILE = Regex("[A-Za-z0-9_-][A-Za-z0-9._-]{0,99}")

        @Throws(InvalidExtension::class)
        fun parse(text: String): ExtensionManifest {
            try {
                return read(JSONObject(text))
            } catch (e: JSONException) {
                throw InvalidExtension(e.message ?: "manifest.json is not valid")
            }
        }

        private fun read(json: JSONObject): ExtensionManifest {
            val api = json.getInt("apiVersion")
            check(api in 1..API_VERSION) { "apiVersion $api is not supported" }
            val id = json.getString("id")
            check(ID.matches(id)) { "id may have 2 to 50 of a-z, 0-9 and - inside" }
            val version = json.getString("version")
            check(VERSION.matches(version)) { "version must look like 1.0.0" }
            val permissions = json.strings("permissions").map { key ->
                ExtensionPermission.entries.firstOrNull { it.key == key } ?: throw InvalidExtension("unknown permission: $key")
            }.toSet()
            val content = json.optJSONObject("content")
            val background = json.optJSONObject("background")
            val menu = json.optJSONArray("menu").objects().map(::menuItem)
            val manifest = ExtensionManifest(
                id = id,
                name = json.getString("name").trim().take(60),
                version = version,
                description = json.optString("description").trim().take(300),
                icon = json.file("icon", ".png"),
                matches = json.strings("matches").map(MatchPattern::parse),
                permissions = permissions,
                script = content?.file("js", ".js"),
                style = content?.file("css", ".css"),
                panel = json.file("panel", ".html"),
                settings = json.file("settings", ".html"),
                extraFiles = json.strings("files").onEach { name ->
                    check(FILE.matches(name) && EXTRA_ENDINGS.any(name::endsWith)) { "files may hold ${EXTRA_ENDINGS.joinToString()} without folders: $name" }
                },
                background = background?.file("js", ".js"),
                wakesOnPage = background?.optBoolean("pageLoaded") == true,
                menu = menu,
                theme = json.optJSONObject("theme")?.let(ExtensionTheme::parse),
            )
            with(manifest) {
                check(name.isNotEmpty()) { "name is empty" }
                check(matches.size <= MAX_MATCHES) { "at most $MAX_MATCHES matches" }
                check(extraFiles.size <= MAX_FILES) { "at most $MAX_FILES files" }
                check(menu.size <= MAX_MENU_ITEMS) { "at most $MAX_MENU_ITEMS menu items" }
                check(menu.distinctBy { it.id }.size == menu.size) { "menu ids must differ" }
                check((script == null && style == null) || matches.isNotEmpty()) { "content needs matches" }
                check(menu.none { it.opensPanel } || panel != null) { "a menu item opens a panel, but there is none" }
                fun needs(used: Boolean, permission: ExtensionPermission) =
                    check(!used || permission in permissions) { "missing permission: ${permission.key}" }
                needs(menu.isNotEmpty(), ExtensionPermission.MENU)
                needs(panel != null, ExtensionPermission.PANEL)
                needs(this.background != null, ExtensionPermission.BACKGROUND)
                needs(theme != null, ExtensionPermission.THEME)
            }
            return manifest
        }

        private fun menuItem(json: JSONObject): ExtensionMenuItem {
            val places = json.strings("places").map { key ->
                MenuPlace.entries.firstOrNull { it.key == key } ?: throw InvalidExtension("unknown menu place: $key")
            }.toSet()
            val title = json.getString("title").trim().take(40)
            check(title.isNotEmpty()) { "a menu title is empty" }
            return ExtensionMenuItem(json.getString("id"), title, places.ifEmpty { setOf(MenuPlace.PAGE) }, json.optBoolean("panel"))
        }

        private fun check(valid: Boolean, message: () -> String) {
            if (!valid) throw InvalidExtension(message())
        }

        private fun JSONObject.file(key: String, ending: String): String? {
            if (!has(key)) return null
            val name = getString(key)
            check(FILE.matches(name) && name.endsWith(ending)) { "$key must be a $ending file without folders" }
            return name
        }

        private fun JSONObject.strings(key: String): List<String> {
            if (!has(key)) return emptyList()
            val array = getJSONArray(key)
            return List(array.length()) { array.getString(it) }
        }

        private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else List(length()) { getJSONObject(it) }

        private const val MAX_MATCHES = 50
        private const val MAX_MENU_ITEMS = 8
        private const val MAX_FILES = 20
        private val EXTRA_ENDINGS = listOf(".js", ".css", ".html", ".svg", ".png")
    }
}

/** Addresses such as `https://\*.example.com/docs/\*`; `*` as the host is every site. */
data class MatchPattern(val text: String, val everySite: Boolean, val originRules: Set<String>, val regex: String) {
    private val compiled = Regex(regex)

    fun matches(url: String): Boolean = compiled.matches(url.substringBefore('#'))

    companion object {
        private val FORM = Regex("""(\*|https?)://(\*|(?:\*\.)?[a-z0-9-]+(?:\.[a-z0-9-]+)*)(:\d{1,5})?(/[!-~]*)""")
        private const val HOST = "[^/?#:@]+"

        @Throws(InvalidExtension::class)
        fun parse(text: String): MatchPattern {
            val (scheme, host, port, path) = FORM.matchEntire(text)?.destructured?.takeIf { text.length <= 200 && text.count { it == '*' } <= 6 }
                ?: throw InvalidExtension("invalid match: $text")
            val every = host == "*"
            val name = host.removePrefix("*.")
            val hostRegex = when {
                every -> "$HOST(?::\\d+)?"
                host.startsWith("*.") -> "(?:$HOST\\.)?" + literal(name) + port
                else -> literal(name) + port
            }
            val schemes = if (scheme == "*") listOf("http", "https") else listOf(scheme)
            val rules = if (every) setOf("*") else buildSet {
                for (each in schemes) {
                    add("$each://$name$port")
                    if (host != name) add("$each://*.$name$port")
                }
            }
            // The same expression runs in Kotlin and in the page.
            val regex = "^" + (if (scheme == "*") "https?" else scheme) + "://" + hostRegex + path.split('*').joinToString(".*", transform = ::literal) + "$"
            return MatchPattern(text, every, rules, regex)
        }

        private fun literal(text: String): String = text.replace(Regex("""[\\^$.|?*+()\[\]{}]""")) { "\\" + it.value }
    }
}
