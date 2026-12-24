package com.pov.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class FileUploadTest {
    private fun types(vararg accept: String) = uploadTypes(accept.toList()) { mapOf("pdf" to "application/pdf", "jpg" to "image/jpeg")[it] }

    @Test
    fun turnsTheAcceptAttributeIntoTypes() {
        assertEquals(listOf("image/*"), types("image/*"))
        assertEquals(listOf("application/pdf", "image/jpeg"), types(".PDF, .jpg", "image/jpeg"))
    }

    @Test
    fun offersEveryFileWhenSomethingIsUnknown() {
        assertEquals(emptyList<String>(), types(""))
        assertEquals(emptyList<String>(), types("image/*", ".xyz"))
        assertEquals(emptyList<String>(), types("*/*", ".pdf"))
    }
}
