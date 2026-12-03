package com.yunlu.kongjian.core.rules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers the rules where a mistake is expensive: deleting the wrong copy, letting
 * a whitelisted path through, restoring outside the storage root, or judging a
 * build as "已是最新" when it is actually older.
 */
class CleanRulesTest {

    // ---- 白名单 ---------------------------------------------------------

    @Test
    fun `exact path matches`() {
        assertTrue(CleanRules.matchesExclude("/storage/emulated/0/DCIM/Backup", listOf("/storage/emulated/0/DCIM/Backup")))
    }

    @Test
    fun `nested path matches prefix entry`() {
        assertTrue(
            CleanRules.matchesExclude(
                "/storage/emulated/0/DCIM/Backup/2024/01.jpg",
                listOf("/storage/emulated/0/DCIM/Backup"),
            ),
        )
    }

    @Test
    fun `sibling with same name prefix does not match`() {
        assertFalse(
            CleanRules.matchesExclude(
                "/storage/emulated/0/DCIM/Backup2/a.jpg",
                listOf("/storage/emulated/0/DCIM/Backup"),
            ),
        )
    }

    @Test
    fun `empty whitelist lets everything through`() {
        assertFalse(CleanRules.matchesExclude("/storage/emulated/0/Download/a.zip", emptyList()))
        assertFalse(CleanRules.matchesExclude("", listOf("/x")))
    }

    @Test
    fun `trailing slash entry still matches`() {
        assertTrue(CleanRules.matchesExclude("/sdcard/Music/a.mp3", listOf("/sdcard/Music/")))
    }

    // ---- 重复文件保留哪份 -----------------------------------------------

    @Test
    fun `keeper is the shortest path`() {
        val paths = listOf(
            "/storage/emulated/0/DCIM/Camera/2024/IMG_0001.jpg",
            "/storage/emulated/0/DCIM/IMG_0001.jpg",
        )
        assertEquals(1, CleanRules.pickKeeperIndex(paths))
    }

    @Test
    fun `keeper tie breaks deterministically`() {
        val paths = listOf("/b/x.jpg", "/a/x.jpg")
        assertEquals(1, CleanRules.pickKeeperIndex(paths))
        // Same input, same answer — no size/page-order dependence.
        assertEquals(1, CleanRules.pickKeeperIndex(paths))
    }

    @Test
    fun `every copy except the keeper is deletable`() {
        val paths = listOf("/x/1.jpg", "/y/2.jpg", "/z/3.jpg")
        val del = CleanRules.duplicatesToDelete(paths)
        assertEquals(2, del.size)
        assertFalse(del.contains(paths[0]))
    }

    @Test
    fun `single file group deletes nothing`() {
        assertEquals(emptyList<String>(), CleanRules.duplicatesToDelete(listOf("/a/1.jpg")))
        assertEquals(emptyList<String>(), CleanRules.duplicatesToDelete(emptyList()))
        assertEquals(-1, CleanRules.pickKeeperIndex(emptyList()))
    }

    // ---- 归档识别 -------------------------------------------------------

    @Test
    fun `archive extensions are recognised case insensitively`() {
        assertTrue(CleanRules.isArchiveName("setup.APK"))
        assertTrue(CleanRules.isArchiveName("photos-backup.Zip"))
        assertTrue(CleanRules.isArchiveName("a.tar.gz"))
        assertFalse(CleanRules.isArchiveName("notes.txt"))
        assertFalse(CleanRules.isArchiveName("apk"))
        assertFalse(CleanRules.isArchiveName(""))
    }

    // ---- 回收站保留期 ---------------------------------------------------

    @Test
    fun `retention cutoff is exactly seven days`() {
        val now = 1_700_000_000_000L
        assertEquals(now - 7L * 24 * 60 * 60 * 1000, CleanRules.retentionCutoff(now))
        assertEquals(now - 3L * 24 * 60 * 60 * 1000, CleanRules.retentionCutoff(now, 3))
    }

    // ---- 路径安全 -------------------------------------------------------

    @Test
    fun `restore target must stay under the root`() {
        assertTrue(CleanRules.isUnderRoot("/storage/emulated/0/DCIM/a.jpg", "/storage/emulated/0"))
        assertFalse(CleanRules.isUnderRoot("/storage/emulated/0/../etc/a.jpg", "/sdcard"))
        assertFalse(CleanRules.isUnderRoot("/storage/emulated/0DCIM/a.jpg", "/storage/emulated/0"))
        assertFalse(CleanRules.isUnderRoot("", "/storage/emulated/0"))
    }

    @Test
    fun `parent path helper`() {
        assertEquals("/storage/emulated/0/DCIM", CleanRules.parentOf("/storage/emulated/0/DCIM/a.jpg"))
        assertNull(CleanRules.parentOf("a.jpg"))
    }

    // ---- 版本比较 -------------------------------------------------------

    @Test
    fun `version compare handles missing segments`() {
        assertEquals(1, CleanRules.compareVersion("3.0.4.001", "3.0.4"))
        assertEquals(0, CleanRules.compareVersion("3.0.4", "3.0.4.0"))
        assertEquals(-1, CleanRules.compareVersion("3.0.3.007", "3.0.4.000"))
        assertEquals(1, CleanRules.compareVersion("4.0", "3.99"))
    }

    @Test
    fun `version compare survives junk input`() {
        assertEquals(0, CleanRules.compareVersion("abc", "0"))
        assertEquals(1, CleanRules.compareVersion("3.0.4.001", ""))
    }

    // ---- 文件名清洗 -----------------------------------------------------

    @Test
    fun `unsafe file characters become underscore`() {
        assertEquals("My_App", CleanRules.safeFileName("My/App", "fallback"))
        assertEquals("a.b_c-d", CleanRules.safeFileName("a.b_c-d", "fallback"))
    }

    @Test
    fun `blank name falls back to package`() {
        assertEquals("com.example.app", CleanRules.safeFileName("", "com.example.app"))
        assertEquals("com.example.app", CleanRules.safeFileName("   ", "com.example.app"))
    }

    @Test
    fun `long label is trimmed to max length`() {
        val raw = "x".repeat(60)
        assertEquals(40, CleanRules.safeFileName(raw, "fb").length)
    }

    @Test
    fun `safe name keeps dots underscores and dashes`() {
        assertEquals("v3.0.4_001", CleanRules.safeFileName("v3.0.4_001", "fb"))
    }
}
