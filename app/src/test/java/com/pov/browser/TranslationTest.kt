package com.pov.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TranslationTest {
    private val english = "The history of the city is long and this is the part that you have to read with care."
    private val indonesian = "Sejarah kota ini panjang dan ada bagian yang tidak akan ditemukan di buku untuk pelajar."
    private val japanese = "\u3053\u308C\u306F\u65E5\u672C\u8A9E\u306E\u8A18\u4E8B\u3067\u3059"

    @Test
    fun offersOnlyLanguagesTheUserDoesNotKnow() {
        assertEquals("en", foreignLanguage("en-US", english, listOf("id-ID", "id")))
        assertNull(foreignLanguage("en-US", english, listOf("id-ID", "en-GB", "id")))
        assertNull(foreignLanguage("id", indonesian, listOf("in-ID")))
        assertEquals("ja", foreignLanguage(null, japanese, listOf("id", "en")))
    }

    @Test
    fun trustsTheTextOverAWrongDeclaration() {
        assertNull(foreignLanguage("en-US", indonesian, listOf("id")))
        assertEquals("id", foreignLanguage("en", indonesian, listOf("en-US")))
        assertNull(foreignLanguage("en", "$english $japanese", listOf("en-US")))
        assertEquals("ja", foreignLanguage("ja", japanese, listOf("en-US")))
    }

    @Test
    fun offersNothingForAnUnknownLanguage() {
        assertNull(foreignLanguage(null, "12345", listOf("id")))
    }
}
