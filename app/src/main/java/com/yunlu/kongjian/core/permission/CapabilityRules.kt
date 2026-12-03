package com.yunlu.kongjian.core.permission

/**
 * Pure, framework-free decisions over capability sets so the gating rules can be
 * unit tested. The Android layer collects which [Capability]s are present; this
 * object answers "can the UI show X", "what is locked", and tier summaries.
 */
object CapabilityRules {

    /** A usage-based sort / idle filter is meaningful only with usage stats. */
    fun canShowUsageUi(granted: Set<Capability>): Boolean =
        Capability.USAGE_STATS in granted

    /** Public-storage junk scan needs all-files access. */
    fun canScanPublicStorage(granted: Set<Capability>): Boolean =
        Capability.ALL_FILES_ACCESS in granted

    /** Shell-level operations (silent uninstall, batch freeze) need a privileged backend. */
    fun hasPrivilegedBackend(granted: Set<Capability>): Boolean =
        Capability.SHIZUKU in granted || Capability.ROOT in granted

    /** Capabilities in a tier that are currently missing, for the settings unlock list. */
    fun missingInTier(granted: Set<Capability>, tier: CapabilityTier): List<Capability> =
        Capability.entries.filter { CapabilityTiers.tier(it) == tier && it !in granted }

    /** True when every basic/permissions capability is present (privileged excluded). */
    fun hasAllPermissionTier(granted: Set<Capability>): Boolean =
        missingInTier(granted, CapabilityTier.PERMISSION).isEmpty()

    /**
     * Human-readable state label for a capability, used in diagnostics.
     * Kept neutral: "未解锁" / "已解锁" / "需提权".
     */
    fun stateLabel(capability: Capability, granted: Set<Capability>): String = when {
        capability in granted -> "已解锁"
        CapabilityTiers.tier(capability) == CapabilityTier.PRIVILEGED -> "需提权"
        else -> "未解锁"
    }
}
