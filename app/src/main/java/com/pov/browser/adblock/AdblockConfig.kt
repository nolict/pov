package com.pov.browser.adblock

import java.net.URI
import java.util.Locale

data class BuiltinListSpec(
    val id: String,
    val title: String,
    val url: String,
    val asset: String,
    val defaultEnabled: Boolean,
    val source: String,
)

data class CustomListConfig(
    val id: String,
    val title: String,
    val url: String,
    val enabled: Boolean = true,
)

/** Persisted selection of built-in and custom filter lists. */
data class AdblockListConfig(
    val builtinOverrides: Map<String, Boolean> = emptyMap(),
    val customLists: List<CustomListConfig> = emptyList(),
) {
    fun isBuiltinEnabled(spec: BuiltinListSpec): Boolean =
        builtinOverrides[spec.id] ?: spec.defaultEnabled

    fun withBuiltinEnabled(spec: BuiltinListSpec, enabled: Boolean): AdblockListConfig =
        copy(builtinOverrides = builtinOverrides + (spec.id to enabled))

    fun withCustomEnabled(id: String, enabled: Boolean): AdblockListConfig =
        copy(
            customLists = customLists.map {
                if (it.id == id) it.copy(enabled = enabled) else it
            },
        )

    fun withCustomAdded(list: CustomListConfig): AdblockListConfig =
        copy(customLists = customLists + list)

    fun withCustomRemoved(id: String): AdblockListConfig =
        copy(customLists = customLists.filterNot { it.id == id })

    fun enabledBuiltinIds(catalog: List<BuiltinListSpec>): List<String> =
        catalog.filter { isBuiltinEnabled(it) }.map { it.id }

    fun enabledCustomIds(): List<String> =
        customLists.filter { it.enabled }.map { it.id }

    fun enabledIds(catalog: List<BuiltinListSpec>): List<String> =
        enabledBuiltinIds(catalog) + enabledCustomIds()
}

enum class CustomListUrlError {
    EMPTY,
    NOT_HTTPS,
    MALFORMED,
    DUPLICATE,
}

sealed interface CustomListUrlResult {
    data class Valid(val url: String, val title: String) : CustomListUrlResult
    data class Invalid(val reason: CustomListUrlError) : CustomListUrlResult
}

object CustomListValidator {
    const val MAX_LIST_BYTES = 5 * 1024 * 1024

    fun validate(raw: String, existingUrls: Set<String>): CustomListUrlResult {
        val url = raw.trim()
        if (url.isEmpty()) return CustomListUrlResult.Invalid(CustomListUrlError.EMPTY)
        if (url.any { it.isWhitespace() || it.isISOControl() }) {
            return CustomListUrlResult.Invalid(CustomListUrlError.MALFORMED)
        }
        val uri = try {
            URI(url)
        } catch (_: Exception) {
            return CustomListUrlResult.Invalid(CustomListUrlError.MALFORMED)
        }
        if (!uri.scheme.equals("https", ignoreCase = true)) {
            return CustomListUrlResult.Invalid(CustomListUrlError.NOT_HTTPS)
        }
        val host = uri.host?.lowercase(Locale.ROOT)
        if (host.isNullOrBlank() || !uri.userInfo.isNullOrEmpty() || uri.fragment != null) {
            return CustomListUrlResult.Invalid(CustomListUrlError.MALFORMED)
        }
        if (existingUrls.any { it.trim() == url }) {
            return CustomListUrlResult.Invalid(CustomListUrlError.DUPLICATE)
        }
        val title = if (uri.port != -1 && uri.port != 443) "$host:${uri.port}" else host
        return CustomListUrlResult.Valid(url, title)
    }
}

sealed interface ListFetchOutcome {
    data class Updated(
        val text: String,
        val etag: String?,
        val lastModified: String?,
    ) : ListFetchOutcome

    data object NotModified : ListFetchOutcome

    data class Failed(val message: String) : ListFetchOutcome
}

data class AdblockUpdatePlan(
    val textsById: Map<String, String>,
    val changedIds: Set<String>,
    val metaUpdatedIds: Set<String>,
    val failedIds: Set<String>,
    val updatedCount: Int,
) {
    val hasRuleChanges: Boolean get() = changedIds.isNotEmpty()
}

object AdblockUpdatePlanner {
    fun plan(
        currentTexts: Map<String, String>,
        outcomes: Map<String, ListFetchOutcome>,
    ): AdblockUpdatePlan {
        val texts = LinkedHashMap<String, String>(currentTexts.size)
        val changed = LinkedHashSet<String>()
        val metaUpdated = LinkedHashSet<String>()
        val failed = LinkedHashSet<String>()
        var updatedCount = 0
        for ((id, current) in currentTexts) {
            when (val outcome = outcomes[id]) {
                is ListFetchOutcome.Updated -> {
                    updatedCount++
                    metaUpdated += id
                    if (outcome.text != current) {
                        texts[id] = outcome.text
                        changed += id
                    } else {
                        texts[id] = current
                    }
                }
                ListFetchOutcome.NotModified -> {
                    texts[id] = current
                    metaUpdated += id
                }
                is ListFetchOutcome.Failed -> {
                    texts[id] = current
                    failed += id
                }
                null -> {
                    texts[id] = current
                    failed += id
                }
            }
        }
        return AdblockUpdatePlan(
            textsById = texts,
            changedIds = changed,
            metaUpdatedIds = metaUpdated,
            failedIds = failed,
            updatedCount = updatedCount,
        )
    }
}
