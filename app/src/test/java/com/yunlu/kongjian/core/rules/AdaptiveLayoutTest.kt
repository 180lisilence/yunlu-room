package com.yunlu.kongjian.core.rules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveLayoutTest {

    @Test
    fun `phone width stays single pane`() {
        assertFalse(AdaptiveLayoutRules.shouldUseTwoPane(360f))
        assertEquals(Breakpoint.COMPACT, AdaptiveLayoutRules.breakpoint(360f))
    }

    @Test
    fun `tablet width switches to two pane`() {
        assertTrue(AdaptiveLayoutRules.shouldUseTwoPane(600f))
        assertEquals(Breakpoint.MEDIUM, AdaptiveLayoutRules.breakpoint(600f))
        assertEquals(Breakpoint.MEDIUM, AdaptiveLayoutRules.breakpoint(700f))
    }

    @Test
    fun `large display reaches expanded`() {
        assertEquals(Breakpoint.EXPANDED, AdaptiveLayoutRules.breakpoint(840f))
        assertTrue(AdaptiveLayoutRules.shouldUseTwoPane(900f))
    }

    @Test
    fun `two pane weights sum to one`() {
        val (left, right) = AdaptiveLayoutRules.twoPaneWeights()
        assertEquals(1f, left + right, 0.0001f)
    }
}
