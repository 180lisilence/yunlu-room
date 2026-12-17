package com.yunlu.kongjian.core.rules

/**
 * ADB 数据备份代码层骨架：构造备份命令、标注各版本协议差异。
 * 实际备份需在授权设备 / 真机执行，本对象只做纯逻辑判定，不在本机跑 adb。
 */
object AdbBackupRules {

    /** 备份目标的能力说明。 */
    data class BackupTarget(
        val packageName: String,
        val includeApk: Boolean,
        val restricted: Boolean,
        val note: String,
    )

    /** Android 12（API 31）起部分备份 / 恢复路径受限的目标 SDK 门槛。 */
    const val RESTRICTED_SDK = 31

    /** 目标应用是否受 Android 12+ 数据备份限制影响。 */
    fun isRestricted(targetSdk: Int): Boolean = targetSdk >= RESTRICTED_SDK

    /**
     * 构造 `adb backup` 命令行参数（不含 adb 可执行名）。
     * `-f` 指定备份文件，`-apk` 一并保存安装包，`-shared` 含外部存储。
     */
    fun backupCommand(packageName: String, backupFile: String, includeApk: Boolean): List<String> {
        val args = mutableListOf("backup", "-f", backupFile)
        if (includeApk) args += "-apk"
        args += "-shared"
        args += packageName
        return args
    }

    /** 汇总备份目标与版本注意事项。 */
    fun planTarget(packageName: String, targetSdk: Int, includeApk: Boolean): BackupTarget {
        val restricted = isRestricted(targetSdk)
        val note = when {
            restricted -> "目标 SDK ≥ 31，部分数据备份 / 恢复受系统限制，可能仅能导出应用元信息"
            else -> "可通过 adb backup 导出应用数据；跨版本恢复需验证备份协议兼容"
        }
        return BackupTarget(packageName, includeApk, restricted, note)
    }
}
