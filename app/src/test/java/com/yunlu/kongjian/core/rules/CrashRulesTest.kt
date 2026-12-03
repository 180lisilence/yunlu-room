package com.yunlu.kongjian.core.rules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashRulesTest {

    @Test
    fun `categorize crash and anr`() {
        assertEquals(CrashRules.Category.CRASH, CrashRules.categorize(3))
        assertEquals(CrashRules.Category.ANR, CrashRules.categorize(4))
    }

    @Test
    fun `unknown reason falls back to description`() {
        assertEquals(CrashRules.Category.ANR, CrashRules.categorize(0, "anr in main thread"))
        assertEquals(CrashRules.Category.CRASH, CrashRules.categorize(0, "fatal crash"))
        assertEquals(CrashRules.Category.OTHER, CrashRules.categorize(0, "restarted"))
    }

    @Test
    fun `only crash and anr surfaced`() {
        assertTrue(CrashRules.isSurfaced(3))
        assertTrue(CrashRules.isSurfaced(4))
        assertFalse(CrashRules.isSurfaced(5))
        assertFalse(CrashRules.isSurfaced(2))
    }

    @Test
    fun `trace summary keeps first line and trims`() {
        val trace = "java.lang.NullPointerException: x\n\tat com.a.A(B.kt:12)\n\tat com.c"
        assertEquals("java.lang.NullPointerException: x", CrashRules.summarizeTrace(trace))
        assertTrue(CrashRules.summarizeTrace("x".repeat(200)).endsWith("…"))
        assertEquals("", CrashRules.summarizeTrace(""))
    }
}
