package com.pov.browser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateTest {
    @Test
    fun comparesVersionNumbersInsteadOfText() {
        assertTrue(isNewerVersion("v0.1.2", "0.1.0"))
        assertTrue(isNewerVersion("0.1.10", "0.1.9"))
        assertTrue(isNewerVersion("1.0.0", "0.99.99"))
        assertFalse(isNewerVersion("0.1.2", "0.1.2"))
        assertFalse(isNewerVersion("v0.1.2", "0.2.0"))
    }

    @Test
    fun nightlySuffixDoesNotCountAsANewerStableRelease() {
        assertFalse(isNewerVersion("0.1.2", "0.1.2-nightly.20261227"))
        assertFalse(isNewerVersion("v0.1.2", "nightly.20261228"))
    }
}
