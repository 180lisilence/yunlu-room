package com.yunlu.kongjian.core.rules

import com.yunlu.kongjian.core.model.AppInfo
import com.yunlu.kongjian.core.model.UsageInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ManagementRulesTest {

    private fun app(
        pkg: String,
        system: Boolean = false,
        storage: Long = 0L,
        usage: UsageInfo? = null,
        label: String = pkg,
    ) = AppInfo(
        packageName = pkg,
        label = label,
        icon = null,
        versionName = "1.0",
        versionCode = 1,
        isSystemApp = system,
        enabled = true,
        firstInstallTime = 0L,
        lastUpdateTime = 0L,
        apkSizeBytes = 0L,
        targetSdk = 33,
        minSdk = 21,
        storageBytes = storage,
        usage = usage,
    )

    // ---------------------------------------------------------- filter rules

    @Test
    fun `filter splits system and user apps`() {
        val apps = listOf(app("com.sys", system = true), app("com.user"))
        val user = apps.applyManagementFilter(AppFilterCriteria(includeSystem = false), emptyMap(), emptySet())
        val sys = apps.applyManagementFilter(AppFilterCriteria(includeSystem = true), emptyMap(), emptySet())
        assertEquals(listOf("com.user"), user.map { it.packageName })
        assertEquals(2, sys.size)
    }

    @Test
    fun `filter keeps only idle apps`() {
        val now = System.currentTimeMillis()
        val idle = app("com.idle", usage = UsageInfo(now - 100L * 24 * 60 * 60 * 1000, 0, 0, hasData = true))
        val recent = app("com.recent", usage = UsageInfo(now, 1000, 3, hasData = true))
        val apps = listOf(idle, recent)
        val result = apps.applyManagementFilter(AppFilterCriteria(idleOnly = true), emptyMap(), emptySet())
        assertEquals(listOf("com.idle"), result.map { it.packageName })
    }

    @Test
    fun `filter by required permission`() {
        val cam = app("com.cam")
        val noCam = app("com.nocam")
        val apps = listOf(cam, noCam)
        val permissionMap = mapOf("com.cam" to setOf("android.permission.CAMERA"))
        val result = apps.applyManagementFilter(
            AppFilterCriteria(requiredPermissions = setOf("android.permission.CAMERA")),
            permissionMap,
            emptySet(),
        )
        assertEquals(listOf("com.cam"), result.map { it.packageName })
    }

    @Test
    fun `filter by minimum storage and tracker`() {
        val bigTracker = app("com.big", storage = 800L * 1024 * 1024)
        val small = app("com.small", storage = 10L * 1024 * 1024)
        val apps = listOf(bigTracker, small)
        val result = apps.applyManagementFilter(
            AppFilterCriteria(minStorageBytes = 500L * 1024 * 1024, trackerOnly = true),
            emptyMap(),
            setOf("com.big"),
        )
        assertEquals(listOf("com.big"), result.map { it.packageName })
    }

    // ------------------------------------------------------ archive suggestion

    @Test
    fun `archive suggests long idle app`() {
        val now = System.currentTimeMillis()
        val idle = app("com.idle", usage = UsageInfo(now - 100L * 24 * 60 * 60 * 1000, 0, 0, hasData = true))
        assertTrue(ArchiveSuggestRules.shouldSuggestArchive(idle, now))
    }

    @Test
    fun `archive does not suggest recently used app`() {
        val now = System.currentTimeMillis()
        val recent = app("com.recent", usage = UsageInfo(now, 1000, 3, hasData = true))
        assertFalse(ArchiveSuggestRules.shouldSuggestArchive(recent, now))
    }

    @Test
    fun `archive does not suggest app without usage data`() {
        assertFalse(ArchiveSuggestRules.shouldSuggestArchive(app("com.nodata"), System.currentTimeMillis()))
    }

    // ------------------------------------------------------------ boot rules

    @Test
    fun `boot recognizes boot completed receiver`() {
        val receiver = BootReceiver("com.a", "com.a.BootReceiver", "android.intent.action.BOOT_COMPLETED")
        assertTrue(BootRules.isAutoStartReceiver(receiver))
    }

    @Test
    fun `boot ignores ordinary receiver`() {
        val receiver = BootReceiver("com.a", "com.a.ShareReceiver", "android.intent.action.SEND")
        assertFalse(BootRules.isAutoStartReceiver(receiver))
    }

    // ------------------------------------------------------- native lib rules

    @Test
    fun `native lib matches known tracker`() {
        assertEquals("umeng", TrackerRules.matchNativeLib("libumeng.so"))
        assertEquals("appsflyer", TrackerRules.matchNativeLib("libAppsFlyer.so"))
    }

    @Test
    fun `native lib unknown returns null`() {
        assertEquals(null, TrackerRules.matchNativeLib("libflutter.so"))
    }
}
