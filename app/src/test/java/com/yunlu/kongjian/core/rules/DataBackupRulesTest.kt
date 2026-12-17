package com.yunlu.kongjian.core.rules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DataBackupRulesTest {

    // ----------------------------------------------------- config snapshot

    @Test
    fun `valid package names pass`() {
        assertTrue(ConfigBackupRules.isValidPackage("com.example.app"))
        assertFalse(ConfigBackupRules.isValidPackage("bad;name"))
    }

    @Test
    fun `sanitize strips invalid packages and dedupes`() {
        val cleaned = ConfigBackupRules.sanitizePackages(listOf("com.a", "bad;name", "com.a", "com.b"))
        assertEquals(listOf("com.a", "com.b"), cleaned)
    }

    @Test
    fun `populated snapshot is valid`() {
        val snapshot = ConfigSnapshot(
            frozenPackages = listOf("com.a"),
            permissionPreferences = emptyMap(),
            profile = emptyMap(),
            exportedAt = 1700000000000L,
        )
        assertTrue(ConfigBackupRules.isValid(snapshot))
    }

    @Test
    fun `empty snapshot is not valid`() {
        assertFalse(ConfigBackupRules.isValid(ConfigSnapshot(emptyList(), emptyMap(), emptyMap(), 0L)))
    }

    // --------------------------------------------------------- adb backup

    @Test
    fun `restricted flag follows target sdk`() {
        assertTrue(AdbBackupRules.isRestricted(33))
        assertFalse(AdbBackupRules.isRestricted(30))
    }

    @Test
    fun `backup command includes apk and shared flags`() {
        val cmd = AdbBackupRules.backupCommand("com.a", "/sdcard/a.ab", includeApk = true)
        assertEquals(listOf("backup", "-f", "/sdcard/a.ab", "-apk", "-shared", "com.a"), cmd)
    }

    @Test
    fun `plan target notes restricted on modern sdk`() {
        val target = AdbBackupRules.planTarget("com.a", 33, includeApk = false)
        assertTrue(target.restricted)
        assertTrue(target.note.contains("SDK ≥ 31"))
    }

    @Test
    fun `plan target notes compatibility on older sdk`() {
        val target = AdbBackupRules.planTarget("com.a", 29, includeApk = true)
        assertFalse(target.restricted)
        assertTrue(target.note.contains("adb backup"))
    }
}
