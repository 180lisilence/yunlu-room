package com.yunlu.kongjian.core.rules

/**
 * 可携带的规则 / 配置快照：冻结列表、权限偏好、Profile 等设置随快照导出，
 * 换机后导入即可恢复，不必重新配置。纯规则（不含 JSON 序列化），
 * 序列化由 Repository 在运行时完成，便于脱离设备跑单测。
 */
data class ConfigSnapshot(
    val frozenPackages: List<String>,
    val permissionPreferences: Map<String, String>,
    val profile: Map<String, String>,
    val exportedAt: Long,
)

object ConfigBackupRules {
    const val FORMAT = "yunlu.config"
    const val FORMAT_VERSION = 1

    private val PKG = Regex("^[A-Za-z0-9_.]+$")

    /** 包名是否为合法标识符（字母数字 . _）。 */
    fun isValidPackage(pkg: String): Boolean = PKG.matches(pkg)

    /** 剔除非法包名，返回干净的冻结列表。 */
    fun sanitizePackages(packages: List<String>): List<String> =
        packages.filter { isValidPackage(it) }.distinct()

    /** 快照是否可用于恢复：至少含合法包名或配置项。 */
    fun isValid(snapshot: ConfigSnapshot): Boolean =
        snapshot.frozenPackages.isNotEmpty() ||
            snapshot.permissionPreferences.isNotEmpty() ||
            snapshot.profile.isNotEmpty()
}
