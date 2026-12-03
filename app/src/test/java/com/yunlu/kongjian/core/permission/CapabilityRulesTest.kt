package com.yunlu.kongjian.core.permission

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CapabilityRulesTest {

    @Test
    fun `usage ui needs usage stats capability`() {
        assertFalse(CapabilityRules.canShowUsageUi(emptySet()))
        assertTrue(CapabilityRules.canShowUsageUi(setOf(Capability.USAGE_STATS)))
    }

    @Test
    fun `public storage scan needs all files access`() {
        assertFalse(CapabilityRules.canScanPublicStorage(setOf(Capability.USAGE_STATS)))
        assertTrue(CapabilityRules.canScanPublicStorage(setOf(Capability.ALL_FILES_ACCESS)))
    }

    @Test
    fun `privileged backend is shizuku or root`() {
        assertFalse(CapabilityRules.hasPrivilegedBackend(emptySet()))
        assertTrue(CapabilityRules.hasPrivilegedBackend(setOf(Capability.SHIZUKU)))
        assertTrue(CapabilityRules.hasPrivilegedBackend(setOf(Capability.ROOT)))
    }

    @Test
    fun `missing in permission tier`() {
        val granted = setOf(Capability.USAGE_STATS)
        val missing = CapabilityRules.missingInTier(granted, CapabilityTier.PERMISSION)
        assertFalse(missing.contains(Capability.USAGE_STATS))
        assertTrue(missing.contains(Capability.ALL_FILES_ACCESS))
    }

    @Test
    fun `privileged tier excluded from permission summary`() {
        val granted = emptySet<Capability>()
        val missing = CapabilityRules.missingInTier(granted, CapabilityTier.PERMISSION)
        assertFalse(missing.contains(Capability.SHIZUKU))
        assertFalse(missing.contains(Capability.ROOT))
    }

    @Test
    fun `state labels`() {
        assertEquals("已解锁", CapabilityRules.stateLabel(Capability.USAGE_STATS, setOf(Capability.USAGE_STATS)))
        assertEquals("未解锁", CapabilityRules.stateLabel(Capability.USAGE_STATS, emptySet()))
        assertEquals("需提权", CapabilityRules.stateLabel(Capability.SHIZUKU, emptySet()))
    }

    @Test
    fun `tier mapping`() {
        assertEquals(CapabilityTier.PERMISSION, CapabilityTiers.tier(Capability.INSTALL_PACKAGES))
        assertEquals(CapabilityTier.PRIVILEGED, CapabilityTiers.tier(Capability.ROOT))
    }
}
