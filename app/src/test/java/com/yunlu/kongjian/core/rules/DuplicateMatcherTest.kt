package com.yunlu.kongjian.core.rules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 三层重复匹配的纯逻辑校验：大小分组 → 头部哈希预筛 → 内容指纹确认。
 * 哈希由桩返回，不触碰文件系统。
 */
class DuplicateMatcherTest {

    private data class Item(val path: String, val size: Long)

    private class StubHasher(
        val heads: Map<String, String>,
        val contents: Map<String, String>,
    ) : DuplicateMatcher.DuplicateHasher {
        override fun headHash(path: String, size: Long) = heads[path]
        override fun contentHash(path: String, size: Long) = contents[path]
    }

    private fun match(items: List<Item>, heads: Map<String, String>, contents: Map<String, String>) =
        DuplicateMatcher.group(
            items = items,
            pathOf = { it.path },
            sizeOf = { it.size },
            hasher = StubHasher(heads, contents),
        )

    @Test
    fun `identical content but different size are not duplicates`() {
        val a = Item("/DCIM/a.jpg", 1000)
        val b = Item("/DCIM/b.jpg", 2000)
        val heads = mapOf(a.path to "h", b.path to "h")
        val contents = mapOf(a.path to "c", b.path to "c")
        assertTrue(match(listOf(a, b), heads, contents).isEmpty())
    }

    @Test
    fun `same size but different head hash are not duplicates`() {
        val a = Item("/DCIM/a.jpg", 1000)
        val b = Item("/DCIM/b.jpg", 1000)
        val heads = mapOf(a.path to "h1", b.path to "h2")
        val contents = mapOf(a.path to "c", b.path to "c")
        assertTrue(match(listOf(a, b), heads, contents).isEmpty())
    }

    @Test
    fun `same head but different content are not duplicates`() {
        val a = Item("/DCIM/a.jpg", 1000)
        val b = Item("/DCIM/b.jpg", 1000)
        val heads = mapOf(a.path to "h", b.path to "h")
        val contents = mapOf(a.path to "c1", b.path to "c2")
        assertTrue(match(listOf(a, b), heads, contents).isEmpty())
    }

    @Test
    fun `matching size head and content form one duplicate group`() {
        val a = Item("/DCIM/IMG.jpg", 1000)
        val b = Item("/DCIM/Camera/IMG.jpg", 1000)
        val heads = mapOf(a.path to "h", b.path to "h")
        val contents = mapOf(a.path to "c", b.path to "c")

        val groups = match(listOf(a, b), heads, contents)
        assertEquals(1, groups.size)
        // 保留最短路径，较长路径进可删列表。
        assertEquals(a.path, groups[0].keeper)
        assertEquals(listOf(b.path), groups[0].duplicates)
    }

    @Test
    fun `single file in every bucket deletes nothing`() {
        val a = Item("/DCIM/a.jpg", 1000)
        val heads = mapOf(a.path to "h")
        val contents = mapOf(a.path to "c")
        assertTrue(match(listOf(a), heads, contents).isEmpty())
    }

    @Test
    fun `three identical copies keep shortest and flag the other two`() {
        val short = Item("/Pictures/x.mp4", 5000)
        val mid = Item("/DCIM/2024/x.mp4", 5000)
        val deep = Item("/DCIM/2024/backup/x.mp4", 5000)
        val heads = listOf(short, mid, deep).associate { it.path to "h" }
        val contents = listOf(short, mid, deep).associate { it.path to "c" }

        val groups = match(listOf(short, mid, deep), heads, contents)
        assertEquals(1, groups.size)
        assertEquals(short.path, groups[0].keeper)
        assertEquals(setOf(mid.path, deep.path), groups[0].duplicates.toSet())
    }

    @Test
    fun `content read failure drops the file instead of crashing`() {
        val a = Item("/DCIM/a.jpg", 1000)
        val b = Item("/DCIM/b.jpg", 1000)
        val heads = mapOf(a.path to "h", b.path to "h")
        // b 的内容指纹读取失败（null）。
        val contents = mapOf(a.path to "c")
        assertTrue(match(listOf(a, b), heads, contents).isEmpty())
    }
}
