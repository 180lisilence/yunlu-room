package com.yunlu.kongjian.core.rules

import org.junit.Assert.assertEquals
import org.junit.Test

class RescueRulesTest {

    private val now = 1_700_000_000_000L
    private val day = 24L * 60 * 60 * 1000

    private fun entry(pkg: String, code: Long, time: Long, size: Long = 1000L) =
        RescueRules.RescueEntry(pkg, code, time, size)

    @Test
    fun `newest first by time then version`() {
        val entries = listOf(
            entry("a", 1, now - 2 * day),
            entry("b", 5, now - day),
            entry("c", 9, now - day),
        )
        val sorted = RescueRules.sortNewestFirst(entries)
        // Same timestamp: higher versionCode wins the tie-break.
        assertEquals(listOf("c", "b", "a"), sorted.map { it.packageName })
    }

    @Test
    fun `expired entries older than age window`() {
        val entries = listOf(
            entry("fresh", 1, now - 10 * day),
            entry("stale", 2, now - 31 * day),
        )
        val expired = RescueRules.expired(entries, now)
        assertEquals(listOf("stale"), expired.map { it.packageName })
    }

    @Test
    fun `prune keeps newest up to entry cap`() {
        val entries = (1..25).map { entry("app$it", it.toLong(), now - it * day, 1000L) }
        val kept = RescueRules.prune(entries, now, maxEntries = 20)
        assertEquals(20, kept.size)
        // Newest (smallest age) retained.
        assertEquals("app1", kept.first().packageName)
    }

    @Test
    fun `prune stops at total byte budget`() {
        val entries = (1..5).map { entry("app$it", it.toLong(), now - it * day, 300L) }
        val kept = RescueRules.prune(entries, now, maxEntries = 20, maxTotalBytes = 1000L)
        assertEquals(3, kept.size)
    }

    @Test
    fun `evicted are those not kept`() {
        val entries = (1..3).map { entry("app$it", it.toLong(), now - it * day, 1000L) }
        val evicted = RescueRules.evicted(entries, now, maxEntries = 2)
        assertEquals(1, evicted.size)
        assertEquals("app3", evicted.first().packageName)
    }
}
