package com.pov.browser

/** One user of the browser. [webName] is the WebView profile that holds its logins, cookies, cache and site storage. */
data class BrowserProfile(
    val id: String,
    val name: String,
    val color: Int,
    val webName: String = id,
    /** Ephemeral session: nothing is persisted and its data is wiped on exit. */
    val incognito: Boolean = false,
)

/** All profiles and which one is active. Never empty; ids are never used twice. */
data class ProfileList(val profiles: List<BrowserProfile>, val activeId: String, val nextNumber: Int) {
    val active: BrowserProfile
        get() = profiles.first { it.id == activeId }

    /** The color a new profile gets unless the user picks another. */
    fun freeColor(): Int = (0 until PROFILE_COLORS).minBy { color -> profiles.count { it.color == color } }

    fun isNameFree(name: String, exceptId: String? = null): Boolean =
        profiles.none { it.id != exceptId && it.name.equals(name.trim(), ignoreCase = true) }

    fun add(name: String, color: Int): ProfileList =
        copy(profiles = profiles + BrowserProfile("p$nextNumber", name.trim(), color), nextNumber = nextNumber + 1)

    fun edit(id: String, name: String, color: Int): ProfileList =
        copy(profiles = profiles.map { if (it.id == id) it.copy(name = name.trim(), color = color) else it })

    fun activate(id: String): ProfileList = if (profiles.any { it.id == id }) copy(activeId = id) else this

    /** The profile to show when [id] goes away, or null for the last one, which has to stay. */
    fun successorOf(id: String): BrowserProfile? {
        if (id != activeId) return active
        val index = profiles.indexOfFirst { it.id == id }
        return profiles.getOrNull(index + 1) ?: profiles.getOrNull(index - 1)
    }

    /** The active profile cannot be removed; activate [successorOf] first. */
    fun remove(id: String): ProfileList = if (id == activeId) this else copy(profiles = profiles.filter { it.id != id })
}

const val PROFILE_COLORS = 8
const val PROFILE_NAME_MAX = 24
