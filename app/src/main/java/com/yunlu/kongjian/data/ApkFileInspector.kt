package com.yunlu.kongjian.data

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/** What an APK file on disk tells us before it is installed. */
data class ApkFileSummary(
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val label: String,
    val minSdk: Int,
    val targetSdk: Int,
    val permissionCount: Int,
    val signatureSha256: String,
    val sizeBytes: Long,
    val path: String,
)

/**
 * Reads metadata out of an APK the user picked from any document provider
 * (Downloads, a USB drive, a chat attachment) without installing it.
 * The archive is copied into cacheDir first because PackageManager needs
 * a real file path, not a content:// URI.
 */
@Singleton
class ApkFileInspector @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    /** Returns null when the file is not a parseable APK. */
    fun inspect(uri: Uri, displayName: String?): ApkFileSummary? {
        val safeName = sanitize(displayName)
        val tmp = File(context.cacheDir, "inspect/$safeName").apply {
            parentFile?.mkdirs()
        }
        val copied = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                tmp.outputStream().use { out -> input.copyTo(out) }
            }
            tmp.length() > 0
        }.getOrDefault(false)
        if (!copied) {
            tmp.delete()
            return null
        }
        return try {
            readArchive(tmp)?.copy(path = safeName)
        } finally {
            tmp.delete()
        }
    }

    private fun readArchive(file: File): ApkFileSummary? {
        val pm = context.packageManager
        @Suppress("DEPRECATION")
        val flags = PackageManager.GET_SIGNATURES or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                0
            }
        val info: PackageInfo = pm.getPackageArchiveInfo(file.absolutePath, flags) ?: return null
        // Required for getApplicationLabel to resolve against this archive.
        info.applicationInfo?.apply {
            sourceDir = file.absolutePath
            publicSourceDir = file.absolutePath
        }
        val label = info.applicationInfo?.let {
            runCatching { pm.getApplicationLabel(it).toString() }.getOrNull()
        }.orEmpty().ifBlank { info.packageName }
        val cert = firstCertSha256(info)
        return ApkFileSummary(
            packageName = info.packageName ?: "",
            versionName = info.versionName ?: "",
            versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            },
            label = label,
            minSdk = info.applicationInfo?.minSdkVersion ?: 0,
            targetSdk = info.applicationInfo?.targetSdkVersion ?: 0,
            permissionCount = info.requestedPermissions?.size ?: 0,
            signatureSha256 = cert,
            sizeBytes = file.length(),
            path = file.name,
        )
    }

    private fun firstCertSha256(info: PackageInfo): String {
        val bytes: ByteArray? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
        } else {
            @Suppress("DEPRECATION")
            info.signatures?.firstOrNull()?.toByteArray()
        }
        if (bytes == null) return ""
        return MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString(":") { String.format("%02X", it) }
    }

    private fun sanitize(name: String?): String {
        val base = (name ?: "picked.apk").substringAfterLast('/')
        val cleaned = base.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        return if (cleaned.lowercase().endsWith(".apk")) cleaned else "$cleaned.apk"
    }
}
