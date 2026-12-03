package com.yunlu.kongjian.core.rules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthRulesTest {

    @Test
    fun `perfect score when all checks pass`() {
        val items = listOf(
            HealthRules.CheckItem("idle", "闲置应用", true),
            HealthRules.CheckItem("perm", "高危权限", true, weight = 2),
        )
        assertEquals(100, HealthRules.score(items))
    }

    @Test
    fun `failed weighted checks lower score`() {
        val items = listOf(
            HealthRules.CheckItem("idle", "闲置应用", false, weight = 2),
            HealthRules.CheckItem("perm", "高危权限", false, weight = 1),
        )
        assertEquals(97, HealthRules.score(items))
    }

    @Test
    fun `score clamped to zero`() {
        val items = listOf(
            HealthRules.CheckItem("a", "a", false, weight = 60),
            HealthRules.CheckItem("b", "b", false, weight = 60),
        )
        assertEquals(0, HealthRules.score(items))
    }

    @Test
    fun `level thresholds`() {
        assertEquals(HealthRules.Level.GOOD, HealthRules.level(95))
        assertEquals(HealthRules.Level.FAIR, HealthRules.level(75))
        assertEquals(HealthRules.Level.WARN, HealthRules.level(50))
        assertEquals(HealthRules.Level.BAD, HealthRules.level(20))
    }

    @Test
    fun `large storage threshold`() {
        assertTrue(HealthRules.isLargeStorage(150L * 1024 * 1024, 100L * 1024 * 1024))
        assertFalse(HealthRules.isLargeStorage(50L * 1024 * 1024, 100L * 1024 * 1024))
        assertFalse(HealthRules.isLargeStorage(1000, 0))
    }

    @Test
    fun `outdated target sdk`() {
        assertTrue(HealthRules.isOutdatedTargetSdk(23))
        assertFalse(HealthRules.isOutdatedTargetSdk(26))
        assertFalse(HealthRules.isOutdatedTargetSdk(35))
    }
}
