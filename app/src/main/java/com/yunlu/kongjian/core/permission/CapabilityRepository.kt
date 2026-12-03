package com.yunlu.kongjian.core.permission

import android.app.AppOpsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Environment
import android.os.Process
import com.yunlu.kongjian.data.shell.ShizukuBridge
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Central, injectable source for which [Capability]s the current install holds.
 *
 * Screens and view-models read [granted] instead of re-deriving each permission
 * check; the Android-specific probing lives here only. The gating decisions
 * themselves are in [CapabilityRules], which are pure and unit testable.
 */
@Singleton
class CapabilityRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val shizuku: ShizukuBridge,
) {
    /** Recompute the granted capability set. Cheap enough to call on resume / after a permission change. */
    fun granted(): Set<Capability> {
        val out = mutableSetOf<Capability>()

        if (hasUsageStats()) out += Capability.USAGE_STATS
        if (hasAllFilesAccess()) out += Capability.ALL_FILES_ACCESS
        if (shizuku.isAvailable && shizuku.hasPermission) out += Capability.SHIZUKU
        if (canRequestInstalls()) out += Capability.INSTALL_PACKAGES
        if (hasQueryAllPackages()) out += Capability.QUERY_ALL_PACKAGES
        return out
    }

    fun canShowUsageUi(): Boolean = CapabilityRules.canShowUsageUi(granted())
    fun canScanPublicStorage(): Boolean = CapabilityRules.canScanPublicStorage(granted())
    fun hasPrivilegedBackend(): Boolean = CapabilityRules.hasPrivilegedBackend(granted())

    // ------------------------------------------------------------- probing

    private fun hasUsageStats(): Boolean = try {
        val appOps = context.getSystemService(AppOpsManager::class.java)
        appOps.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName,
        ) == AppOpsManager.MODE_ALLOWED
    } catch (_: Throwable) {
        false
    }

    private fun hasAllFilesAccess(): Boolean =
        Environment.isExternalStorageManager()

    private fun canRequestInstalls(): Boolean =
        context.packageManager.checkPermission(
            android.Manifest.permission.REQUEST_INSTALL_PACKAGES,
            context.packageName,
        ) == PackageManager.PERMISSION_GRANTED

    private fun hasQueryAllPackages(): Boolean =
        context.packageManager.checkPermission(
            android.Manifest.permission.QUERY_ALL_PACKAGES,
            context.packageName,
        ) == PackageManager.PERMISSION_GRANTED
}
