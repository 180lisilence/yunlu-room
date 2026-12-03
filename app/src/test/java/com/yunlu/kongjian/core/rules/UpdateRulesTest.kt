package com.yunlu.kongjian.core.rules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateRulesTest {

    @Test
    fun `newer code is detected`() {
        assertTrue(UpdateRules.isNewer(31002, 31001))
        assertFalse(UpdateRules.isNewer(31001, 31001))
        assertFalse(UpdateRules.isNewer(30000, 31001))
    }

    @Test
    fun `non-positive code never newer`() {
        assertFalse(UpdateRules.isNewer(0, 31001))
        assertFalse(UpdateRules.isNewer(-5, 31001))
    }

    @Test
    fun `name fallback comparison`() {
        assertTrue(UpdateRules.isNewerByName("3.1.0.002", "3.1.0.001"))
        assertFalse(UpdateRules.isNewerByName("3.1.0.001", "3.1.0.001"))
    }

    @Test
    fun `revoked list membership`() {
        assertTrue(UpdateRules.isRevoked(listOf(31000, 31001), 31001))
        assertFalse(UpdateRules.isRevoked(listOf(31000), 31001))
    }

    @Test
    fun `rollout gate ignores critical and full rollout`() {
        assertTrue(UpdateRules.passesRollout(critical = true, rolloutPercent = 10, bucket = 99))
        assertTrue(UpdateRules.passesRollout(critical = false, rolloutPercent = 100, bucket = 99))
        assertTrue(UpdateRules.passesRollout(critical = false, rolloutPercent = 0, bucket = 99))
    }

    @Test
    fun `rollout bucket below percent passes`() {
        assertTrue(UpdateRules.passesRollout(false, 30, 12))
        assertFalse(UpdateRules.passesRollout(false, 30, 40))
    }

    @Test
    fun `offer suppressed for ignored non-revoked build`() {
        assertFalse(
            UpdateRules.shouldOffer(
                remoteCode = 31002, installedCode = 31001, ignoredCode = 31002,
                revoked = false, critical = false, rolloutPercent = 100, bucket = 0,
            ),
        )
    }

    @Test
    fun `revoked build ignores ignored flag`() {
        assertTrue(
            UpdateRules.shouldOffer(
                remoteCode = 31002, installedCode = 31001, ignoredCode = 31002,
                revoked = true, critical = true, rolloutPercent = 10, bucket = 99,
            ),
        )
    }

    @Test
    fun `bucket clamped to 0 99`() {
        assertEquals(0, UpdateRules.clampBucket(-3))
        assertEquals(99, UpdateRules.clampBucket(120))
        assertEquals(50, UpdateRules.clampBucket(50))
    }
}
