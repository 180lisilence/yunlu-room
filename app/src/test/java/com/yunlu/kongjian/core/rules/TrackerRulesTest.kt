package com.yunlu.kongjian.core.rules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrackerRulesTest {

    @Test
    fun `matches known umeng identifier`() {
        val family = TrackerRules.matchFamily("com/umeng/analytics/a.class")
        assertEquals("umeng", family?.key)
    }

    @Test
    fun `unknown identifier returns null`() {
        assertNull(TrackerRules.matchFamily("com/yourcompany/own/ui/Button"))
    }

    @Test
    fun `grouping dedupes identifiers by family`() {
        val ids = listOf(
            "com/umeng/A",
            "com/umeng/B",
            "firebase/analytics/C",
            "com/yourcompany/Own",
        )
        val grouped = TrackerRules.groupByIdentifiers(ids)
        assertEquals(2, grouped.size)
        assertEquals(2, grouped["umeng"]?.size)
        assertEquals(1, grouped["google-firebase"]?.size)
    }

    @Test
    fun `family count and privacy rating`() {
        val ids = listOf("com/umeng/A", "admob/B", "sensorsdata/C")
        assertEquals(3, TrackerRules.familyCount(ids))
        assertEquals(2, TrackerRules.privacyRating(ids))
    }

    @Test
    fun `no trackers gives top rating`() {
        assertEquals(5, TrackerRules.privacyRating(emptyList()))
        assertEquals(5, TrackerRules.privacyRating(listOf("com/own/Thing")))
    }

    @Test
    fun `rating floors at zero`() {
        val ids = TrackerRules.FAMILIES.map { it.fragments.first() }
        assertEquals(0, TrackerRules.privacyRating(ids))
    }
}
