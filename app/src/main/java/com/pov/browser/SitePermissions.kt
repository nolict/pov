package com.pov.browser

import android.Manifest
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class SitePermission(val key: String, @StringRes val label: Int, val android: List<String>) {
    CAMERA("camera", R.string.permission_camera, listOf(Manifest.permission.CAMERA)),
    MICROPHONE("microphone", R.string.permission_microphone, listOf(Manifest.permission.RECORD_AUDIO)),

    /** Either one is enough: Android lets the user share only a rough location. */
    LOCATION(
        "location",
        R.string.permission_location,
        listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
    ),

    /** Android has no permission for it, but the site gets to know the device. */
    PROTECTED_MEDIA("protected_media", R.string.permission_protected_media, emptyList()),
}

/** What the user allowed (true) or blocked (false), by origin; what is missing is asked. */
typealias SiteChoices = Map<String, Map<SitePermission, Boolean>>

enum class PermissionAnswer { ALLOW, ONCE, BLOCK, DISMISS }

/** A page waiting for the user, or for Android, before it may use [wanted]. */
class PermissionPrompt(
    val id: Long,
    val tabId: Long,
    val origin: String,
    val wanted: Set<SitePermission>,
    /** The WebView's own request, to recognize it when the page takes it back. */
    val source: Any,
    val answer: (Boolean) -> Unit,
) {
    /** What the user has not decided for this site; empty when only Android still has to agree. */
    var undecided: Set<SitePermission> = wanted
}

/** Remembers the choices per site, and what each tab may do until it leaves the site. */
class SitePermissions(saved: SiteChoices, private val save: (SiteChoices) -> Unit) {
    var sites by mutableStateOf(saved)
        private set

    private class Visit(val origin: String) {
        val once = mutableSetOf<SitePermission>()
        val used = mutableSetOf<SitePermission>()
        var dismissed = 0
    }

    private val visits = mutableMapOf<Long, Visit>()

    private fun visit(tabId: Long, origin: String): Visit =
        visits[tabId]?.takeIf { it.origin == origin } ?: Visit(origin).also { visits[tabId] = it }

    /** Null when the user has to be asked. */
    fun decision(tabId: Long, origin: String, permission: SitePermission): Boolean? {
        val visit = visit(tabId, origin)
        return sites[origin]?.get(permission)
            ?: true.takeIf { permission in visit.once }
            // A page must not be able to hold the browser with the same question forever.
            ?: false.takeIf { visit.dismissed >= MAX_DISMISSED }
    }

    fun answer(tabId: Long, origin: String, permissions: Set<SitePermission>, answer: PermissionAnswer) {
        val visit = visit(tabId, origin)
        when (answer) {
            PermissionAnswer.ALLOW -> permissions.forEach { set(origin, it, true) }
            PermissionAnswer.BLOCK -> permissions.forEach { set(origin, it, false) }
            PermissionAnswer.ONCE -> visit.once += permissions
            PermissionAnswer.DISMISS -> visit.dismissed++
        }
    }

    fun markUsed(tabId: Long, origin: String, permissions: Set<SitePermission>) {
        visit(tabId, origin).used += permissions
    }

    /** [allow] null means ask again. */
    fun set(origin: String, permission: SitePermission, allow: Boolean?) {
        visits.values.filter { it.origin == origin }.forEach { it.once -= permission }
        val old = sites[origin].orEmpty()
        val new = if (allow == null) old - permission else old + (permission to allow)
        update(if (new.isEmpty()) sites - origin else sites + (origin to new))
    }

    fun forget(matches: (String) -> Boolean) {
        visits.values.filter { matches(it.origin) }.forEach { it.once.clear() }
        update(sites.filterKeys { !matches(it) })
    }

    private fun update(value: SiteChoices) {
        if (value == sites) return
        sites = value
        save(value)
    }

    /** Tabs that still hold something the user has taken back; each is reported once. */
    fun takeRevoked(owned: (Long) -> Boolean = { true }): List<Long> = visits.filter { (tabId, visit) ->
        owned(tabId) && visit.used.any { it !in visit.once && sites[visit.origin]?.get(it) != true }
    }.keys.toList().onEach { visits[it]?.used?.clear() }

    /** The tab shows [origin] now, or null when it is closed. */
    fun onVisit(tabId: Long, origin: String?) {
        if (visits[tabId]?.origin != origin) visits.remove(tabId)
    }

    private companion object {
        const val MAX_DISMISSED = 3
    }
}
