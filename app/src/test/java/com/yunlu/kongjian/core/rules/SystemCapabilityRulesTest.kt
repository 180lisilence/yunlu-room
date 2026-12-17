package com.yunlu.kongjian.core.rules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemCapabilityRulesTest {

    // ---------------------------------------------------- permission groups

    @Test
    fun `groupOf maps known permission`() {
        assertEquals(PermissionGroup.CAMERA, PermissionGroup.groupOf("android.permission.CAMERA"))
        assertEquals(PermissionGroup.LOCATION, PermissionGroup.groupOf("android.permission.ACCESS_FINE_LOCATION"))
    }

    @Test
    fun `groupOf unknown permission returns null`() {
        assertNull(PermissionGroup.groupOf("android.permission.FAKE_PERMISSION"))
    }

    @Test
    fun `permissionGroups dedupes`() {
        val perms = listOf(
            "android.permission.CAMERA",
            "android.permission.RECORD_AUDIO",
            "android.permission.CAMERA",
        )
        assertEquals(setOf(PermissionGroup.CAMERA, PermissionGroup.MICROPHONE), perms.permissionGroups())
    }

    @Test
    fun `groupByPermission aggregates packages per group`() {
        val permsByPkg = mapOf(
            "com.a" to setOf("android.permission.CAMERA", "android.permission.RECORD_AUDIO"),
            "com.b" to setOf("android.permission.CAMERA"),
            "com.c" to setOf("android.permission.READ_CONTACTS"),
        )
        val grouped = permsByPkg.groupByPermission()
        assertEquals(setOf("com.a", "com.b"), grouped[PermissionGroup.CAMERA])
        assertEquals(setOf("com.a"), grouped[PermissionGroup.MICROPHONE])
        assertEquals(setOf("com.c"), grouped[PermissionGroup.CONTACTS])
    }

    // -------------------------------------------------------- adb pair guide

    @Test
    fun `guide exposes ordered steps`() {
        assertEquals(4, AdbPairGuide.steps.size)
        assertEquals("install", AdbPairGuide.steps.first().id)
    }

    @Test
    fun `nextHint reflects bridge state`() {
        assertEquals("Shizuku 通道已就绪", AdbPairGuide.nextHint(available = true, hasPermission = true, ready = true))
        assertTrue(AdbPairGuide.nextHint(false, false, false).contains("Shizuku"))
        assertEquals("请在 Shizuku 授权对话框中同意本应用的权限", AdbPairGuide.nextHint(true, false, false))
        assertEquals("正在连接 Shizuku…", AdbPairGuide.nextHint(true, true, false))
    }
}
