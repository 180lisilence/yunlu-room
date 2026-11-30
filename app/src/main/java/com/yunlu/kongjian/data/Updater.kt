package com.yunlu.kongjian.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.yunlu.kongjian.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

/** A newer build announced by the update channel. */
data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val notes: String,
    val apkUrl: String,
    val sizeBytes: Long,
)

/**
 * In-app updater driven by a static manifest on the release host
 * `https://lizyi.asia/yunlu/version.json`:
 *
 * { "versionCode": 30002, "versionName": "3.0.0.002",
 *   "apk": "yunlu-space-3.0.0.002.apk", "note": "..." }
 *
 * The APK is downloaded into filesDir/apk_extract/update (already exposed by the
 * FileProvider) and then handed to the system installer. Package replacement
 * requires the same signing certificate, which the build chain guarantees by
 * signing every release with msll.jks.
 *
 * The APK must be signed with the uploaded key, otherwise Android refuses the
 * package replacement; the build chain signs with `msll.jks` for that reason.
 */
@Singleton
class Updater @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    /** Returns null when already up to date. */
    suspend fun check(): Result<UpdateInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val json = JSONObject(httpGet(MANIFEST_URL))
            val remoteCode = json.optInt("versionCode", 0)
            if (remoteCode in 1..BuildConfig.VERSION_CODE) return@runCatching null

            val versionName = json.optString("versionName").ifBlank { "unknown" }
            if (remoteCode == 0 &&
                compareVersion(versionName, BuildConfig.VERSION_NAME) <= 0
            ) {
                return@runCatching null
            }

            val apkName = json.optString("apk")
            if (apkName.isBlank()) return@runCatching null
            val apkUrl = if (apkName.startsWith("http")) apkName else MANIFEST_DIR + apkName
            val notes = json.optString("note").ifBlank { json.optString("notes") }
            UpdateInfo(remoteCode, versionName, notes, apkUrl, json.optLong("size", 0L))
        }
    }

    /** Download into filesDir/apk_extract/update so FileProvider can serve it. */
    suspend fun download(info: UpdateInfo, onProgress: (Int) -> Unit): File =
        withContext(Dispatchers.IO) {
            val dir = File(context.filesDir, "${ApkExtractor.EXTRACT_DIR}/update").apply { mkdirs() }
            val target = File(dir, "yunlu-space-v${info.versionName}.apk")
            if (target.exists() && info.sizeBytes > 0 && target.length() == info.sizeBytes) {
                onProgress(100)
                return@withContext target
            }
            target.delete()

            val conn = (URL(info.apkUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 30000
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/octet-stream")
            }
            try {
                conn.connect()
                val code = conn.responseCode
                if (code !in 200..299) error("HTTP $code")
                val total = conn.contentLengthLong.takeIf { it > 0 } ?: info.sizeBytes
                conn.inputStream.use { input ->
                    target.outputStream().use { out ->
                        val buffer = ByteArray(64 * 1024)
                        var copied = 0L
                        while (true) {
                            val n = input.read(buffer)
                            if (n <= 0) break
                            out.write(buffer, 0, n)
                            copied += n
                            if (total > 0) onProgress(((copied * 100L) / total).toInt().coerceIn(0, 100))
                        }
                    }
                }
                onProgress(100)
                target
            } catch (t: Throwable) {
                target.delete()
                throw t
            } finally {
                conn.disconnect()
            }
        }

    fun installIntent(apk: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.${ApkExtractor.FILE_PROVIDER_SUFFIX}",
            apk,
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, ApkExtractor.MIME_APK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    /** False when the user has not yet allowed this app to install unknown packages. */
    fun canInstallPackages(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            context.packageManager.canRequestPackageInstalls()

    fun unknownSourcesSettingsIntent(): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    // ---------------------------------------------------------------- internals

    private fun httpGet(url: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 12000
            readTimeout = 15000
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "yunlu-space-updater")
        }
        try {
            conn.connect()
            val code = conn.responseCode
            if (code !in 200..299) error("HTTP $code")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    /** Numeric segment comparison, e.g. "3.0.0.002" > "3.0.0.001". */
    private fun compareVersion(a: String, b: String): Int {
        val left = a.split('.').map { it.toIntOrNull() ?: 0 }
        val right = b.split('.').map { it.toIntOrNull() ?: 0 }
        val size = maxOf(left.size, right.size)
        for (i in 0 until size) {
            val x = left.getOrElse(i) { 0 }
            val y = right.getOrElse(i) { 0 }
            if (x != y) return if (x > y) 1 else -1
        }
        return 0
    }

    companion object {
        const val MANIFEST_DIR = "https://lizyi.asia/yunlu/"
        const val MANIFEST_URL = MANIFEST_DIR + "version.json"
    }
}
