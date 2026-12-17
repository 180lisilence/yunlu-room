package com.yunlu.kongjian.core.rules

import com.yunlu.kongjian.core.model.AppInfo

/**
 * 归档冷存储建议：长期未启动的应用建议归档释放空间，把存储清理从
 * “事后打扫”推到“事前预防”。纯规则，可脱离设备测。
 */
object ArchiveSuggestRules {

    /** 连续 90 天未进前台视为可建议归档。 */
    const val ARCHIVE_IDLE_THRESHOLD_MS = 90L * 24 * 60 * 60 * 1000

    /**
     * 是否建议归档。无使用数据、近期用过的应用不归档；
     * 记录缺失（[AppInfo.usage] 为 null 或 hasData 为 false）一律不建议。
     */
    fun shouldSuggestArchive(app: AppInfo, now: Long = System.currentTimeMillis()): Boolean {
        val usage = app.usage ?: return false
        if (!usage.hasData) return false
        return usage.lastUsedTime == 0L || now - usage.lastUsedTime > ARCHIVE_IDLE_THRESHOLD_MS
    }
}
