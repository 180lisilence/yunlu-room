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
import com.yunlu.kongjian.core.AppLinks
import com.yunlu.kongjian.core.rules.UpdateRules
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
    /** Manifest marked this build as mandatory: no "later" / "skip" escape. */
    val critical: Boolean = false,
    /** Alternative base URLs for the same APK, tried when the main host fails. */
    val mirrors: List<String> = emptyList(),
    /** One-line highlight shown at the top of the prompt (manifest `banner`). */
    val banner: String = "",
    /** True when the server revoked our current build and demands this one. */
    val revoked: Boolean = false,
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

    /** Epoch millis of the last successful manifest read, 0 when never checked. */
    fun lastCheckAt(): Long = prefs.getLong(KEY_LAST_CHECK, 0L)

    /** Version string the channel advertised last time (may equal ours). */
    fun lastRemoteVersion(): String = prefs.getString(KEY_LAST_REMOTE, "") ?: ""

    /** Version code the channel advertised last time, 0 when unknown. */
    fun lastRemoteCode(): Int = prefs.getInt(KEY_LAST_REMOTE_CODE, 0)

    /** "12-01 20:40" style stamp of the last check, empty when never checked. */
    fun lastCheckText(): String {
        val at = lastCheckAt()
        if (at <= 0L) return ""
        return java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.US)
            .format(java.util.Date(at))
    }

    /** Returns null when already up to date (or the version was skipped). */
    suspend fun check(force: Boolean = false): Result<UpdateInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val hit = loadManifest(force)
            val json = JSONObject(hit.body)
            val remoteCode = json.optInt("versionCode", 0)
            // Remember what the channel says even when there is nothing to install,
            // so the UI can show "已是最新（服务器 3.0.3.005）· 上次检查 12-01 20:40".
            prefs.edit()
                .putLong(KEY_LAST_CHECK, System.currentTimeMillis())
                .putString(KEY_LAST_REMOTE, json.optString("versionName").ifBlank { "unknown" })
                .putInt(KEY_LAST_REMOTE_CODE, remoteCode)
                .apply()
            if (!UpdateRules.isNewer(remoteCode, BuildConfig.VERSION_CODE)) {
                return@runCatching null
            }

            // Server-side revocation: our build is listed in `revoked`, so the
            // offer becomes mandatory and the skip flag is ignored.
            val revoked = isOurBuildRevoked(json)
            if (!revoked && remoteCode > 0 && remoteCode == ignoredVersionCode) {
                return@runCatching null
            }

            // Staged rollout: only the first N% of installs see this build.
            // Mandatory builds ignore the gate; rollout <= 0 or >= 100 means all.
            val critical = json.optBoolean("critical", false) || revoked
            val rollout = json.optInt("rollout", 100)
            if (!UpdateRules.passesRollout(critical, rollout, rolloutBucket())) {
                return@runCatching null
            }

            val versionName = json.optString("versionName").ifBlank { "unknown" }
            if (remoteCode == 0 &&
                !UpdateRules.isNewerByName(versionName, BuildConfig.VERSION_NAME)
            ) {
                return@runCatching null
            }

            val apkName = json.optString("apk")
            if (apkName.isBlank()) return@runCatching null
            // Point the primary download at whatever host actually answered:
            // if the manifest came from GitHub (Pages or raw), serve the APK from
            // the GitHub release asset instead of the own nginx, so losing the
            // server does not leave the client with a dead primary URL.
            val apkBase = apkBaseFor(hit.baseDir)
            val apkUrl = if (apkName.startsWith("http")) apkName else apkBase + apkName
            val notes = json.optString("note").ifBlank { json.optString("notes") }
            val mirrors = buildList {
                val arr = json.optJSONArray("mirror")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val base = arr.optString(i).trim().trimEnd('/')
                        if (base.isNotBlank()) add("$base/$apkName")
                    }
                }
                // Built-in fallbacks: the host that answered, the /yunlu2/ path
                // alias, and the GitHub release asset on a different host entirely.
                add(hit.baseDir + apkName)
                APK_DIRS.forEach { base -> add(base + apkName) }
            }.distinct().filter { it != apkUrl }
            UpdateInfo(
                versionCode = remoteCode,
                versionName = versionName,
                notes = notes,
                apkUrl = apkUrl,
                sizeBytes = json.optLong("size", 0L),
                sha256 = json.optString("sha256").trim().lowercase(),
                critical = critical,
                mirrors = mirrors,
                banner = json.optString("banner").trim(),
                revoked = revoked,
            ).also { rememberHistory(it) }
        }
    }

    /** True when the manifest lists our own versionCode under `revoked`. */
    private fun isOurBuildRevoked(json: JSONObject): Boolean {
        val arr = json.optJSONArray("revoked") ?: return false
        for (i in 0 until arr.length()) {
            if (arr.optInt(i, -1) == BuildConfig.VERSION_CODE) return true
        }
        return false
    }

    /** A manifest body plus the directory that actually served it. */
    private data class ManifestHit(val body: String, val baseDir: String)

    /** Reads the manifest for the current channel, with a 30-minute cache. */
    private fun loadManifest(force: Boolean): ManifestHit {
        if (!force) {
            val cachedAt = prefs.getLong(KEY_CACHE_TIME, 0L)
            val cached = prefs.getString(KEY_CACHE_JSON, null)
            if (cached != null && System.currentTimeMillis() - cachedAt < CACHE_MS) {
                val base = prefs.getString(KEY_CACHE_BASE, null) ?: MANIFEST_DIR
                return ManifestHit(cached, base)
            }
        }
        val name = if (channel == "beta") "version-beta.json" else "version.json"
        // Manifest is looked up on four hosts: the own nginx, its path alias,
        // the GitHub Pages site and raw.githubusercontent. Only the nginx one
        // is under our control, so losing it must not mean "no update entry".
        val candidates = MANIFEST_DIRS.map { it + name }
        var body: String? = null
        var servedBy = MANIFEST_DIR
        var lastError: Throwable? = null
        for (url in candidates) {
            try {
                val text = httpGet(url)
                if (text.isNotBlank()) {
                    body = text
                    servedBy = url.removeSuffix(name)
                    break
                }
            } catch (e: Throwable) {
                lastError = e
            }
        }
        val raw = body ?: throw (lastError ?: IllegalStateException("无法访问更新服务"))
        prefs.edit()
            .putString(KEY_CACHE_JSON, raw)
            .putString(KEY_CACHE_BASE, servedBy)
            .putLong(KEY_CACHE_TIME, System.currentTimeMillis())
            .apply()
        return ManifestHit(raw, servedBy)
    }

    /**
     * Download host for the APK. GitHub hosts (Pages / raw) carry only the
     * manifest, so their binary lives on the release asset instead.
     */
    private fun apkBaseFor(manifestBase: String): String = when {
        manifestBase.contains(HOST_GITHUB_PAGES) ||
            manifestBase.contains(HOST_GITHUB_RAW) -> RELEASE_DIR
        else -> manifestBase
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
            for (url in (listOf(info.apkUrl) + info.mirrors).distinct()) {
                repeat(MAX_RETRIES) { attempt ->
                    try {
                        fetchTo(url, info.sizeBytes, part, onProgress)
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
                // Switching mirror: a partial fetched from another host is useless.
                if (part.exists()) part.delete()
            }
            val failure = lastError ?: IllegalStateException("下载失败")
            recordFailure(info.versionName, failure)
            throw failure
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

    /** Stable 0..99 bucket per install, used by staged rollouts. */
    private fun rolloutBucket(): Int {
        val stored = prefs.getInt(KEY_ROLLOUT_BUCKET, -1)
        if (stored in 0..99) return stored
        val fresh = UpdateRules.clampBucket((0..99).random())
        prefs.edit().putInt(KEY_ROLLOUT_BUCKET, fresh).apply()
        return fresh
    }

    /** Last download failure, as "时间 · 版本 · 原因", for the settings diagnostics card. */
    fun lastFailure(): String? = prefs.getString(KEY_LAST_ERROR, null)

    fun clearFailure() {
        prefs.edit().remove(KEY_LAST_ERROR).apply()
    }

    /** Records why a download/install attempt failed, keeping only the newest entry. */
    fun recordFailure(versionName: String, error: Throwable) {
        val stamp = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.US)
            .format(java.util.Date())
        val reason = (error.message ?: error.javaClass.simpleName).take(160)
        prefs.edit().putString(KEY_LAST_ERROR, "$stamp · v$versionName · $reason").apply()
    }

    fun recordInstallBlocked(versionName: String) {
        recordFailure(versionName, IllegalStateException("未授权安装未知来源应用"))
    }

    // ---------------------------------------------------------------- internals

    private fun isComplete(file: File, info: UpdateInfo): Boolean {
        if (!file.exists()) return false
        if (info.sizeBytes > 0 && file.length() != info.sizeBytes) return false
        if (info.sha256.isBlank()) return info.sizeBytes > 0
        return sha256(file).equals(info.sha256, ignoreCase = true)
    }

    /** One HTTP attempt that appends to [part] using a Range request when possible. */
    private fun fetchTo(
        url: String,
        sizeBytes: Long,
        part: File,
        onProgress: (Int) -> Unit,
    ) {
        val existing = if (part.exists()) part.length() else 0L
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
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
                sizeBytes > 0 -> sizeBytes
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
            val buf = ByteArray(8192)
            val out = StringBuilder()
            var total = 0
            conn.inputStream.use { input ->
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > MAX_MANIFEST_BYTES) error("manifest 响应超出大小上限")
                    out.append(String(buf, 0, n, Charsets.UTF_8))
                }
            }
            return out.toString()
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        const val MANIFEST_DIR = AppLinks.MANIFEST_PRIMARY_DIR
        const val MANIFEST_URL = AppLinks.MANIFEST_URL

        /** nginx 同机的另一路径别名。 */
        private const val NGINX_ALIAS_DIR = "https://lizyi.asia/yunlu2/"

        /** Host markers used to tell the GitHub Pages / raw sources apart from our nginx. */
        private const val HOST_GITHUB_PAGES = "github.io"
        private const val HOST_GITHUB_RAW = "raw.githubusercontent.com"

        /**
         * Manifest hosts, tried in order. Two are our own nginx (same machine,
         * different path rules), two live on GitHub, so one datacenter outage
         * cannot take the update entry away entirely.
         */
        val MANIFEST_DIRS = listOf(
            MANIFEST_DIR,
            NGINX_ALIAS_DIR,
            AppLinks.WEBSITE_URL + "/",
            "https://raw.githubusercontent.com/${AppLinks.REPO_NAME}/main/docs/",
        )

        /**
         * APK hosts for the resumable download. The GitHub entry points at the
         * latest release asset with the same file name, so a fallback download
         * still passes the sha256 check in the manifest.
         */
        const val RELEASE_DIR = "https://github.com/${AppLinks.REPO_NAME}/releases/latest/download/"

        val APK_DIRS = listOf(
            MANIFEST_DIR,
            NGINX_ALIAS_DIR,
            RELEASE_DIR,
        )
        private const val PREFS = "yunlu_update_prefs"
        private const val KEY_IGNORED = "ignored_version_code"
        private const val KEY_WIFI_ONLY = "wifi_only"
        private const val KEY_CHANNEL = "update_channel"
        private const val KEY_HISTORY = "update_history"
        private const val KEY_CACHE_JSON = "manifest_cache"
        private const val KEY_CACHE_BASE = "manifest_cache_base"
        private const val KEY_CACHE_TIME = "manifest_cache_time"
        private const val KEY_LAST_ERROR = "last_error"

        /** Hard cap on the manifest JSON body so a bad source cannot exhaust memory. */
        private const val MAX_MANIFEST_BYTES = 256 * 1024
        private const val KEY_LAST_CHECK = "last_check_at"
        private const val KEY_LAST_REMOTE = "last_remote_version"
        private const val KEY_LAST_REMOTE_CODE = "last_remote_code"
        private const val KEY_ROLLOUT_BUCKET = "rollout_bucket"
        private const val MAX_RETRIES = 3
        private const val CACHE_MS = 30L * 60 * 1000
        private const val APK_HEADROOM = 20L * 1024 * 1024
    }
}
