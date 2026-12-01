package com.yunlu.kongjian.data.shell

import android.app.Service
import android.content.Intent
import android.os.IBinder
import com.yunlu.kongjian.shell.IShellService

/**
 * Binder installed into the Shizuku process by [ShizukuBridge]. It executes
 * commands as the uid Shizuku runs with (adb shell, or root when Shizuku runs
 * as root), which is what unlock "freeze / force-stop / silent install".
 *
 * Nothing here is reachable without the user granting Shizuku permission to
 * this app; when Shizuku is missing the whole bridge stays offline and the UI
 * hides the corresponding actions.
 */
class ShizukuShellService : Service() {

    private val binder = object : IShellService.Stub() {
        override fun exec(command: String): String = try {
            val process = Runtime.getRuntime().exec(arrayOf("sh", "-c", command))
            val stdout = process.inputStream.bufferedReader().use { it.readText() }
            val stderr = process.errorStream.bufferedReader().use { it.readText() }
            process.waitFor()
            (stdout + stderr).trim().ifBlank { "OK" }
        } catch (t: Throwable) {
            "ERR ${t.message ?: t.javaClass.simpleName}"
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder
}
