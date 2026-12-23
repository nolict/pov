package com.pov.browser.core

object PovCore {
    init {
        System.loadLibrary("pov_core")
    }

    external fun resolveAddress(input: String): String

    external fun nativeSetAdblockResources(resourcesJson: String): Boolean

    external fun nativeCompileAdblock(lists: String): ByteArray?

    external fun nativeLoadAdblock(cache: ByteArray): Boolean

    external fun nativeCheckNetwork(
        url: String,
        sourceUrl: String,
        requestType: String,
        method: String,
    ): Boolean

    external fun nativeCosmeticScript(url: String): String

    external fun nativeAdblockReady(): Boolean
}
