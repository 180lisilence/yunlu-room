package com.yunlu.kongjian.core.rules

/**
 * V3 B13: pure health-check scoring. The Android side collects raw signals;
 * this object turns them into a 0..100 score and a severity level without any
 * framework dependency, so the math can be unit tested.
 */
object HealthRules {

    /** One evaluated check item. */
    data class CheckItem(
        val key: String,
        val label: String,
        /** true when the check passed (no problem found). */
        val ok: Boolean,
        /** Human-readable detail, e.g. "12 个应用长期未使用". */
        val detail: String = "",
        /** Weight contributed to the score when this item fails. */
        val weight: Int = 1,
    )

    enum class Level { GOOD, FAIR, WARN, BAD }

    /**
     * Score from 100, subtracting each failed item's weight. Failed checks with
     * zero weight do not move the score. Result is clamped to 0..100.
     */
    fun score(items: List<CheckItem>): Int {
        val penalty = items.filterNot { it.ok }.sumOf { it.weight }
        return (100 - penalty).coerceIn(0, 100)
    }

    /** Map a 0..100 score to a display level. */
    fun level(score: Int): Level = when {
        score >= 90 -> Level.GOOD
        score >= 70 -> Level.FAIR
        score >= 40 -> Level.WARN
        else -> Level.BAD
    }

    /** Checks that can be evaluated from already-collected local signals. */
    const val WEIGHT_IDLE = 2
    const val WEIGHT_DANGEROUS_PERM = 1
    const val WEIGHT_LARGE_STORAGE = 1
    const val WEIGHT_UNKNOWN_SOURCE = 2
    const val WEIGHT_OUTDATED_TARGET_SDK = 1

    /**
     * Flag an app as over-storage when it exceeds [largeBytes]; threshold is a
     * parameter so tests can use a small value.
     */
    fun isLargeStorage(bytes: Long, largeBytes: Long): Boolean =
        largeBytes > 0 && bytes >= largeBytes

    /** An app targeting an old SDK is a compatibility / privacy risk. */
    fun isOutdatedTargetSdk(targetSdk: Int, minSafeSdk: Int = 26): Boolean =
        targetSdk in 1 until minSafeSdk
}
