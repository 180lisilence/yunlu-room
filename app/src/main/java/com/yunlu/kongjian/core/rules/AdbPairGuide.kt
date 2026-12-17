package com.yunlu.kongjian.core.rules

/**
 * 无线 ADB / Shizuku 一键引导：把“激活提权通道”的步骤内置到应用内，
 * 降低普通用户门槛。规则层只提供步骤与状态提示，不直接启动服务。
 */
object AdbPairGuide {

    /** 单个引导步骤。 */
    data class Step(
        val id: String,
        val title: String,
        val detail: String,
    )

    /** 无电脑场景下激活 Shizuku 的完整步骤。 */
    val steps: List<Step> = listOf(
        Step("install", "安装并打开 Shizuku", "在本机应用商店或官方渠道安装 Shizuku，保持其运行。"),
        Step("pair", "无线 ADB 配对启动服务", "在 Shizuku 内选择“通过无线调试启动”，按系统配对码完成配对并启动服务。"),
        Step("grant", "授予本应用 Shizuku 权限", "回到本应用，在弹出的 Shizuku 授权对话框中同意授权。"),
        Step("ready", "确认通道就绪", "状态变为已就绪后，即可使用批量冻结、静默安装等提权能力。"),
    )

    /** 根据 Bridge 状态给出下一步提示。 */
    fun nextHint(available: Boolean, hasPermission: Boolean, ready: Boolean): String = when {
        ready -> "Shizuku 通道已就绪"
        !available -> "请先安装并启动 Shizuku，或通过无线调试配对启动服务"
        !hasPermission -> "请在 Shizuku 授权对话框中同意本应用的权限"
        else -> "正在连接 Shizuku…"
    }
}
