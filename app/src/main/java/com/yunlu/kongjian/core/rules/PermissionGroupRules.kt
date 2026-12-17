package com.yunlu.kongjian.core.rules

/**
 * 权限按组管控：把相机、位置、麦克风等权限归类成组，便于从
 * “谁在访问我的位置”这类视角查看持有应用，与隐私评分打通。
 * 纯规则，不碰框架，可脱离设备测。
 */
enum class PermissionGroup(
    val label: String,
    val permissions: Set<String>,
) {
    CAMERA("相机", setOf("android.permission.CAMERA")),
    LOCATION("位置", setOf(
        "android.permission.ACCESS_FINE_LOCATION",
        "android.permission.ACCESS_COARSE_LOCATION",
        "android.permission.ACCESS_BACKGROUND_LOCATION",
    )),
    MICROPHONE("麦克风", setOf("android.permission.RECORD_AUDIO")),
    STORAGE("存储", setOf(
        "android.permission.READ_EXTERNAL_STORAGE",
        "android.permission.WRITE_EXTERNAL_STORAGE",
        "android.permission.ACCESS_MEDIA_LOCATION",
    )),
    PHONE("电话", setOf(
        "android.permission.READ_PHONE_STATE",
        "android.permission.READ_PHONE_NUMBERS",
        "android.permission.CALL_PHONE",
        "android.permission.ANSWER_PHONE_CALLS",
        "android.permission.ADD_VOICEMAIL",
        "android.permission.USE_SIP",
    )),
    CONTACTS("联系人", setOf(
        "android.permission.READ_CONTACTS",
        "android.permission.WRITE_CONTACTS",
        "android.permission.GET_ACCOUNTS",
    )),
    CALENDAR("日历", setOf(
        "android.permission.READ_CALENDAR",
        "android.permission.WRITE_CALENDAR",
    )),
    SMS("短信", setOf(
        "android.permission.SEND_SMS",
        "android.permission.RECEIVE_SMS",
        "android.permission.READ_SMS",
        "android.permission.RECEIVE_WAP_PUSH",
        "android.permission.RECEIVE_MMS",
    )),
    SENSORS("传感器", setOf(
        "android.permission.BODY_SENSORS",
        "android.permission.ACTIVITY_RECOGNITION",
        "android.permission.BLUETOOTH_SCAN",
        "android.permission.BLUETOOTH_CONNECT",
    )),
    CALL_LOG("通话记录", setOf(
        "android.permission.READ_CALL_LOG",
        "android.permission.WRITE_CALL_LOG",
        "android.permission.PROCESS_OUTGOING_CALLS",
    )),
    ;

    companion object {
        private val byPermission: Map<String, PermissionGroup> =
            entries.flatMap { group -> group.permissions.map { it to group } }.toMap()

        /** 权限名归属到的权限组；未收录返回 null。 */
        fun groupOf(permission: String): PermissionGroup? = byPermission[permission]
    }
}

/** 权限名集合归属到的权限组（去重）。 */
fun Collection<String>.permissionGroups(): Set<PermissionGroup> =
    mapNotNull { PermissionGroup.groupOf(it) }.toSet()

/** 按组聚合：组 -> 持有该组任一权限的包名集合。 */
fun Map<String, Set<String>>.groupByPermission(): Map<PermissionGroup, Set<String>> {
    val result = linkedMapOf<PermissionGroup, MutableSet<String>>()
    for ((pkg, perms) in this) {
        perms.forEach { perm ->
            val group = PermissionGroup.groupOf(perm) ?: return@forEach
            result.getOrPut(group) { mutableSetOf() }.add(pkg)
        }
    }
    return result
}
