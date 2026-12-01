package com.yunlu.kongjian.data

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.yunlu.kongjian.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/** A newer build announced by the update channel. */
data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val notes: String,
    val apkUrl: String,
    val sizeBytes: Long,
    val sha256: String = "",
)

/** Raised when a download is blocked by the "Wi-Fi only" preference. */
class WifiOnlyBlockedException :
    Exception("已开启「仅 Wi-Fi 下载」，当前网络为移动数据")

/** Raised before downloading when the device lacks free space. */
class InsufficientSpaceException(requiredBytes: Long, availableBytes: Long) :
    Exception("存储空间不足：需要 ${requiredBytes / 1024 / 1024} MB，可用 ${availableBytes / 1024 / 1024} MB")

/**
 * In-app updater driven by a static manifest on the release host
 * `https://lizyi.asia/yunlu/version.json`:
 *
 * { "versionCode": 30004, "versionName": "3.0.0.004",
 *   "apk": "yunlu-space-3.0.0.004.apk", "size": 7170889,
 *   "sha256": "...", "note": "..." }
 *
 * Downloads support HTTP Range resuming (partial file kept as `*.part`),
 * SHA-256 verification and up to [MAX_RETRIES] automatic retries. The APK lands
 * in filesDir/apk_extract/update, which is already exposed by the FileProvider,
 * and is then handed to the system installer. Package replacement requires the
 * same signing certificate, guaranteed by the build chain signing with msll.jks.
 */
@Singleton
class Updater @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Version the user asked to skip; launch checks stay quiet for it. */
    var ignoredVersionCode: Int
        get() = prefs.getInt(KEY_IGNORED, 0)
        set(value) {
            prefs.edit().putInt(KEY_IGNORED, value).apply()
        }

    /** When true, the APK is only downloaded on an unmetered (Wi-Fi) network. */
    var wifiOnly: Boolean
        get() = prefs.getBoolean(KEY_WIFI_ONLY, false)
        set(value) {
            prefs.edit().putBoolean(KEY_WIFI_ONLY, value).apply()
        }

    /** "stable" (default) or "beta". Beta reads version-beta.json with a fallback. */
    var channel: String
        get() = prefs.getString(KEY_CHANNEL, "stable") ?: "stable"
        set(value) {
            prefs.edit().putString(KEY_CHANNEL, value).apply()
        }

    /** Records of builds this app has been offered, newest first (max 5). */
    fun updateHistory(): List<String> = runCatching {
        val raw = prefs.getString(KEY_HISTORY, null) ?: return emptyList()
        val array = JSONArray(raw)
        (0 until array.length()).map { array.getString(it) }
    }.getOrDefault(emptyList())

    private fun rememberHistory(info: UpdateInfo) {
        val entry = "v${info.versionName}（${info.versionCode}）"
        val kept = (updateHistory() - entry).take(4)
        val array = JSONArray()
        (listOf(entry) + kept).forEach { array.put(it) }
        prefs.edit().putString(KEY_HISTORY, array.toString()).apply()
    }

    fun isOnUnmeteredNetwork(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    /** Returns null when already up to date (or the version was skipped). */
    suspend fun check(force: Boolean = false): Result<UpdateInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val json = JSONObject(loadManifest(force))
            val remoteCode = json.optInt("versionCode", 0)
            if (remoteCode in 1..BuildConfig.VERSION_CODE) return@runCatching null
            if (remoteCode > 0 && remoteCode == ignoredVersionCode) return@runCatching null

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
            UpdateInfo(
                versionCode = remoteCode,
                versionName = versionName,
                notes = notes,
                apkUrl = apkUrl,
                sizeBytes = json.optLong("size", 0L),
                sha256 = json.optString("sha256").trim().lowercase(),
            ).also { rememberHistory(it) }
        }
    }

    /** Reads the manifest for the current channel, with a 30-minute cache. */
    private fun loadManifest(force: Boolean): String {
        if (!force) {
            val cachedAt = prefs.getLong(KEY_CACHE_TIME, 0L)
            val cached = prefs.getString(KEY_CACHE_JSON, null)
            if (cached != null && System.currentTimeMillis() - cachedAt < CACHE_MS) return cached
        }
        val body = if (channel == "beta") {
            // Beta channel may not exist yet; fall back to the stable manifest.
            runCatching { httpGet(MANIFEST_DIR + "version-beta.json") }
                .getOrElse { httpGet(MANIFEST_URL) }
        } else {
            httpGet(MANIFEST_URL)
        }
        prefs.edit()
            .putString(KEY_CACHE_JSON, body)
            .putLong(KEY_CACHE_TIME, System.currentTimeMillis())
            .apply()
        return body
    }

    /**
     * Download into filesDir/apk_extract/update, resuming a previous `*.part`
     * when the server honours Range requests. Throws [WifiOnlyBlockedException]
     * before touching the network when the Wi-Fi-only preference is on.
     */
    suspend fun download(info: UpdateInfo, onProgress: (Int) -> Unit): File =
        withContext(Dispatchers.IO) {
            if (wifiOnly && !isOnUnmeteredNetwork()) throw WifiOnlyBlockedException()

            val dir = File(context.filesDir, "${ApkExtractor.EXTRACT_DIR}/update").apply { mkdirs() }
            // Refuse early rather than failing at 99%: need the APK plus ~20% headroom.
            if (info.sizeBytes > 0) {
                val available = android.os.StatFs(dir.absolutePath).availableBytes
                val required = info.sizeBytes + info.sizeBytes / 5
                if (available < required + APK_HEADROOM) {
                    throw InsufficientSpaceException(required, available)
                }
            }
            val target = File(dir, "yunlu-space-v${info.versionName}.apk")
            val part = File(dir, "${target.name}.part")

            if (isComplete(target, info)) {
                onProgress(100)
                return@withContext target
            }
            target.delete()
            if (info.sizeBytes > 0 && part.length() > info.sizeBytes) part.delete()

            var lastError: Throwable? = null
            repeat(MAX_RETRIES) { attempt ->
                try {
                    fetchTo(info, part, onProgress)
                    val lengthOk = info.sizeBytes <= 0 || part.length() == info.sizeBytes
                    if (!lengthOk) error("下载不完整：${part.length()}/${info.sizeBytes} 字节")
                    if (info.sha256.isNotBlank()) {
                        val actual = sha256(part)
                        if (!actual.equals(info.sha256, ignoreCase = true)) {
                            // Corrupted/old partial: start over once, then fail.
                            part.delete()
                            if (attempt < MAX_RETRIES - 1) error("校验不通过，将重新下载")
                            error("安装包校验失败（sha256 不一致）")
                        }
                    }
                    if (!part.renameTo(target)) {
                        part.copyTo(target, overwrite = true); part.delete()
                    }
                    onProgress(100)
                    return@withContext target
                } catch (e: Throwable) {
                    lastError = e
                }
            }
            throw lastError ?: IllegalStateException("下载失败")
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

    private fun isComplete(file: File, info: UpdateInfo): Boolean {
        if (!file.exists()) return false
        if (info.sizeBytes > 0 && file.length() != info.sizeBytes) return false
        if (info.sha256.isBlank()) return info.sizeBytes > 0
        return sha256(file).equals(info.sha256, ignoreCase = true)
    }

    /** One HTTP attempt that appends to [part] using a Range request when possible. */
    private fun fetchTo(info: UpdateInfo, part: File, onProgress: (Int) -> Unit) {
        val existing = if (part.exists()) part.length() else 0L
        val conn = (URL(info.apkUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 30000
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/octet-stream")
            setRequestProperty("User-Agent", "yunlu-space-updater")
            if (existing > 0) setRequestProperty("Range", "bytes=$existing-")
        }
        try {
            conn.connect()
            val code = conn.responseCode
            if (code !in 200..299) error("HTTP $code")

            // 206 = server resumed; 200 = full body, so restart from zero.
            val append = code == HttpURLConnection.HTTP_PARTIAL && existing > 0
            if (!append && part.exists()) part.delete()

            val total = when {
                info.sizeBytes > 0 -> info.sizeBytes
                conn.contentLengthLong > 0 -> (if (append) existing else 0L) + conn.contentLengthLong
                else -> 0L
            }
            var copied = if (append) existing else 0L
            conn.inputStream.use { input ->
                java.io.FileOutputStream(part, append).use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n <= 0) break
                        out.write(buffer, 0, n)
                        copied += n
                        if (total > 0) {
                            onProgress(((copied * 100L) / total).toInt().coerceIn(0, 100))
                        }
                    }
                    out.flush()
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n <= 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { String.format("%02x", it) }
    }

    private fun httpGet(url: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 12000
            readTimeout = 15000
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/json")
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

    /** Numeric segment comparison, e.g. "3.0.0.004" > "3.0.0.003". */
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
        private const val PREFS = "yunlu_update_prefs"
        private const val KEY_IGNORED = "ignored_version_code"
        private const val KEY_WIFI_ONLY = "wifi_only"
        private const val KEY_CHANNEL = "update_channel"
        private const val KEY_HISTORY = "update_history"
        private const val KEY_CACHE_JSON = "manifest_cache"
        private const val KEY_CACHE_TIME = "manifest_cache_time"
        private const val MAX_RETRIES = 3
        private const val CACHE_MS = 30L * 60 * 1000
        private const val APK_HEADROOM = 20L * 1024 * 1024
    }
}
