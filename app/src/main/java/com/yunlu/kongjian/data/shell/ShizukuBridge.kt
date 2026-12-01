package com.yunlu.kongjian.data.shell

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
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

    fun status(): ShellStatus = when {
        !isAvailable -> ShellStatus.UNAVAILABLE
        !hasPermission -> ShellStatus.NO_PERMISSION
        isReady -> ShellStatus.READY
        else -> if (binding) ShellStatus.CONNECTING else ShellStatus.NO_PERMISSION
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

    /** Executes a shell command; returns null when the bridge is not ready. */
    fun exec(command: String): String? {
        val bound = service ?: return null
        return runCatching { bound.exec(command) }.getOrNull()
    }

    // ---------------------------------------------------------- app operations

    fun forceStop(packageName: String): String? = exec("am force-stop $packageName")

    fun setEnabled(packageName: String, enabled: Boolean): String? =
        exec("pm ${if (enabled) "enable" else "disable-user"} --user 0 $packageName")

    fun clearCache(packageName: String): String? =
        exec("pm clear --cache-only $packageName")

    fun uninstallUser(packageName: String): String? =
        exec("pm uninstall --user 0 $packageName")

    companion object {
        const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
        const val PERMISSION_REQUEST_CODE = 1001
    }
}
