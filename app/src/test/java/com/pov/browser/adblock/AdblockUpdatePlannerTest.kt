package com.pov.browser.adblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdblockUpdatePlannerTest {
    @Test
    fun keepsLastGoodWhenFetchFailsAndAppliesChangedLists() {
        val current = mapOf("a" to "old-a", "b" to "old-b", "c" to "old-c")
        val outcomes = mapOf(
            "a" to ListFetchOutcome.Updated("new-a", "etag-a", "lm-a"),
            "b" to ListFetchOutcome.Failed("timeout"),
            "c" to ListFetchOutcome.NotModified,
        )
        val plan = AdblockUpdatePlanner.plan(current, outcomes)
        assertEquals("new-a", plan.textsById["a"])
        assertEquals("old-b", plan.textsById["b"])
        assertEquals("old-c", plan.textsById["c"])
        assertEquals(setOf("a"), plan.changedIds)
        assertEquals(setOf("a", "c"), plan.metaUpdatedIds)
        assertEquals(setOf("b"), plan.failedIds)
        assertEquals(1, plan.updatedCount)
        assertTrue(plan.hasRuleChanges)
    }

    @Test
    fun unchangedAndNotModifiedDoNotForceCompile() {
        val current = mapOf("a" to "same", "b" to "old-b")
        val outcomes = mapOf(
            "a" to ListFetchOutcome.Updated("same", "etag", null),
            "b" to ListFetchOutcome.NotModified,
        )
        val plan = AdblockUpdatePlanner.plan(current, outcomes)
        assertFalse(plan.hasRuleChanges)
        assertTrue(plan.changedIds.isEmpty())
        assertEquals(setOf("a", "b"), plan.metaUpdatedIds)
        assertTrue(plan.failedIds.isEmpty())
        assertEquals(1, plan.updatedCount)
    }

    @Test
    fun missingOutcomeCountsAsFailure() {
        val plan = AdblockUpdatePlanner.plan(mapOf("a" to "old"), emptyMap())
        assertEquals(setOf("a"), plan.failedIds)
        assertEquals("old", plan.textsById["a"])
        assertFalse(plan.hasRuleChanges)
    }
}
