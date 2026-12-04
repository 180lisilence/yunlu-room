package com.yunlu.kongjian.core.rules

/**
 * Privacy scoring for a single installed app, pure JVM so it can be unit
 * tested without the Android framework.
 *
 * The score combines three already-collected local signals:
 *  - dangerous permissions the app has been granted;
 *  - known tracker / analytics SDK families identified in the APK;
 *  - sensitive background components (boot receivers / background services)
 *    that can wake the app without the user opening it.
 *
 * Result is 0..100 (higher = better privacy) plus a display level. The math
 * is deliberately transparent: each signal subtracts a fixed penalty, with
 * the total clamped to 0..100.
 */
object PrivacyScoreRules {

    /** One evaluated privacy signal, ready to render in a report row. */
    data class Signal(
        val key: String,
        val label: String,
        /** True when the signal is "clean" (no problem found). */
        val ok: Boolean,
        val detail: String = "",
        /** Penalty applied to the 100-point score when [ok] is false. */
        val penalty: Int = 0,
    )

    enum class Level { EXCELLENT, GOOD, FAIR, WARN, POOR }

    // ---- Per-signal weights (points off the 100 starting score) ----

    /** Each granted dangerous permission costs this much. */
    const val PENALTY_PER_DANGEROUS_PERM = 6

    /** Each distinct tracker family costs this much. */
    const val PENALTY_PER_TRACKER = 8

    /** Each background-sensitive component costs this much. */
    const val PENALTY_PER_BACKGROUND_COMPONENT = 4

    /** Cap on how much one signal group can subtract, so a large count cannot zero the score alone. */
    const val CAP_DANGEROUS_PERM = 30
    const val CAP_TRACKER = 24
    const val CAP_BACKGROUND_COMPONENT = 16

    /**
     * Sensitive component kinds that can launch or keep the app alive in the
     * background. Activity entries are intentionally excluded: they only run
     * when the user opens the screen.
     */
    const val COMPONENT_RECEIVER = "receiver"
    const val COMPONENT_SERVICE = "service"
    const val COMPONENT_PROVIDER = "provider"

    /** Boot / wake-related receiver actions worth flagging. */
    private val WAKE_ACTIONS = listOf(
        "boot_completed",
        "locked_boot_completed",
        "quickboot_poweron",
        "user_present",
        "screen_on",
        "time_booted",
    )

    /** Class/name keywords used by the component-name fallback heuristic. */
    private val WAKE_COMPONENT_KEYWORDS = listOf(
        "boot", "reboot", "screenon", "screenoff", "alarm", "push",
    )

    /**
     * Score from 100 after subtracting per-signal penalties, clamped to 0..100.
     *
     * @param grantedDangerousPerms count of granted dangerous permissions.
     * @param trackerFamilies distinct tracker family keys present in the APK.
     * @param backgroundComponents count of sensitive background components.
     */
    fun score(
        grantedDangerousPerms: Int,
        trackerFamilies: Int,
        backgroundComponents: Int,
    ): Int {
        val permPenalty = (grantedDangerousPerms * PENALTY_PER_DANGEROUS_PERM).coerceAtMost(CAP_DANGEROUS_PERM)
        val trackerPenalty = (trackerFamilies * PENALTY_PER_TRACKER).coerceAtMost(CAP_TRACKER)
        val bgPenalty = (backgroundComponents * PENALTY_PER_BACKGROUND_COMPONENT).coerceAtMost(CAP_BACKGROUND_COMPONENT)
        return (100 - permPenalty - trackerPenalty - bgPenalty).coerceIn(0, 100)
    }

    /** Map a 0..100 score to a display level. */
    fun level(score: Int): Level = when {
        score >= 90 -> Level.EXCELLENT
        score >= 75 -> Level.GOOD
        score >= 55 -> Level.FAIR
        score >= 35 -> Level.WARN
        else -> Level.POOR
    }

    /**
     * Whether a receiver action is a wake / boot trigger worth flagging.
     * Comparison is case-insensitive substring match against [WAKE_ACTIONS].
     */
    fun isWakeAction(action: String?): Boolean {
        if (action.isNullOrBlank()) return false
        val lower = action.lowercase()
        return WAKE_ACTIONS.any { lower.contains(it) }
    }

    /**
     * Heuristic fallback when the resolved [android.content.pm.ActivityInfo]
     * does not expose its registered filter actions: match conventional
     * boot / reboot / screen-on keywords in the receiver class or name.
     */
    fun isWakeComponentName(name: String?): Boolean {
        if (name.isNullOrBlank()) return false
        val lower = name.lowercase()
        return WAKE_COMPONENT_KEYWORDS.any { lower.contains(it) }
    }

    /**
     * Build the report rows from raw signals. Rows are always emitted so the
     * report can show both clean and flagged items.
     */
    fun evaluate(
        grantedDangerousPerms: Int,
        trackerFamilies: List<String>,
        backgroundComponents: Int,
    ): List<Signal> {
        val permOk = grantedDangerousPerms == 0
        val trackerOk = trackerFamilies.isEmpty()
        val bgOk = backgroundComponents == 0
        return listOf(
            Signal(
                key = "dangerous_perm",
                label = "危险权限",
                ok = permOk,
                detail = if (permOk) "未申请危险权限" else "已授予 $grantedDangerousPerms 项危险权限",
                penalty = if (!permOk) {
                    (grantedDangerousPerms * PENALTY_PER_DANGEROUS_PERM).coerceAtMost(CAP_DANGEROUS_PERM)
                } else 0,
            ),
            Signal(
                key = "tracker",
                label = "追踪 / 统计 SDK",
                ok = trackerOk,
                detail = if (trackerOk) "未识别到常见追踪 SDK" else "识别到 ${trackerFamilies.size} 类追踪 SDK",
                penalty = if (!trackerOk) {
                    (trackerFamilies.size * PENALTY_PER_TRACKER).coerceAtMost(CAP_TRACKER)
                } else 0,
            ),
            Signal(
                key = "background",
                label = "后台唤醒组件",
                ok = bgOk,
                detail = if (bgOk) "无可被后台唤醒的组件" else "$backgroundComponents 个后台接收器 / 服务",
                penalty = if (!bgOk) {
                    (backgroundComponents * PENALTY_PER_BACKGROUND_COMPONENT).coerceAtMost(CAP_BACKGROUND_COMPONENT)
                } else 0,
            ),
        )
    }
}
