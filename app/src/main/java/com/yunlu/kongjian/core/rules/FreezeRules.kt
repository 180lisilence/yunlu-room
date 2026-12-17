package com.yunlu.kongjian.core.rules

/**
 * 冻结 / 停用的纯决策层，不触碰 Shizuku 与 Android 框架，可脱离设备跑单测。
 *
 * 职责：
 *  - 判定哪些包不可冻结（自身、桌面启动器、核心系统组件）；
 *  - 解析 `pm disable-user --user 0` / `pm enable` 的退出码与输出，区分成功、
 *    被 ROM 拦截拒绝、跳过；
 *  - 归集批量冻结 / 解冻的结果。
 *
 * 实际命令执行由调用方经 [runner] 注入，规则层只做判定与结果汇总。
 */
object FreezeRules {

    /** 被评估包的身份信息。 */
    data class Identity(
        val packageName: String,
        val isSystemApp: Boolean,
        /** 是否为桌面启动器（持有 LAUNCHER 入口）。 */
        val isLauncher: Boolean,
    )

    /** 跳过冻结的原因分类。 */
    enum class SkipReason { LAUNCHER, CORE_SYSTEM, SELF }

    /** 单个包的命令执行结果。 */
    sealed interface Outcome {
        data object Success : Outcome
        data class Skipped(val reason: SkipReason) : Outcome
        data class Rejected(val reason: String) : Outcome
    }

    /** 批量冻结 / 解冻归集结果。 */
    data class BatchResult(
        val succeeded: List<String>,
        val skipped: Map<String, SkipReason>,
        val rejected: Map<String, String>,
    )

    /** 核心系统包白名单：桌面、系统 UI、设置、电话、权限控制器、安装器等。 */
    private val CORE_SYSTEM_PACKAGES = setOf(
        "com.android.systemui",
        "com.android.settings",
        "com.android.phone",
        "com.android.dialer",
        "com.android.contacts",
        "com.android.providers.contacts",
        "com.android.permissioncontroller",
        "com.android.packageinstaller",
        "com.android.treble",
    )

    private val CORE_SYSTEM_PREFIXES = listOf(
        "com.android.launcher",
        "com.google.android.launcher",
    )

    /** 包名是否属于不可冻结的核心系统组件。 */
    fun isCoreSystemPackage(pkg: String): Boolean {
        if (pkg in CORE_SYSTEM_PACKAGES) return true
        return CORE_SYSTEM_PREFIXES.any { pkg.startsWith(it) }
    }

    /**
     * 判断能否冻结；返回 null 表示可执行，否则给出跳过原因。
     * 自身包、桌面启动器、核心系统组件一律跳过，避免把系统搞挂。
     */
    fun skipReason(identity: Identity, selfPackage: String): SkipReason? {
        if (identity.packageName == selfPackage) return SkipReason.SELF
        if (identity.isLauncher) return SkipReason.LAUNCHER
        if (isCoreSystemPackage(identity.packageName)) return SkipReason.CORE_SYSTEM
        return null
    }

    /**
     * 解析 `pm disable-user` / `pm enable` 的输出与退出码，区分成功与被拒。
     * ColorOS 等 ROM 会拦截对部分系统应用的停用，返回 “Operation not
     * allowed”；这里把拦截原因转成可在 UI 展示的中文说明，而不是静默失败。
     */
    fun parseCommandOutput(output: String?, exitCode: Int): Outcome {
        val text = output?.trim().orEmpty()
        val blocked = text.contains("not allowed", ignoreCase = true) ||
            text.contains("not permitted", ignoreCase = true)
        if (exitCode == 0 && !blocked && !text.contains("Error:")) {
            return Outcome.Success
        }
        val reason = when {
            blocked -> "系统 / ROM 拦截了对该组件的停用操作"
            text.contains("Error", ignoreCase = true) -> text
            exitCode != 0 -> "命令退出码 $exitCode"
            else -> "系统拒绝操作"
        }
        return Outcome.Rejected(reason)
    }

    /**
     * 批量冻结 / 解冻计划：先做跳过判定，再对可冻结包调用 [runner]，
     * 按成功 / 跳过 / 被拒归集。[runner] 不抛异常，失败要包成 [Outcome.Rejected]。
     */
    fun plan(
        identities: List<Identity>,
        selfPackage: String,
        runner: (String) -> Outcome,
    ): BatchResult {
        val succeeded = mutableListOf<String>()
        val skipped = mutableMapOf<String, SkipReason>()
        val rejected = mutableMapOf<String, String>()
        for (identity in identities) {
            val reason = skipReason(identity, selfPackage)
            if (reason != null) {
                skipped[identity.packageName] = reason
                continue
            }
            when (val outcome = runner(identity.packageName)) {
                is Outcome.Success -> succeeded += identity.packageName
                is Outcome.Skipped -> skipped[identity.packageName] = outcome.reason
                is Outcome.Rejected -> rejected[identity.packageName] = outcome.reason
            }
        }
        return BatchResult(succeeded, skipped, rejected)
    }
}
