package com.yunlu.kongjian.core.permission

/**
 * Single source of truth for what the current install can do, independent of
 * where the check runs. Previously each screen decided on its own whether usage
 * stats / all-files access / Shizuku were available; this enum lists every
 * capability the UI may gate on, so a new screen asks one question instead of
 * re-deriving the rule.
 */
enum class Capability {
    /** Can read per-app usage stats (last used, duration, launch count). */
    USAGE_STATS,

    /** Holds "all files access" so public storage scans can run. */
    ALL_FILES_ACCESS,

    /** Shizuku service bound and authorized; enables shell-level operations. */
    SHIZUKU,

    /** Root shell available (not implemented; reserved for the root tier). */
    ROOT,

    /** Can request / trigger package installs through the system installer. */
    INSTALL_PACKAGES,

    /** Can read the full installed package list without visibility filters. */
    QUERY_ALL_PACKAGES,
}

/**
 * Which tier a capability belongs to. The UI shows unlock state per tier:
 * [BASIC] needs nothing, [PERMISSION] a normal/special permission,
 * [PRIVILEGED] Shizuku or Root.
 */
enum class CapabilityTier { BASIC, PERMISSION, PRIVILEGED }

object CapabilityTiers {
    fun tier(capability: Capability): CapabilityTier = when (capability) {
        Capability.USAGE_STATS,
        Capability.ALL_FILES_ACCESS,
        Capability.INSTALL_PACKAGES,
        Capability.QUERY_ALL_PACKAGES,
        -> CapabilityTier.PERMISSION

        Capability.SHIZUKU,
        Capability.ROOT,
        -> CapabilityTier.PRIVILEGED
    }
}
