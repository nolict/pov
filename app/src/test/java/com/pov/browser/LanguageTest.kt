package com.pov.browser

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element

class LanguageTest {
    private fun texts(folder: String): Map<String, Element> {
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/$folder/strings.xml")).documentElement
        return (0 until root.childNodes.length).map { root.childNodes.item(it) }.filterIsInstance<Element>().associateBy { it.getAttribute("name") }
    }

    private fun items(element: Element) = element.getElementsByTagName("item").let { list -> List(list.length) { list.item(it).textContent } }

    private fun placeholders(text: String) = Regex("""%\d\$[ds]""").findAll(text).map { it.value }.toSortedSet()

    @Test
    fun everyTextExistsInBothLanguagesWithTheSamePlaceholders() {
        val english = texts("values")
        val indonesian = texts("values-in")
        assertEquals(english.keys, indonesian.keys)
        for ((name, element) in english) {
            assertEquals(name, placeholders(element.textContent), placeholders(indonesian.getValue(name).textContent))
        }
    }

    @Test
    fun listsMatchInLength() {
        for (folder in listOf("values", "values-in")) {
            val texts = texts(folder)
            assertEquals(folder, TRANSLATION_LANGUAGES.size, items(texts.getValue("translation_languages")).size)
            assertEquals(folder, 8, items(texts.getValue("profile_mascots")).size)
        }
    }
}
