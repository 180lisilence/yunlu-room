package com.yunlu.kongjian.core.rules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FreezeRulesTest {

    private val self = "com.yunlu.kongjian"

    @Test
    fun `self package is skipped as self`() {
        val identity = FreezeRules.Identity(self, isSystemApp = false, isLauncher = false)
        assertEquals(FreezeRules.SkipReason.SELF, FreezeRules.skipReason(identity, self))
    }

    @Test
    fun `launcher package is skipped`() {
        val identity = FreezeRules.Identity("com.android.launcher3", isSystemApp = true, isLauncher = true)
        assertEquals(FreezeRules.SkipReason.LAUNCHER, FreezeRules.skipReason(identity, self))
    }

    @Test
    fun `core system package is skipped`() {
        val identity = FreezeRules.Identity("com.android.systemui", isSystemApp = true, isLauncher = false)
        assertEquals(FreezeRules.SkipReason.CORE_SYSTEM, FreezeRules.skipReason(identity, self))
    }

    @Test
    fun `ordinary user app is freezable`() {
        val identity = FreezeRules.Identity("com.example.app", isSystemApp = false, isLauncher = false)
        assertNull(FreezeRules.skipReason(identity, self))
    }

    @Test
    fun `parse empty success output`() {
        val outcome = FreezeRules.parseCommandOutput("OK", exitCode = 0)
        assertTrue(outcome is FreezeRules.Outcome.Success)
    }

    @Test
    fun `parse blocked output becomes rejected with reason`() {
        val outcome = FreezeRules.parseCommandOutput(
            "Operation not allowed: disable-user com.example.app",
            exitCode = 1,
        )
        assertTrue(outcome is FreezeRules.Outcome.Rejected)
        assertEquals("系统 / ROM 拦截了对该组件的停用操作", (outcome as FreezeRules.Outcome.Rejected).reason)
    }

    @Test
    fun `plan collects success skip and rejected`() {
        val identities = listOf(
            FreezeRules.Identity("com.example.app", false, false),
            FreezeRules.Identity(self, false, false),
            FreezeRules.Identity("com.android.systemui", true, false),
        )
        val result = FreezeRules.plan(identities, self) { pkg ->
            if (pkg == "com.example.app") FreezeRules.Outcome.Success
            else FreezeRules.Outcome.Rejected("不应执行到这里")
        }
        assertEquals(listOf("com.example.app"), result.succeeded)
        assertEquals(FreezeRules.SkipReason.SELF, result.skipped[self])
        assertEquals(FreezeRules.SkipReason.CORE_SYSTEM, result.skipped["com.android.systemui"])
        assertTrue(result.rejected.isEmpty())
    }

    @Test
    fun `plan rejected outcome keeps the reason`() {
        val identities = listOf(
            FreezeRules.Identity("com.example.app", false, false),
        )
        val result = FreezeRules.plan(identities, self) {
            FreezeRules.Outcome.Rejected("系统拒绝操作")
        }
        assertTrue(result.succeeded.isEmpty())
        assertEquals("系统拒绝操作", result.rejected["com.example.app"])
    }
}
