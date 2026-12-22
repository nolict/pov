package com.pov.browser.core

object PovCore {
    init {
        System.loadLibrary("pov_core")
    }

    external fun resolveAddress(input: String): String
}
