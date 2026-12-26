package com.pov.browser

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.annotation.MainThread
import androidx.annotation.WorkerThread
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.webkit.Profile
import androidx.webkit.ProfileStore
import androidx.webkit.WebStorageCompat
import androidx.webkit.WebViewFeature
import com.pov.browser.extensions.ExtensionStore
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject

/** Keeps the profiles and the WebView data behind them. The WebView allows this on the main thread only. */
@MainThread
class Profiles private constructor(private val context: Context) {
    private val prefs = context.getSharedPreferences("pov_profiles", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())

    /** Old WebViews know only one profile; then there is one here too. */
    val supported by lazy { WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) }

    val shortcuts = ProfileShortcuts(context)

    var list by mutableStateOf(load())
        private set

    init {
        if (!prefs.getBoolean(KEY_LEGACY_WIPED, false)) wipeLegacyData()
        // Before any profile is used: the WebView refuses to delete one it has loaded.
        for (gone in pendingDeletes()) purge(gone, startup = true)
        // An incognito session never survives the process; drop whatever it left behind.
        // Only after a session, as this starts the whole WebView before the first frame.
        if (prefs.getBoolean(KEY_INCOGNITO_LEFT, true) && (!supported || purge(INCOGNITO_ID, startup = true))) {
            prefs.edit().putBoolean(KEY_INCOGNITO_LEFT, false).apply()
        }
        SharedImages.clear(context)
        main.post { if (supported) shortcuts.sync(list.profiles) }
    }

    fun add(name: String, color: Int): BrowserProfile {
        update(list.add(name, color))
        return list.profiles.last()
    }

    fun edit(id: String, name: String, color: Int) = update(list.edit(id, name, color))

    fun activate(id: String) = update(list.activate(id))

    /** Deletes an inactive profile and all its data. */
    fun delete(id: String) {
        val gone = list.profiles.firstOrNull { it.id == id } ?: return
        val rest = list.remove(id)
        if (rest == list) return
        prefs.edit().putStringSet(KEY_PENDING, pendingDeletes() + gone.id).apply()
        update(rest)
        // Its pages may have been closed a moment ago and still write something.
        main.postDelayed({
            purge(gone.id, startup = false)
            // Made by a WebView without profiles; the default one cannot be deleted, only emptied.
            if (gone.webName != gone.id) clearWebData(CookieManager.getInstance(), WebStorage.getInstance()) {}
        }, 1_000)
    }

    /** Must be on disk before the session leaves anything behind, or the next start would not delete it. */
    @SuppressLint("ApplySharedPref")
    fun openIncognito() {
        prefs.edit().putBoolean(KEY_INCOGNITO_LEFT, true).commit()
    }

    /** Ends the incognito session: its profile is cleared now and deleted before the next start. */
    fun closeIncognito() {
        if (!supported) return
        SharedImages.clearIncognito(context)
        prefs.edit().putStringSet(KEY_PENDING, pendingDeletes() + INCOGNITO_ID).apply()
        purge(INCOGNITO_ID, startup = false)
    }

    /** Null when the WebView has only its default profile. */
    fun webProfile(profile: BrowserProfile): Profile? =
        if (supported) ProfileStore.getInstance().getOrCreateProfile(profile.webName) else null

    private fun cookies(id: String?): CookieManager? {
        if (id == INCOGNITO_ID) {
            if (!supported) return null
            return runCatching { ProfileStore.getInstance().getProfile(INCOGNITO_ID) }
                .getOrNull()
                ?.cookieManager
        }
        val profile = list.profiles.firstOrNull { it.id == id } ?: return null
        return webProfile(profile)?.cookieManager ?: CookieManager.getInstance()
    }

    private fun update(next: ProfileList) {
        val changed = next.profiles != list.profiles
        list = next
        if (changed && supported) shortcuts.sync(next.profiles)
        val array = JSONArray()
        for (profile in next.profiles) {
            array.put(
                JSONObject()
                    .put("id", profile.id)
                    .put("name", profile.name)
                    .put("color", profile.color)
                    .put("web", profile.webName),
            )
        }
        prefs.edit()
            .putString(KEY_PROFILES, array.toString())
            .putString(KEY_ACTIVE, next.activeId)
            .putInt(KEY_NEXT, next.nextNumber)
            .apply()
    }

    private fun load(): ProfileList {
        val saved = runCatching {
            val array = JSONArray(prefs.getString(KEY_PROFILES, null) ?: "[]")
            List(array.length()) {
                val o = array.getJSONObject(it)
                BrowserProfile(o.getString("id"), o.getString("name"), o.getInt("color"), o.getString("web"))
            }
        }.getOrDefault(emptyList())
        if (saved.isEmpty()) {
            val number = prefs.getInt(KEY_NEXT, 1)
            val id = "p$number"
            val web = if (supported) id else Profile.DEFAULT_PROFILE_NAME
            return ProfileList(
                listOf(BrowserProfile(id, context.getString(R.string.profile_first_name), 0, web)),
                id,
                number + 1,
            )
        }
        val active = prefs.getString(KEY_ACTIVE, null)
        return ProfileList(
            saved,
            saved.firstOrNull { it.id == active }?.id ?: saved.first().id,
            prefs.getInt(KEY_NEXT, saved.size + 1),
        )
    }

    private fun pendingDeletes(): Set<String> = prefs.getStringSet(KEY_PENDING, null).orEmpty().toSet()

    /** Returns false when the WebView still has data of the profile. */
    private fun purge(id: String, startup: Boolean): Boolean {
        context.deleteSharedPreferences(storeName(id))
        iconDir(context, id).deleteRecursively()
        ExtensionStore.folder(context, id).deleteRecursively()
        val deleted = runCatching {
            if (supported) ProfileStore.getInstance().deleteProfile(id)
        }.isSuccess
        if (deleted) {
            prefs.edit().putStringSet(KEY_PENDING, pendingDeletes() - id).apply()
        } else if (!startup) {
            // Loaded in this process: empty it now, the next start removes the rest.
            runCatching {
                ProfileStore.getInstance().getProfile(id)?.let { clearWebData(it.cookieManager, it.webStorage) {} }
            }
        }
        return deleted
    }

    /** The data from before there were profiles is dropped, as agreed with the user. */
    private fun wipeLegacyData() {
        update(list)
        context.deleteSharedPreferences("pov_browser")
        File(context.filesDir, ICON_FOLDER).deleteRecursively()
        val done = { prefs.edit().putBoolean(KEY_LEGACY_WIPED, true).apply() }
        // Without profile support the default profile stays in use, so it must never be wiped a second time.
        if (!supported) done()
        clearWebData(CookieManager.getInstance(), WebStorage.getInstance(), done)
    }

    /** Deletes cookies, cache and site storage of [profile]. */
    fun clearWebData(profile: BrowserProfile, onDone: () -> Unit) {
        val web = webProfile(profile)
        clearWebData(web?.cookieManager ?: CookieManager.getInstance(), web?.webStorage ?: WebStorage.getInstance(), onDone)
    }

    private fun clearWebData(cookies: CookieManager, storage: WebStorage, onDone: () -> Unit) {
        cookies.removeAllCookies(null)
        cookies.flush()
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)) {
            WebStorageCompat.deleteBrowsingData(storage) { onDone() }
        } else {
            storage.deleteAllData()
            WebView(context).run {
                clearCache(true)
                destroy()
            }
            onDone()
        }
    }

    companion object {
        const val INCOGNITO_ID = "incognito"
        private const val KEY_PROFILES = "profiles"
        private const val KEY_ACTIVE = "active"
        private const val KEY_NEXT = "next"
        private const val KEY_PENDING = "pending_deletes"
        private const val KEY_INCOGNITO_LEFT = "incognito_left"
        private const val KEY_LEGACY_WIPED = "legacy_wiped"
        private const val ICON_FOLDER = "favicons"

        private var instance: Profiles? = null

        fun get(context: Context): Profiles =
            instance ?: Profiles(context.applicationContext).also { instance = it }

        fun storeName(profileId: String) = "pov_browser_$profileId"

        fun iconDir(context: Context, profileId: String) = File(File(context.filesDir, ICON_FOLDER), profileId)

        /** The cookies of a profile for a download thread; null when the profile is gone. */
        @WorkerThread
        fun cookiesFor(context: Context, profileId: String?): CookieManager? {
            val result = CompletableFuture<CookieManager?>()
            Handler(Looper.getMainLooper()).post { result.complete(runCatching { get(context).cookies(profileId) }.getOrNull()) }
            return runCatching { result.get(10, TimeUnit.SECONDS) }.getOrNull()
        }
    }
}
