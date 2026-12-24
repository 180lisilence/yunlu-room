package com.yunlu.kongjian.data.shell

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import com.yunlu.kongjian.core.rules.FailureReason
import com.yunlu.kongjian.core.rules.FreezeRules
import com.yunlu.kongjian.shell.IShellService
import dagger.hilt.android.qualifiers.ApplicationContext
import rikka.shizuku.Shizuku
import javax.inject.Inject
import javax.inject.Singleton

/** What the Shizuku integration is currently able to do. */
enum class ShellStatus {
    /** Shizuku app not installed / server not running. */
    UNAVAILABLE,
    /** Running, but this app has not been granted permission yet. */
    NO_PERMISSION,
    /** Bound and ready to execute commands. */
    READY,
    /** Permission granted, bridge still connecting. */
    CONNECTING,
}

/**
 * Thin wrapper around Shizuku: availability, permission, and a bound
 * [IShellService] that executes shell commands in Shizuku's process.
 *
 * Degradation rule: every caller checks [isReady] first and falls back to
 * ordinary Android APIs (or hides the action) when it is false, so the app
 * loses nothing when Shizuku is absent.
 */
@Singleton
class ShizukuBridge @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private var service: IShellService? = null
    private var binding = false
    private var bindStartedAt = 0L
    private var lastError: String? = null

    /** 最近一次 shell 命令的退出码（-1 = 未执行 / 不可用）。 */
    @Volatile
    var lastExitCode: Int = -1
        private set

    val isInstalled: Boolean
        get() = runCatching {
            context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
            true
        }.getOrDefault(false)

    val isAvailable: Boolean
        get() = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    val hasPermission: Boolean
        get() = runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)

    val isReady: Boolean get() = service != null

    /** Shizuku server version (0 when it cannot be read). */
    val version: Int get() = runCatching { Shizuku.getVersion() }.getOrDefault(0)

    /** Last failure detail, for the settings card. */
    val errorDetail: String? get() = lastError

    /**
     * 当前 Bridge 状态对应的失败原因；就绪 / 连接中返回 null。
     * 供 ViewModel 把通道不可用、缺权限归类成界面可展示的提示。
     */
    fun failureReason(): FailureReason? = when (status()) {
        ShellStatus.UNAVAILABLE -> FailureReason.UNAVAILABLE
        ShellStatus.NO_PERMISSION -> FailureReason.NO_PERMISSION
        ShellStatus.CONNECTING, ShellStatus.READY -> null
    }

    /**
     * Live status. Commands now run through [Shizuku.newProcess], which needs
     * only the runtime permission — no user service, no bind callback. So once
     * permission is granted the bridge is usable immediately and can never sit
     * in "connecting" again; a bindless path also covers Shizuku versions that
     * refuse the custom user service.
     */
    fun status(): ShellStatus {
        if (!isAvailable) {
            service = null
            binding = false
            return ShellStatus.UNAVAILABLE
        }
        if (!hasPermission) {
            service = null
            binding = false
            return ShellStatus.NO_PERMISSION
        }
        return ShellStatus.READY
    }

    /**
     * Spawns a shell in Shizuku's context. `newProcess` is hidden in the public
     * API surface of shizuku-api 13, so it is reached reflectively; the method
     * still exists in the shipped AAR.
     */
    private fun newProcess(command: String): Process {
        val method = Shizuku::class.java.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java,
        )
        method.isAccessible = true
        return method.invoke(null, arrayOf("sh", "-c", command), null, null) as Process
    }

    /** Shows the Shizuku permission dialog (call from the main thread). */
    fun requestPermission(requestCode: Int): Boolean = runCatching {
        if (!isAvailable) return false
        Shizuku.requestPermission(requestCode)
        true
    }.getOrDefault(false)

    /** Opens the Shizuku app so the user can start the server. */
    fun openShizukuApp(): Intent? = runCatching {
        context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)
    }.getOrNull()

    /** Binds the shell service; safe to call repeatedly. */
    fun bind(onReady: (() -> Unit)? = null) {
        if (binding || service != null) return
        if (!isAvailable || !hasPermission) return
        binding = true
        bindStartedAt = android.os.SystemClock.elapsedRealtime()
        val args = Shizuku.UserServiceArgs(
            ComponentName(context, ShizukuShellService::class.java)
        )
            .daemon(false)
            .processNameSuffix("shell")
            .debuggable(false)
            .version(1)
        runCatching {
            Shizuku.bindUserService(args, object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                    service = IShellService.Stub.asInterface(binder)
                    binding = false
                    onReady?.invoke()
                }

                override fun onServiceDisconnected(name: ComponentName?) {
                    service = null
                    binding = false
                }
            })
        }.onFailure { binding = false }
    }

    /** Executes a shell command; returns null when Shizuku cannot run it. */
    fun exec(command: String): String? {
        if (!isAvailable || !hasPermission) {
            lastError = "Shizuku 不可用或无权限"
            lastExitCode = -1
            return null
        }
        // Primary path: spawn a remote shell straight from Shizuku. No user
        // service involved, so there is nothing to "connect" to.
        runCatching {
            val process = newProcess(command)
            val out = process.inputStream.bufferedReader().use { it.readText() }
            val err = process.errorStream.bufferedReader().use { it.readText() }
            lastExitCode = process.waitFor()
            (out + err).trim().ifBlank { "OK" }
        }.onSuccess {
            lastError = null
            return it
        }.onFailure {
            lastError = it.javaClass.simpleName + ": " + (it.message ?: "")
            lastExitCode = -1
        }

        // Secondary path: the bound user service, when one is already alive.
        val bound = service ?: return null
        return runCatching { bound.exec(command) }.getOrNull()
    }

    // ---------------------------------------------------------- app operations

    /**
     * Installs an APK without the system installer UI.
     *
     * The shell runs as uid 2000 and cannot read app-private storage, so the
     * archive is base64-encoded and appended to `/data/local/tmp` in chunks,
     * decoded there, installed with `pm install`, then wiped.
     *
     * Memory stays flat: the APK is streamed through a small buffer instead of
     * being read whole, and only the current chunk is base64-encoded. Reading
     * chunks are multiples of 3 bytes so each base64 block stays within its own
     * encode group and the concatenated stream still decodes cleanly. This
     * avoids the OOM that came from holding a full byte[] plus a full base64
     * string for large APKs.
     * Returns the `pm` output ("Success" on success) or an error string.
     */
    fun silentInstall(apk: java.io.File, onProgress: ((Int) -> Unit)? = null): String {
        if (!isAvailable || !hasPermission) return "ERR: Shizuku 不可用或无权限"
        val total = apk.length()
        if (total <= 0) return "ERR: 安装包为空或不存在"
        val tmpB64 = TMP_B64
        val tmpApk = TMP_APK
        exec("rm -f $tmpB64 $tmpApk") ?: return "ERR: 无法写入临时目录"

        val readChunk = INSTALL_CHUNK_BYTES
        val buffer = ByteArray(readChunk)
        var written = 0L
        var round = 0

        val input = runCatching { apk.inputStream().buffered() }.getOrElse {
            return "ERR: 读取安装包失败 ${it.message}"
        }
        input.use { stream ->
            while (true) {
                // Read a full chunk where possible; only the final partial block
                // may be shorter, so every non-final block is a multiple of 3.
                var off = 0
                while (off < readChunk) {
                    val r = stream.read(buffer, off, readChunk - off)
                    if (r <= 0) break
                    off += r
                }
                if (off <= 0) break
                val n = off
                val piece = android.util.Base64.encodeToString(
                    if (n == readChunk) buffer else buffer.copyOf(n),
                    android.util.Base64.NO_WRAP
                )
                val result = exec("printf '%s' '$piece' >> $tmpB64")
                    ?: return "ERR: 分块写入失败（第 ${round + 1} 段）"
                if (result.contains("ERR", ignoreCase = true) && !result.contains("OK")) {
                    runCatching { exec("rm -f $tmpB64 $tmpApk") }
                    return "ERR: $result"
                }
                written += n
                round++
                if (total > 0) onProgress?.invoke((written * 100 / total).toInt())
            }
        }

        val decode = exec("base64 -d $tmpB64 > $tmpApk && ls -l $tmpApk")
            ?: return "ERR: 解码失败"
        if (!decode.contains(tmpApk)) {
            runCatching { exec("rm -f $tmpB64 $tmpApk") }
            return "ERR: $decode"
        }
        val install = exec("pm install -r -d $tmpApk") ?: "ERR: pm install 无响应"
        runCatching { exec("rm -f $tmpB64 $tmpApk") }
        return install
    }

    fun forceStop(packageName: String): String? {
        if (!safeArg(packageName)) return "ERR: 非法包名"
        return exec("am force-stop $packageName")
    }

    fun setEnabled(packageName: String, enabled: Boolean): String? {
        if (!safeArg(packageName)) return "ERR: 非法包名"
        return exec("pm ${if (enabled) "enable" else "disable-user"} --user 0 $packageName")
    }

    /**
     * 批量冻结计划：跳过自身 / 桌面 / 核心系统组件，其余执行
     * `pm disable-user --user 0`，被 ROM 拦截的包解析为拒绝并带原因。
     * 判定规则见 [FreezeRules]。
     */
    fun freezePlan(identities: List<FreezeRules.Identity>, selfPackage: String): FreezeRules.BatchResult =
        FreezeRules.plan(identities, selfPackage) { pkg ->
            when {
                !safeArg(pkg) -> FreezeRules.Outcome.Rejected("非法包名")
                !isAvailable || !hasPermission -> FreezeRules.Outcome.Rejected("Shizuku 不可用或无权限")
                else -> {
                    val output = exec("pm disable-user --user 0 $pkg")
                    FreezeRules.parseCommandOutput(output, lastExitCode)
                }
            }
        }

    /** 批量解冻计划：对指定包执行 `pm enable`，归集成功 / 跳过 / 拒绝。 */
    fun unfreezePlan(identities: List<FreezeRules.Identity>, selfPackage: String): FreezeRules.BatchResult =
        FreezeRules.plan(identities, selfPackage) { pkg ->
            when {
                !safeArg(pkg) -> FreezeRules.Outcome.Rejected("非法包名")
                !isAvailable || !hasPermission -> FreezeRules.Outcome.Rejected("Shizuku 不可用或无权限")
                else -> {
                    val output = exec("pm enable $pkg")
                    FreezeRules.parseCommandOutput(output, lastExitCode)
                }
            }
        }

    fun clearCache(packageName: String): String? {
        if (!safeArg(packageName)) return "ERR: 非法包名"
        return exec("pm clear --cache-only $packageName")
    }

    fun uninstallUser(packageName: String): String? {
        if (!safeArg(packageName)) return "ERR: 非法包名"
        return exec("pm uninstall --user 0 $packageName")
    }

    /** Grants a runtime permission to another package through the shell. */
    fun grantPermission(packageName: String, permission: String): String? {
        if (!safeArg(packageName) || !safeArg(permission)) return "ERR: 非法参数"
        return exec("pm grant $packageName $permission 2>&1; echo DONE")
    }

    /** Revokes a runtime permission from another package through the shell. */
    fun revokePermission(packageName: String, permission: String): String? {
        if (!safeArg(packageName) || !safeArg(permission)) return "ERR: 非法参数"
        return exec("pm revoke $packageName $permission 2>&1; echo DONE")
    }

    /** Reads the current runtime grant state of one permission. */
    fun permissionState(packageName: String, permission: String): Boolean {
        if (!safeArg(packageName) || !safeArg(permission)) return false
        val out = exec("pm check-permission $packageName $permission") ?: return false
        return out.contains("granted") && !out.contains("denied")
    }

    /**
     * Package/permission names only ever contain letters, digits, `.` and `_`.
     * Reject anything else before it is interpolated into a `sh -c` command,
     * so a crafted identifier cannot inject shell metacharacters.
     */
    private fun safeArg(value: String): Boolean = SAFE_ARG.matches(value)

    companion object {
        const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
        const val PERMISSION_REQUEST_CODE = 1001

        /** A bind attempt that has not connected in this window is treated as failed. */
        private const val CONNECT_TIMEOUT_MS = 8000L

        /** Shell-writable scratch files for the silent-install handoff. */
        private const val TMP_B64 = "/data/local/tmp/yunlu_install.b64"
        private const val TMP_APK = "/data/local/tmp/yunlu_install.apk"

        /** Bytes streamed per read (multiple of 3). Encodes to ~64KB of base64, well under the single-command-line-arg limit; keeps memory flat. */
        private const val INSTALL_CHUNK_BYTES = 3 * 16384

        /** Allowed characters for interpolated package/permission arguments. */
        private val SAFE_ARG = Regex("^[A-Za-z0-9_.]+$")
    }
}
