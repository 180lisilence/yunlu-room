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
    fun `penalties are capped per group`() {
        // 10 dangerous perms would otherwise cost 60; capped at 30.
        val perm = PrivacyScoreRules.score(10, 0, 0)
        assertEquals(70, perm)
        // 10 trackers would cost 80; capped at 24.
        val tracker = PrivacyScoreRules.score(0, 10, 0)
        assertEquals(76, tracker)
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
}
