package com.yunlu.kongjian.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupCompareTest {

    private fun entry(pkg: String, code: Long) = BackupEntry(
        packageName = pkg,
        label = pkg,
        versionName = "1.0",
        versionCode = code,
        installer = null,
        isSystemApp = false,
        targetSdk = 33,
    )

    @Test
    fun `installed with same version is matched`() {
        val diff = compareBackup(listOf(entry("com.a", 100)), mapOf("com.a" to 100L))
        assertEquals(BackupMatch.INSTALLED, diff.first().match)
        assertTrue(diff.suggestedInstall().isEmpty())
    }

    @Test
    fun `installed older version is outdated and suggested`() {
        val diff = compareBackup(listOf(entry("com.a", 120)), mapOf("com.a" to 100L))
        assertEquals(BackupMatch.OUTDATED, diff.first().match)
        assertEquals(1, diff.suggestedInstall().size)
    }

    @Test
    fun `missing package is suggested for install`() {
        val diff = compareBackup(listOf(entry("com.a", 100)), emptyMap())
        assertEquals(BackupMatch.MISSING, diff.first().match)
        assertEquals(1, diff.suggestedInstall().size)
    }

    @Test
    fun `installed newer version is newer and not suggested`() {
        val diff = compareBackup(listOf(entry("com.a", 100)), mapOf("com.a" to 150L))
        assertEquals(BackupMatch.NEWER, diff.first().match)
        assertTrue(diff.suggestedInstall().isEmpty())
    }

    @Test
    fun `suggested install aggregates missing and outdated`() {
        val backup = listOf(entry("com.a", 100), entry("com.b", 120), entry("com.c", 100))
        val installed = mapOf("com.b" to 100L, "com.c" to 100L)
        val diff = compareBackup(backup, installed)
        val suggested = diff.suggestedInstall().map { it.entry.packageName }
        assertEquals(setOf("com.a", "com.b"), suggested.toSet())
    }
}
