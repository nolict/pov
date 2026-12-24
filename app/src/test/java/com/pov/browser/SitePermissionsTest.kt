package com.pov.browser

import com.pov.browser.SitePermission.CAMERA
import com.pov.browser.SitePermission.LOCATION
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SitePermissionsTest {
    private var saved: SiteChoices = emptyMap()
    private val permissions = SitePermissions(emptyMap()) { saved = it }

    @Test
    fun remembersAChoiceForThatSiteOnly() {
        permissions.answer(1, MEET, setOf(CAMERA), PermissionAnswer.ALLOW)
        permissions.answer(1, MAPS, setOf(LOCATION), PermissionAnswer.BLOCK)
        assertEquals(mapOf(MEET to mapOf(CAMERA to true), MAPS to mapOf(LOCATION to false)), saved)
        assertEquals(true, permissions.decision(2, MEET, CAMERA))
        assertNull(permissions.decision(2, MEET, LOCATION))
        assertNull(permissions.decision(2, MAPS, CAMERA))
        permissions.set(MEET, CAMERA, null)
        assertEquals(setOf(MAPS), saved.keys)
    }

    @Test
    fun onceEndsWhenTheTabLeavesTheSite() {
        permissions.answer(1, MEET, setOf(CAMERA), PermissionAnswer.ONCE)
        assertEquals(emptyMap<String, Any>(), saved)
        permissions.onVisit(1, MEET)
        assertEquals(true, permissions.decision(1, MEET, CAMERA))
        assertNull(permissions.decision(2, MEET, CAMERA))
        permissions.onVisit(1, MAPS)
        permissions.onVisit(1, MEET)
        assertNull(permissions.decision(1, MEET, CAMERA))
    }

    @Test
    fun aPageCannotAskForever() {
        repeat(2) { permissions.answer(1, MEET, setOf(CAMERA), PermissionAnswer.DISMISS) }
        assertNull(permissions.decision(1, MEET, CAMERA))
        permissions.answer(1, MEET, setOf(CAMERA), PermissionAnswer.DISMISS)
        assertEquals(false, permissions.decision(1, MEET, CAMERA))
        permissions.set(MEET, CAMERA, true)
        assertEquals(true, permissions.decision(1, MEET, CAMERA))
    }

    @Test
    fun reportsPagesThatHoldWhatWasTakenBack() {
        permissions.answer(1, MEET, setOf(CAMERA), PermissionAnswer.ALLOW)
        permissions.answer(2, MAPS, setOf(LOCATION), PermissionAnswer.ONCE)
        permissions.markUsed(1, MEET, setOf(CAMERA))
        permissions.markUsed(2, MAPS, setOf(LOCATION))
        assertEquals(emptyList<Long>(), permissions.takeRevoked())
        permissions.set(MEET, CAMERA, false)
        assertEquals(listOf(1L), permissions.takeRevoked())
        assertEquals(emptyList<Long>(), permissions.takeRevoked())
        permissions.forget { true }
        assertEquals(listOf(2L), permissions.takeRevoked())
    }

    private companion object {
        const val MEET = "https://meet.google.com"
        const val MAPS = "https://maps.google.com"
    }
}
