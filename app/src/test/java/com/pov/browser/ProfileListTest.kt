package com.pov.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileListTest {
    private val one = ProfileList(listOf(BrowserProfile("p1", "Utama", 0)), "p1", 2)
    private val three = one.add("Kerja", 1).add("Main", 2)

    @Test
    fun idsAreNeverUsedAgain() {
        val again = three.remove("p3").add("Baru", 3)
        assertEquals(listOf("p1", "p2", "p4"), again.profiles.map { it.id })
    }

    @Test
    fun namesAreUniqueIgnoringCaseAndSpaces() {
        assertFalse(three.isNameFree(" kerja "))
        assertTrue(three.isNameFree("KERJA", exceptId = "p2"))
        assertTrue(three.isNameFree("Belanja"))
    }

    @Test
    fun newProfileGetsAnUnusedColorUntilAllAreTaken() {
        assertEquals(3, three.freeColor())
        val full = (3 until PROFILE_COLORS).fold(three) { list, color -> list.add("n$color", color) }
        assertEquals(0, full.freeColor())
    }

    @Test
    fun activeProfileIsReplacedBeforeItCanGo() {
        assertEquals(three, three.remove("p1"))
        assertEquals("p2", three.successorOf("p1")?.id)
        assertEquals("p2", three.activate("p3").successorOf("p3")?.id)
        assertEquals("p1", three.successorOf("p3")?.id)
        assertNull(one.successorOf("p1"))
        assertEquals(three, three.activate("gone"))
    }

    @Test
    fun initialKeepsWholeCharacters() {
        assertEquals("K", profileInitial(" kerja"))
        assertEquals("\uD83D\uDE00", profileInitial("\uD83D\uDE00 senang"))
        assertEquals("?", profileInitial(" "))
    }
}
