package com.yunlu.kongjian.core.rules

import com.yunlu.kongjian.core.model.AppInfo
import com.yunlu.kongjian.core.model.isIdle

/**
 * 高级筛选条件：组合系统 / 空闲 / 权限 / 存储 / 追踪器多维定位异常应用，
 * 例如“找出所有请求了相机权限但近期从未使用过的应用”。
 */
data class AppFilterCriteria(
    val includeSystem: Boolean = true,
    val idleOnly: Boolean = false,
    /** 应用须持有其中任一指定权限。 */
    val requiredPermissions: Set<String> = emptySet(),
    /** 占用存储不得低于该字节数。 */
    val minStorageBytes: Long = 0L,
    /** 只看已识别出追踪 SDK 的应用。 */
    val trackerOnly: Boolean = false,
    /** 名称 / 包名模糊匹配。 */
    val nameQuery: String = "",
)

/**
 * 多维筛选纯逻辑。[permissionMap] 为 包名 -> 已授予权限集合；
 * [trackerPackages] 为已识别追踪 SDK 的包名集合。不碰框架，可脱离设备测。
 */
fun List<AppInfo>.applyManagementFilter(
    criteria: AppFilterCriteria,
    permissionMap: Map<String, Set<String>>,
    trackerPackages: Set<String>,
): List<AppInfo> {
    val q = criteria.nameQuery.trim().lowercase()
    return asSequence().filter { app ->
        if (!criteria.includeSystem && app.isSystemApp) return@filter false
        if (criteria.idleOnly && !app.usage.isIdle()) return@filter false
        if (criteria.minStorageBytes > 0L && app.storageBytes < criteria.minStorageBytes) return@filter false
        if (criteria.trackerOnly && app.packageName !in trackerPackages) return@filter false
        if (criteria.requiredPermissions.isNotEmpty()) {
            val perms = permissionMap[app.packageName].orEmpty()
            if (criteria.requiredPermissions.none { it in perms }) return@filter false
        }
        if (q.isNotEmpty()) {
            val hit = app.label.lowercase().contains(q) || app.packageName.lowercase().contains(q)
            if (!hit) return@filter false
        }
        true
    }.toList()
}
