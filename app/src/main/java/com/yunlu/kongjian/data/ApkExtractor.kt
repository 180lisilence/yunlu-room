package com.yunlu.kongjian.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** Outcome of an APK extraction run. */
data class ApkExtractResult(
    val dir: File? = null,
    val fileCount: Int = 0,
    val totalBytes: Long = 0L,
    val error: String? = null,
) {
    val success: Boolean get() = dir != null && error == null
}

/**
 * Copies installed APKs out of the read-only system partition.
 *
 * Design notes:
 *  - Extraction always targets this app's private dir (`filesDir/apk_extract`).
 *    No storage permission is needed on any API level, and the resulting files
 *    are readable by our own FileProvider, so they can be shared or copied to
 *    the public Download collection afterwards.
 *  - `saveToDownloads` uses MediaStore on API 29+ (permission-free) and falls
 *    back to the legacy public dir below that, which needs WRITE_EXTERNAL_STORAGE.
 *  - System partitions stay untouched: we only ever read from them.
 */
@Singleton
class ApkExtractor @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val packageManager: PackageManager = context.packageManager

    /**
     * Copy [packageName]'s base APK into private storage. Always runs on IO.
     * Only the monolithic APK is exported — configuration splits are intentionally
     * not copied.
     */
    suspend fun extract(packageName: String): ApkExtractResult =
        withContext(Dispatchers.IO) {
            val appInfo = try {
                packageManager.getApplicationInfo(packageName, 0)
            } catch (_: PackageManager.NameNotFoundException) {
                return@withContext ApkExtractResult(error = "ERR_APP_GONE")
            }

            val base = appInfo.sourceDir?.let { File(it) }
            if (base == null || !base.exists() || !base.canRead()) {
                return@withContext ApkExtractResult(error = "ERR_NO_SOURCE")
            }

            val sources = mutableListOf(base)

            val label = try {
                packageManager.getApplicationLabel(appInfo).toString()
            } catch (_: Exception) {
                packageName
            }
            val version = try {
                packageManager.getPackageInfo(packageName, 0).versionName ?: "unknown"
            } catch (_: PackageManager.NameNotFoundException) {
                "unknown"
            }

            // 主包不叫 base.apk，用「应用名-v版本-包名.apk」，用户一眼能认出来
            val safeLabel = com.yunlu.kongjian.core.rules.CleanRules.safeFileName(label, packageName)
            val safeVersion = com.yunlu.kongjian.core.rules.CleanRules.safeFileName(version, "unknown")
            val mainApkName = "$safeLabel-v$safeVersion-$packageName.apk"

            val target = File(extractRoot(), folderName(label, version, packageName))
            target.deleteRecursively()
            if (!target.mkdirs()) {
                return@withContext ApkExtractResult(error = "ERR_MKDIR")
            }

            var copied = 0
            var totalBytes = 0L
            for (src in sources) {
                // 主包用可读名，导出后用户一眼能认出来
                val dstName = mainApkName
                val dst = File(target, dstName)
                try {
                    src.copyTo(dst, overwrite = true)
                    totalBytes += dst.length()
                    copied++
                } catch (e: IOException) {
                    return@withContext ApkExtractResult(
                        dir = target,
                        fileCount = copied,
                        totalBytes = totalBytes,
                        error = "ERR_COPY:${e.message ?: e.javaClass.simpleName}",
                    )
                }
            }

            if (copied == 0) {
                target.deleteRecursively()
                ApkExtractResult(error = "ERR_EMPTY")
            } else {
                ApkExtractResult(
                    dir = target,
                    fileCount = copied,
                    totalBytes = totalBytes,
                )
            }
        }

    /**
     * Publish the extracted files into the public Download collection.
     * API 29+ goes through MediaStore (no permission); below that it writes to
     * `Download/云麓空间` and needs WRITE_EXTERNAL_STORAGE (checked by caller).
     */
    suspend fun saveToDownloads(dir: File): SaveResult = withContext(Dispatchers.IO) {
        val files = dir.listFiles { f -> f.isFile }?.sortedBy { it.name }.orEmpty()
        if (files.isEmpty()) return@withContext SaveResult(error = "ERR_EMPTY")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            var saved = 0
            files.forEach { src ->
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, src.name)
                    put(MediaStore.Downloads.MIME_TYPE, MIME_APK)
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$DOWNLOAD_SUBDIR")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = try {
                    resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                } catch (_: Exception) {
                    null
                }
                if (uri == null) return@forEach
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        src.inputStream().use { input -> input.copyTo(out) }
                    }
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    saved++
                } catch (_: Exception) {
                    resolver.delete(uri, null, null)
                }
            }
            if (saved == 0) {
                SaveResult(error = "ERR_SAVE")
            } else {
                SaveResult(count = saved, uri = files.firstOrNull()?.let { uriFor(it) })
            }
        } else {
            val dest = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                DOWNLOAD_SUBDIR,
            )
            if (!dest.exists() && !dest.mkdirs()) return@withContext SaveResult(error = "ERR_SAVE")
            var saved = 0
            files.forEach { src ->
                try {
                    src.copyTo(File(dest, src.name), overwrite = true)
                    saved++
                } catch (_: IOException) {
                    // keep going; partial success is still useful
                }
            }
            if (saved == 0) SaveResult(error = "ERR_SAVE") else SaveResult(count = saved)
        }
    }

    /** Share the extracted APK(s) through the system sheet. */
    fun buildShareIntent(dir: File, chooserTitle: String): Intent? {
        val files = dir.listFiles { f -> f.isFile }?.sortedBy { it.name }.orEmpty()
        if (files.isEmpty()) return null

        val uris = ArrayList<Uri>(files.size)
        files.forEach { file ->
            val uri = runCatching { uriFor(file) }.getOrNull() ?: return null
            uris += uri
        }
        if (uris.isEmpty()) return null

        val inner = if (uris.size == 1) {
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uris[0], MIME_APK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = MIME_APK
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        return Intent.createChooser(inner, chooserTitle)
    }

    /** Pack every file of [dir] into a ZIP stream (used by the SAF "export zip" flow). */
    suspend fun writeZip(
        dir: File,
        out: java.io.OutputStream,
        checksumText: String? = null,
    ): Result<Long> =
        withContext(Dispatchers.IO) {
            runCatching {
                val files = dir.listFiles { f -> f.isFile }?.sortedBy { it.name }.orEmpty()
                if (files.isEmpty()) error("没有可打包的文件")
                var total = 0L
                java.util.zip.ZipOutputStream(out).use { zip ->
                    files.forEach { file ->
                        zip.putNextEntry(java.util.zip.ZipEntry(file.name))
                        file.inputStream().use { input -> input.copyTo(zip) }
                        zip.closeEntry()
                        total += file.length()
                    }
                    if (!checksumText.isNullOrBlank()) {
                        zip.putNextEntry(java.util.zip.ZipEntry("校验.txt"))
                        zip.write(checksumText.toByteArray(Charsets.UTF_8))
                        zip.closeEntry()
                    }
                    zip.finish()
                }
                total
            }
        }

    /**
     * Read metadata straight from the extracted APK file (not the installed
     * package), so the detail sheet can show package name, version and the
     * signing certificate, and verify the file is the build the user expects.
     */
    fun inspect(dir: File): ExtractedApkInfo {
        val apk = dir.listFiles { f -> f.isFile && f.name.endsWith(".apk") }
            ?.sortedBy { it.length() }
            ?.lastOrNull()
        if (apk == null) return ExtractedApkInfo()
        val flag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        val info = runCatching {
            packageManager.getPackageArchiveInfo(apk.absolutePath, flag)
        }.getOrNull()
        val sigs = runCatching {
            @Suppress("DEPRECATION")
            val certs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info?.signingInfo?.apkContentsSigners ?: emptyArray()
            } else {
                info?.signatures ?: emptyArray()
            }
            val factory = java.security.cert.CertificateFactory.getInstance("X.509")
            certs.map { signature ->
                val der = signature.toByteArray()
                val cert = factory.generateCertificate(der.inputStream()) as
                    java.security.cert.X509Certificate
                com.yunlu.kongjian.core.model.SignatureInfo(
                    sha256 = digestHex("SHA-256", der),
                    sha1 = digestHex("SHA-1", der),
                    subject = cert.subjectDN.name,
                    validFrom = cert.notBefore.time,
                    validTo = cert.notAfter.time,
                )
            }.distinctBy { it.sha256 }
        }.getOrDefault(emptyList())
        return ExtractedApkInfo(
            apkFile = apk,
            packageName = info?.packageName ?: "",
            versionName = info?.versionName ?: "",
            sizeBytes = apk.length(),
            modifiedAt = apk.lastModified(),
            signatures = sigs,
        )
    }

    private fun digestHex(algorithm: String, bytes: ByteArray): String =
        java.security.MessageDigest.getInstance(algorithm).digest(bytes)
            .joinToString(":") { String.format("%02X", it) }

    /**
     * Share several bundles at once (list page batch export). APK dirs may each
     * hold one file; all of them go into a single SEND_MULTIPLE sheet.
     */
    fun buildShareIntentForDirs(dirs: List<File>, chooserTitle: String): Intent? {
        val uris = ArrayList<Uri>()
        dirs.forEach { dir ->
            dir.listFiles { f -> f.isFile && f.name.endsWith(".apk") }?.forEach { file ->
                runCatching { uriFor(file) }.getOrNull()?.let { uris += it }
            }
        }
        if (uris.isEmpty()) return null
        val inner = if (uris.size == 1) {
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uris[0], MIME_APK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = MIME_APK
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        return Intent.createChooser(inner, chooserTitle)
    }

    /** Launch the system installer for an extracted APK (no download needed). */
    fun buildInstallIntent(dir: File): Intent? {
        val apk = dir.listFiles { f -> f.isFile && f.name.endsWith(".apk") }
            ?.maxByOrNull { it.length() } ?: return null
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uriFor(apk), MIME_APK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    /** Previously extracted bundles, newest first — lets users re-share later. */
    fun listExtracted(): List<File> =        extractRoot().listFiles { f -> f.isDirectory }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()

    /** Delete every extracted bundle (used by the settings page). */
    fun clearAll(): Int {
        val root = extractRoot()
        val count = root.listFiles()?.size ?: 0
        root.deleteRecursively()
        return count
    }

    /**
     * Build an Intent that opens the public "Download/云麓空间" folder in the
     * system file manager (via DocumentsContract, API 21+). The private
     * filesDir/apk_extract is not browsable by other apps on Android 11+, so
     * the settings page first syncs bundles into Downloads (saveToDownloads),
     * then launches this intent.
     */
    fun buildOpenDownloadsDirIntent(): Intent? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return null
        val treeUri = DocumentsContract.buildTreeDocumentUri(
            "com.android.externalstorage.documents",
            "primary:${Environment.DIRECTORY_DOWNLOADS}/$DOWNLOAD_SUBDIR",
        )
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(treeUri, DocumentsContract.Document.MIME_TYPE_DIR)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    }

    // ---------------------------------------------------------------- internals

    private fun extractRoot(): File = File(context.filesDir, EXTRACT_DIR)

    private fun folderName(label: String, version: String, packageName: String): String {
        val safeLabel = com.yunlu.kongjian.core.rules.CleanRules.safeFileName(label, packageName)
        val safeVersion = com.yunlu.kongjian.core.rules.CleanRules.safeFileName(version, "unknown")
        return "$safeLabel-$safeVersion-${Integer.toHexString(packageName.hashCode())}"
    }

    private fun uriFor(file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.$FILE_PROVIDER_SUFFIX", file)

    companion object {
        const val MIME_APK = "application/vnd.android.package-archive"
        const val EXTRACT_DIR = "apk_extract"
        const val DOWNLOAD_SUBDIR = "云麓空间"
        const val FILE_PROVIDER_SUFFIX = "fileprovider"
    }
}

/** Outcome of publishing an extracted bundle to the public Download collection. */
data class SaveResult(val count: Int = 0, val uri: Uri? = null, val error: String? = null) {
    val success: Boolean get() = error == null && count > 0
}

/** Metadata of an APK already sitting in the extraction dir. */
data class ExtractedApkInfo(
    val apkFile: File? = null,
    val packageName: String = "",
    val versionName: String = "",
    val sizeBytes: Long = 0L,
    val modifiedAt: Long = 0L,
    val signatures: List<com.yunlu.kongjian.core.model.SignatureInfo> = emptyList(),
) {
    /** Text appended into the ZIP as 校验.txt. */
    fun checksumText(): String = buildString {
        appendLine("包名: ").appendLine(packageName.ifBlank { "-" })
        appendLine("版本: ").appendLine(versionName.ifBlank { "-" })
        appendLine("APK: ").appendLine(apkFile?.name ?: "-")
        appendLine("大小: ").appendLine("$sizeBytes 字节")
        signatures.firstOrNull()?.let {
            appendLine("证书主体: ").appendLine(it.subject)
            appendLine("证书 SHA-256: ").appendLine(it.sha256)
            appendLine("证书 SHA-1: ").appendLine(it.sha1)
        }
        appendLine("导出时间: ").appendLine(
            java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
                .format(java.util.Date())
        )
    }
}