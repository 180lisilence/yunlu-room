package com.yunlu.kongjian.core.rules

/** 一条开机 / 唤醒接收器（BOOT_COMPLETED 等自启入口）。 */
data class BootReceiver(
    val packageName: String,
    val name: String,
    val action: String?,
)

/**
 * 开机自启管控：集中查看和管理所有应用的 BOOT_COMPLETED 接收器，
 * 判断哪些属于可被后台唤醒的自启入口。纯规则，可脱离设备测。
 */
object BootRules {

    /** 该接收器是否为开机 / 唤醒自启入口。 */
    fun isAutoStartReceiver(receiver: BootReceiver): Boolean =
        PrivacyScoreRules.isWakeAction(receiver.action) ||
            PrivacyScoreRules.isWakeComponentName(receiver.name)

    /** 筛出全部自启接收器。 */
    fun autoStartReceivers(receivers: List<BootReceiver>): List<BootReceiver> =
        receivers.filter { isAutoStartReceiver(it) }
}
