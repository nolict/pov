package com.pov.browser.core

object PovCore {
    init {
        System.loadLibrary("pov_core")
    }

    external fun resolveAddress(input: String): String

    external fun nativeSetAdblockResources(resourcesJson: String): Boolean

    /** [trusted] marks which lists may use `trusted-*` scriptlets. */
    external fun nativeCompileAdblock(lists: Array<String>, trusted: BooleanArray): ByteArray?

    external fun nativeLoadAdblock(cache: ByteArray): Boolean

    /**
     * [requestTypes] is a comma-separated list of candidate types. Returns null to allow,
     * an empty string to block, or a `data:` URL to serve instead.
     */
    external fun nativeCheckNetwork(
        url: String,
        sourceUrl: String,
        requestTypes: String,
        method: String,
    ): String?

    /** URL without tracking parameters, or null when unchanged. */
    external fun nativeRewriteNavigation(url: String, sourceUrl: String): String?

    external fun nativeScriptlets(url: String): String

    /** JSON for the content script; [topUrl] is empty for a top-level document. */
    external fun nativeDocumentResources(url: String, topUrl: String): String

    external fun nativeHiddenSelectors(queryJson: String): String

    external fun nativeAdblockReady(): Boolean
}
