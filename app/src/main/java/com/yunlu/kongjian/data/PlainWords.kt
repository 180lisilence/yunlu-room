package com.yunlu.kongjian.data

/**
 * Turns system identifiers into plain Chinese.
 *
 * The detail page is read by people, not by adb: a permission called
 * `com.android.permission.FOREGROUND_SERVICE_DATA_SYNC` is noise, "后台同步服务"
 * is the same fact in a sentence a human can judge. Every lookup has a neutral
 * fallback so unseen values still render something understandable.
 */
object PlainWords {

    /** 本应用自身包名及其权限前缀，避免裸包名散落各处。 */
    private const val SELF_PACKAGE = "com.yunlu.kongjian"
    private const val SELF_PACKAGE_PREFIX = "com.yunlu.kongjian."

    private val permissions = mapOf(
        "INTERNET" to "联网",
        "ACCESS_NETWORK_STATE" to "查看网络状态",
        "ACCESS_WIFI_STATE" to "查看 Wi-Fi 状态",
        "CHANGE_WIFI_STATE" to "切换 Wi-Fi 开关",
        "CHANGE_NETWORK_STATE" to "切换网络开关",
        "FOREGROUND_SERVICE" to "运行前台服务",
        "FOREGROUND_SERVICE_DATA_SYNC" to "后台同步数据",
        "FOREGROUND_SERVICE_MEDIA_PLAYBACK" to "后台播放媒体",
        "PACKAGE_USAGE_STATS" to "读取应用使用记录",
        "QUERY_ALL_PACKAGES" to "读取全部已装应用",
        "REQUEST_INSTALL_PACKAGES" to "请求安装其他应用",
        "REQUEST_DELETE_PACKAGES" to "请求卸载其他应用",
        "POST_NOTIFICATIONS" to "发送通知",
        "VIBRATE" to "振动",
        "WAKE_LOCK" to "保持不休眠",
        "RECEIVE_BOOT_COMPLETED" to "开机自启",
        "CAMERA" to "使用相机",
        "RECORD_AUDIO" to "使用麦克风",
        "READ_EXTERNAL_STORAGE" to "读取外部存储",
        "WRITE_EXTERNAL_STORAGE" to "写入外部存储",
        "READ_MEDIA_IMAGES" to "读取相册图片",
        "READ_MEDIA_VIDEO" to "读取视频",
        "READ_MEDIA_AUDIO" to "读取音频",
        "ACCESS_FINE_LOCATION" to "精确定位",
        "ACCESS_COARSE_LOCATION" to "大概位置",
        "ACCESS_BACKGROUND_LOCATION" to "后台定位",
        "READ_CONTACTS" to "读取联系人",
        "WRITE_CONTACTS" to "修改联系人",
        "READ_SMS" to "读取短信",
        "SEND_SMS" to "发送短信",
        "CALL_PHONE" to "直接拨打电话",
        "READ_CALL_LOG" to "读取通话记录",
        "READ_CALENDAR" to "读取日历",
        "WRITE_CALENDAR" to "写入日历",
        "BODY_SENSORS" to "读取身体传感器",
        "ACTIVITY_RECOGNITION" to "识别运动状态",
        "BLUETOOTH" to "使用蓝牙",
        "BLUETOOTH_CONNECT" to "连接蓝牙设备",
        "BLUETOOTH_SCAN" to "扫描蓝牙设备",
        "NFC" to "使用 NFC",
        "USE_BIOMETRIC" to "使用指纹/面容",
        "USE_FULL_SCREEN_INTENT" to "全屏通知",
        "SCHEDULE_EXACT_ALARM" to "设置精确闹钟",
        "SYSTEM_ALERT_WINDOW" to "悬浮窗",
        "MODIFY_AUDIO_SETTINGS" to "调整音频设置",
        "FLASHLIGHT" to "使用闪光灯",
        "MANAGE_EXTERNAL_STORAGE" to "管理全部文件",
        "MANAGE_ALL_FILES_ACCESS_PERMISSION" to "管理全部文件",
        "FOREGROUND_SERVICE_SPECIAL_USE" to "常驻后台运行",
        "HIGH_SAMPLING_RATE_SENSORS" to "高频传感器数据",
        "EXPAND_STATUS_BAR" to "展开状态栏",
        "DUMP" to "读取调试信息",
        "BIND_ACCESSIBILITY_SERVICE" to "无障碍服务",
        "BIND_NOTIFICATION_LISTENER_SERVICE" to "读取通知内容",
    )

    private val selfPermissions = mapOf(
        "DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION" to "仅限本应用内部广播",
        "POST_NOTIFICATIONS" to "发送通知",
    )

    /** Chinese label for a permission name, e.g. `INTERNET` -> "联网". */
    fun permission(name: String): String {
        val short = name.substringAfterLast('.')
        permissions[short]?.let { return it }
        selfPermissions[short]?.let { return it }
        return when {
            name.startsWith(SELF_PACKAGE_PREFIX) -> "本应用自定义权限"
            name.startsWith("com.android.") || name.startsWith("android.permission.") ->
                "系统权限（作用未知）"
            else -> "其他应用授予的权限"
        }
    }

    /** One-line explanation of what the permission lets an app do. */
    fun permissionHint(name: String): String {
        val short = name.substringAfterLast('.')
        return when (short) {
            "INTERNET" -> "能联网下载和上传"
            "ACCESS_NETWORK_STATE" -> "只能查看，不改变连接"
            "PACKAGE_USAGE_STATS" -> "能看到你用了哪些应用、用了多久"
            "QUERY_ALL_PACKAGES" -> "能看到设备上装了什么"
            "REQUEST_INSTALL_PACKAGES" -> "能弹出安装包安装界面"
            "REQUEST_DELETE_PACKAGES" -> "能弹出卸载界面"
            "POST_NOTIFICATIONS" -> "能向你推送通知"
            "FOREGROUND_SERVICE" -> "退出界面后仍可在后台运行"
            "FOREGROUND_SERVICE_DATA_SYNC" -> "后台常驻做数据同步"
            "WRITE_EXTERNAL_STORAGE", "READ_EXTERNAL_STORAGE" -> "读写手机里的照片和文件"
            "MANAGE_EXTERNAL_STORAGE", "MANAGE_ALL_FILES_ACCESS_PERMISSION" -> "可读写手机全部文件"
            "CAMERA" -> "能拍照和录像"
            "RECORD_AUDIO" -> "能录音"
            "ACCESS_FINE_LOCATION" -> "能获取精确位置"
            "RECEIVE_BOOT_COMPLETED" -> "开机后能自动启动"
            "SYSTEM_ALERT_WINDOW" -> "能在其他应用上层显示窗口"
            "DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION" -> "系统自动生成，不是真实授权"
            else -> if (name.startsWith(SELF_PACKAGE_PREFIX)) "应用自己声明，仅本应用可用" else ""
        }
    }

    /** Who installed the package, in plain Chinese. */
    fun installer(pkg: String?): String = when (pkg) {
        null, "" -> "未知来源"
        "com.android.packageinstaller", "com.google.android.packageinstaller" -> "系统安装器（手动安装 APK）"
        "com.android.vending", "com.google.android.feedback" -> "Google Play 商店"
        "com.miui.packageinstaller" -> "小米应用商店 / 系统安装器"
        "com.huawei.appmarket" -> "华为应用市场"
        "com.oppo.market" -> "OPPO 软件商店"
        "com.vivo.appstore" -> "vivo 应用商店"
        SELF_PACKAGE -> "云麓空间更新器"
        "com.android.shell" -> "adb 安装"
        else -> "第三方安装（$pkg）"
    }

    /** Human description of where the installed package lives on disk. */
    fun installPath(path: String?): String {
        if (path.isNullOrBlank()) return "无法读取"
        return when {
            path.startsWith("/data/app") -> "系统应用目录 /data/app（路径已加密，不可直接复制）"
            path.startsWith("/system") || path.startsWith("/product") ||
                path.startsWith("/vendor") || path.startsWith("/apex") ->
                "系统预装分区（不可卸载，只能停用）"
            path.startsWith("/data/") -> "应用私有目录"
            else -> "其他位置（$path）"
        }
    }

    /** Android version behind an SDK number, e.g. 35 -> "Android 15". */
    fun androidVersion(sdk: Int): String {
        val name = when (sdk) {
            21 -> "5.0"
            22 -> "5.1"
            23 -> "6.0"
            24 -> "7.0"
            25 -> "7.1"
            26 -> "8.0"
            27 -> "8.1"
            28 -> "9"
            29 -> "10"
            30 -> "11"
            31, 32 -> "12"
            33 -> "13"
            34 -> "14"
            35 -> "15"
            36 -> "16"
            else -> null
        }
        return if (name == null) "SDK $sdk" else "Android $name"
    }

    /** One sentence about which phones can install a package. */
    fun systemRequirement(minSdk: Int, targetSdk: Int): String =
        "需要 ${androidVersion(minSdk)} 以上，按 ${androidVersion(targetSdk)} 适配"

    fun certificate(subject: String?): String {
        if (subject.isNullOrBlank()) return "无证书信息"
        val cn = subject.split(",")
            .firstOrNull { it.trim().startsWith("CN=") }
            ?.trim()?.removePrefix("CN=")
        val org = subject.split(",")
            .firstOrNull { it.trim().startsWith("O=") }
            ?.trim()?.removePrefix("O=")
        return when {
            cn == null -> "自签名证书（无法解析主体）"
            org != null && org == cn -> "自签名证书 · 签发者 $cn"
            else -> "签发者 $cn"
        }
    }
}
