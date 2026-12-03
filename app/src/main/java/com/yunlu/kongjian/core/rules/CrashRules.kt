package com.yunlu.kongjian.core.rules

/**
 * V3 B12: process exit reason classification, pure JVM.
 *
 * Android's `getHistoricalProcessExitReasons` returns a reason int plus an
 * optional description; this object maps the int to a stable category and a
 * readable Chinese label, and decides whether the record counts as a crash /
 * ANR worth surfacing.
 */
object CrashRules {

    enum class Category(val label: String) {
        NOT_ANALYZED("未分析"),
        CRASH("崩溃"),
        ANR("无响应"),
        SIGNAL_KILL("信号终止"),
        SYSTEM_KILL("系统回收"),
        EXIT("正常退出"),
        OTHER("其他"),
    }

    // Mirrors android.app.ApplicationExitInfo reason constants where available.
    private const val REASON_UNKNOWN = 0
    private const val REASON_SIGNAL = 1
    private const val REASON_EXIT = 2
    private const val REASON_CRASH = 3
    private const val REASON_ANR = 4
    private const val REASON_LOW_MEMORY = 5
    private const val REASON_SIGNALED = 6

    /** Map a platform reason code to a category. Unknown codes fall back to OTHER. */
    fun categorize(reason: Int, description: String = ""): Category = when (reason) {
        REASON_CRASH -> Category.CRASH
        REASON_ANR -> Category.ANR
        REASON_SIGNAL, REASON_SIGNALED -> Category.SIGNAL_KILL
        REASON_LOW_MEMORY -> Category.SYSTEM_KILL
        REASON_EXIT -> Category.EXIT
        REASON_UNKNOWN -> {
            // Description heuristics when the reason code is unavailable.
            when {
                description.contains("ANR", ignoreCase = true) -> Category.ANR
                description.contains("crash", ignoreCase = true) -> Category.CRASH
                else -> Category.OTHER
            }
        }
        else -> Category.OTHER
    }

    /** True when the record is a crash or ANR (worth listing in the health view). */
    fun isSurfaced(reason: Int, description: String = ""): Boolean {
        val category = categorize(reason, description)
        return category == Category.CRASH || category == Category.ANR
    }

    /** Compact a long stack trace to its first meaningful frame line. */
    fun summarizeTrace(trace: String, maxLength: Int = 120): String {
        if (trace.isBlank()) return ""
        val firstLine = trace.lineSequence()
            .firstOrNull { it.isNotBlank() }
            ?: return ""
        return if (firstLine.length > maxLength) firstLine.take(maxLength - 1) + "…" else firstLine
    }
}
