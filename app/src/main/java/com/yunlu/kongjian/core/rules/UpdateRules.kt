package com.yunlu.kongjian.core.rules

/**
 * Pure decisions for the update channel, detached from Android / network so
 * they can be unit tested. Mirrors the logic in `data.Updater`: whether a
 * remote build is newer, whether it is the revoked mandatory build, and the
 * staged-rollout bucket gate.
 */
object UpdateRules {

    /**
     * True when [remoteCode] is newer than the currently installed [installedCode].
     * A non-positive remote code is treated as unknown and never counts as newer.
     */
    fun isNewer(remoteCode: Int, installedCode: Int): Boolean =
        remoteCode in 1..Int.MAX_VALUE && remoteCode > installedCode

    /**
     * Fallback comparison when the channel only carries a versionName. Returns
     * true when the dotted remote version strictly exceeds the installed one.
     */
    fun isNewerByName(remoteName: String, installedName: String): Boolean =
        CleanRules.compareVersion(remoteName, installedName) > 0

    /** True when [ourCode] appears in the revoked build list. */
    fun isRevoked(revokedCodes: List<Int>, ourCode: Int): Boolean =
        ourCode in revokedCodes

    /**
     * Staged rollout gate. A mandatory build ignores the gate; a rollout outside
     * 1..99 means "everyone"; otherwise the stable per-install [bucket] must be
     * below [rolloutPercent] to see the build.
     */
    fun passesRollout(
        critical: Boolean,
        rolloutPercent: Int,
        bucket: Int,
    ): Boolean {
        if (critical) return true
        if (rolloutPercent <= 0 || rolloutPercent >= 100) return true
        return bucket < rolloutPercent
    }

    /**
     * Whether the offered build should be shown after applying the skip flag.
     * Revoked builds are mandatory and ignore the ignored code.
     */
    fun shouldOffer(
        remoteCode: Int,
        installedCode: Int,
        ignoredCode: Int,
        revoked: Boolean,
        critical: Boolean,
        rolloutPercent: Int,
        bucket: Int,
    ): Boolean {
        if (!isNewer(remoteCode, installedCode)) return false
        if (revoked) return true
        if (remoteCode > 0 && remoteCode == ignoredCode) return false
        return passesRollout(critical || revoked, rolloutPercent, bucket)
    }

    /** Stable 0..99 rollout bucket; kept here so the bucketing rule is testable. */
    fun clampBucket(raw: Int): Int = raw.coerceIn(0, 99)
}
