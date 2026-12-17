package com.yunlu.kongjian.core.rules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivacyScoreRulesTest {

    @Test
    fun `clean app scores top and excellent`() {
        val score = PrivacyScoreRules.score(0, 0, 0)
        assertEquals(100, score)
        assertEquals(PrivacyScoreRules.Level.EXCELLENT, PrivacyScoreRules.level(score))
    }

    @Test
    fun `dangerous permissions subtract per-item points`() {
        val score = PrivacyScoreRules.score(2, 0, 0)
        assertEquals(88, score)
    }

    @Test
    fun `tracker families subtract per-family points`() {
        val score = PrivacyScoreRules.score(0, 2, 0)
        assertEquals(84, score)
    }

    @Test
    fun `background components subtract per-component points`() {
        val score = PrivacyScoreRules.score(0, 0, 3)
        assertEquals(88, score)
    }

    @Test
    fun `penalties scale linearly per group`() {
        // 10 dangerous perms cost 60; 10 trackers cost 80.
        val perm = PrivacyScoreRules.score(10, 0, 0)
        assertEquals(40, perm)
        val tracker = PrivacyScoreRules.score(0, 10, 0)
        assertEquals(20, tracker)
    }

    @Test
    fun `score floors at zero`() {
        val score = PrivacyScoreRules.score(20, 20, 20)
        assertEquals(0, score)
        assertEquals(PrivacyScoreRules.Level.POOR, PrivacyScoreRules.level(score))
    }

    @Test
    fun `level boundaries`() {
        assertEquals(PrivacyScoreRules.Level.GOOD, PrivacyScoreRules.level(80))
        assertEquals(PrivacyScoreRules.Level.FAIR, PrivacyScoreRules.level(60))
        assertEquals(PrivacyScoreRules.Level.WARN, PrivacyScoreRules.level(40))
    }

    @Test
    fun `wake action detection`() {
        assertTrue(PrivacyScoreRules.isWakeAction("android.intent.action.BOOT_COMPLETED"))
        assertTrue(PrivacyScoreRules.isWakeAction("LOCKED_BOOT_COMPLETED"))
        assertFalse(PrivacyScoreRules.isWakeAction("android.intent.action.VIEW"))
        assertFalse(PrivacyScoreRules.isWakeAction(null))
        assertFalse(PrivacyScoreRules.isWakeAction(""))
    }

    @Test
    fun `evaluate emits one row per signal`() {
        val rows = PrivacyScoreRules.evaluate(1, listOf("umeng"), 2)
        assertEquals(3, rows.size)
        assertFalse(rows[0].ok)
        assertFalse(rows[1].ok)
        assertFalse(rows[2].ok)
    }

    @Test
    fun `evaluate clean rows are ok`() {
        val rows = PrivacyScoreRules.evaluate(0, emptyList(), 0)
        assertTrue(rows.all { it.ok })
    }

    @Test
    fun `assess clean profile scores top`() {
        val report = PrivacyScoreRules.assess(
            PrivacyScoreRules.PrivacyInput(0, emptyList(), 0),
        )
        assertEquals(100, report.score)
        assertEquals(PrivacyScoreRules.Level.EXCELLENT, report.level)
        assertTrue(report.signals.all { it.ok })
    }

    @Test
    fun `assess high background ratio emits a reason and penalty`() {
        val report = PrivacyScoreRules.assess(
            PrivacyScoreRules.PrivacyInput(0, emptyList(), 0, backgroundRatio = 0.7),
        )
        val signal = report.signals.first { it.key == "background_ratio" }
        assertFalse(signal.ok)
        assertTrue(signal.detail.contains("后台活动占比约 70%"))
        assertEquals(PrivacyScoreRules.PENALTY_BACKGROUND_RATIO, signal.penalty)
        assertEquals(100 - PrivacyScoreRules.PENALTY_BACKGROUND_RATIO, report.score)
    }

    @Test
    fun `assess denied retry and idle active both emit reasons`() {
        val report = PrivacyScoreRules.assess(
            PrivacyScoreRules.PrivacyInput(
                grantedDangerousPerms = 0,
                trackerFamilies = emptyList(),
                backgroundComponents = 0,
                deniedThenRetried = true,
                longIdleButActive = true,
            ),
        )
        assertTrue(report.signals.any { it.key == "denied_retry" })
        assertTrue(report.signals.any { it.key == "idle_active" })
        val expected = PrivacyScoreRules.PENALTY_DENIED_RETRY +
            PrivacyScoreRules.PENALTY_IDLE_ACTIVE
        assertEquals(100 - expected, report.score)
    }

    @Test
    fun `assess mixed signals accumulate and floor at zero`() {
        val report = PrivacyScoreRules.assess(
            PrivacyScoreRules.PrivacyInput(
                grantedDangerousPerms = 20,
                trackerFamilies = listOf("umeng", "bugly"),
                backgroundComponents = 20,
                backgroundRatio = 0.9,
                deniedThenRetried = true,
                longIdleButActive = true,
            ),
        )
        assertEquals(0, report.score)
        assertEquals(PrivacyScoreRules.Level.POOR, report.level)
    }
}
