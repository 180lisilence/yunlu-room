@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.yunlu.kongjian.data

import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.net.Uri
import android.app.AppOpsManager
import android.app.usage.StorageStatsManager
import android.app.usage.UsageStatsManager
import android.os.Build
import android.os.Environment
import android.os.Process
import android.os.storage.StorageManager
import android.provider.MediaStore
import android.util.Log
import com.yunlu.kongjian.BuildConfig
import com.yunlu.kongjian.core.model.AppDetail
import com.yunlu.kongjian.core.model.DeviceStorage
import com.yunlu.kongjian.core.model.IDLE_THRESHOLD_MS
import com.yunlu.kongjian.core.model.StorageUsage
import com.yunlu.kongjian.core.model.UsageInfo
import java.util.concurrent.ConcurrentHashMap
import com.yunlu.kongjian.core.model.AppInfo
import com.yunlu.kongjian.core.model.DANGEROUS_PERMISSIONS
import com.yunlu.kongjian.core.model.PermissionInfo
import com.yunlu.kongjian.core.model.SignatureInfo
import com.yunlu.kongjian.core.model.BackupEntry
import com.yunlu.kongjian.core.model.BackupDiff
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Single source of truth for installed-app data.
 *
 * Responsibilities:
 *  - Query PackageManager for the app list / app details.
 *  - Emit change events when packages are added / removed / replaced.
 *  - Build Intents for uninstall / settings / launch actions.
 *
 * Privileged backends (Shizuku / Root) plug in later behind an interface;
 * V0.1 is the plain, permission-less-API implementation.
 */
@Singleton
class AppRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val packageManager: PackageManager = context.packageManager

    private val _appChanges = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Emits whenever the installed-app set may have changed. */
    val appChanges: SharedFlow<Unit> = _appChanges.asSharedFlow()

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_PACKAGE_ADDED,
                Intent.ACTION_PACKAGE_REMOVED,
                Intent.ACTION_PACKAGE_REPLACED,
                -> _appChanges.tryEmit(Unit)
            }
        }
    }

    init {
        // Register the package-change receiver defensively: on some ROMs a
        // receiver registration exception would otherwise crash the whole
        // process at startup. The feature (auto-refresh) degrades gracefully.
        try {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addAction(Intent.ACTION_PACKAGE_REPLACED)
                addDataScheme("package")
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                // These broadcasts only ever come from the system.
                context.registerReceiver(packageReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                context.registerReceiver(packageReceiver, filter)
            }
        } catch (_: Throwable) {
            // Auto-refresh silently disabled on this device; list still works.
        }
    }

    // ---------------------------------------------------------------- queries

    /**
     * Load all installed apps in a single PackageManager call.
     *
     * Icons are rasterized on a bounded parallel IO dispatcher (16 lanes) so a
     * phone with hundreds of apps loads in seconds instead of tens of seconds.
     * Each package is isolated in its own try/catch: one bad icon must never
     * block the whole list (that previously left the UI stuck on the loading
     * spinner forever).
     */
    suspend fun loadApps(): List<AppInfo> = withContext(Dispatchers.IO) {
        val packages = packageManager.getInstalledPackages(0)
        coroutineScope {
            val bounded = Dispatchers.IO.limitedParallelism(16)
            packages.map { packageInfo -> async(bounded) { loadOneApp(packageInfo) } }
                .mapNotNull { it.await() }
        }
    }

    private fun loadOneApp(packageInfo: PackageInfo): AppInfo? = try {
        val appInfo = packageInfo.applicationInfo ?: return null
        val apkFile = appInfo.sourceDir?.let { java.io.File(it) }
        val label = packageManager.getApplicationLabel(appInfo).toString()
        AppInfo(
            packageName = packageInfo.packageName,
            label = label,
            icon = iconFor(appInfo, packageInfo.packageName),
            versionName = packageInfo.versionName ?: "-",
            versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                packageInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                packageInfo.versionCode.toLong()
            },
            isSystemApp = appInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0,
            enabled = appInfo.enabled,
            firstInstallTime = packageInfo.firstInstallTime,
            lastUpdateTime = packageInfo.lastUpdateTime,
            apkSizeBytes = apkFile?.length() ?: 0L,
            targetSdk = appInfo.targetSdkVersion,
            minSdk = appInfo.minSdkVersion,
            pinyin = com.yunlu.kongjian.core.util.Pinyin.full(label),
            pinyinInitials = com.yunlu.kongjian.core.util.Pinyin.initials(label),
        )
    } catch (_: Exception) {
        null
    }

    /** Load full detail (permissions, installer, paths) for one package. */
    suspend fun loadAppDetail(packageName: String): AppDetail? = withContext(Dispatchers.IO) {
        val packageInfo: PackageInfo = runCatching {
            // Signing certs need their own flag; permissions need another one.
            val flag = PackageManager.GET_PERMISSIONS or if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                @Suppress("DEPRECATION")
                PackageManager.GET_SIGNATURES
            }
            packageManager.getPackageInfo(packageName, flag)
        }.getOrNull() ?: return@withContext null
        val appInfo = packageInfo.applicationInfo ?: return@withContext null

        val requested = packageInfo.requestedPermissions ?: emptyArray()
        val flags = packageInfo.requestedPermissionsFlags ?: IntArray(0)
        val permissions = requested.mapIndexed { index, name ->
            val granted = flags.getOrElse(index) { 0 } and
                PackageInfo.REQUESTED_PERMISSION_GRANTED != 0
            PermissionInfo(
                name = name,
                granted = granted,
                dangerous = name in DANGEROUS_PERMISSIONS,
            )
        }.sortedWith(
            compareByDescending<PermissionInfo> { it.dangerous }.thenBy { it.name }
        )

        val apkFile = appInfo.sourceDir?.let { java.io.File(it) }
        AppDetail(
            info = AppInfo(
                packageName = packageInfo.packageName,
                label = packageManager.getApplicationLabel(appInfo).toString(),
                icon = iconFor(appInfo, packageInfo.packageName),
                versionName = packageInfo.versionName ?: "-",
                versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    packageInfo.longVersionCode
                } else {
                    @Suppress("DEPRECATION")
                    packageInfo.versionCode.toLong()
                },
                isSystemApp = appInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                enabled = appInfo.enabled,
                firstInstallTime = packageInfo.firstInstallTime,
                lastUpdateTime = packageInfo.lastUpdateTime,
                apkSizeBytes = apkFile?.length() ?: 0L,
                targetSdk = appInfo.targetSdkVersion,
                minSdk = appInfo.minSdkVersion,
            ),
            installerPackage = readInstallerPackageName(packageName),
            sourceDir = appInfo.sourceDir ?: "-",
            permissions = permissions,
            signatures = readSignatures(packageInfo),
        )
    }

    /** Decode the APK signing certificates into readable fingerprints. */
    private fun readSignatures(packageInfo: PackageInfo): List<SignatureInfo> = try {
        @Suppress("DEPRECATION")
        val certs: Array<Signature> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            packageInfo.signingInfo?.apkContentsSigners ?: emptyArray()
        } else {
            packageInfo.signatures ?: emptyArray()
        }
        val factory = CertificateFactory.getInstance("X.509")
        certs.map { signature ->
            val der = signature.toByteArray()
            val cert = factory.generateCertificate(der.inputStream()) as X509Certificate
            SignatureInfo(
                sha256 = digestHex("SHA-256", der),
                sha1 = digestHex("SHA-1", der),
                subject = cert.subjectDN.name,
                validFrom = cert.notBefore.time,
                validTo = cert.notAfter.time,
            )
        }.distinctBy { it.sha256 }
    } catch (_: Throwable) {
        emptyList()
    }

    private fun digestHex(algorithm: String, bytes: ByteArray): String {
        val digest = MessageDigest.getInstance(algorithm).digest(bytes)
        return digest.joinToString(":") { String.format("%02X", it) }
    }

    private fun readInstallerPackageName(packageName: String): String? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val source = packageManager.getInstallSourceInfo(packageName)
            source.installingPackageName ?: source.initiatingPackageName
        } else {
            @Suppress("DEPRECATION")
            packageManager.getInstallerPackageName(packageName)
        }
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    /** Soft-reference icon cache so repeated refreshes reuse the rasterized Bitmap instead of rebuilding it. */
    private val iconCache = ConcurrentHashMap<String, java.lang.ref.SoftReference<Bitmap>>()

    /** Resolve the launcher icon, reusing a cached Bitmap when it has not been reclaimed. */
    private fun iconFor(appInfo: ApplicationInfo, pkg: String): Bitmap? {
        iconCache[pkg]?.get()?.let { return it }
        val bitmap = runCatching {
            rasterizeIcon(packageManager.getApplicationIcon(appInfo))
        }.getOrNull()
        if (bitmap != null) iconCache[pkg] = java.lang.ref.SoftReference(bitmap)
        return bitmap
    }

    /** Rasterize a Drawable to a fixed-size Bitmap (IO-safe, never on main thread). */
    private fun rasterizeIcon(drawable: Drawable, sizePx: Int = 64): Bitmap? = try {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, sizePx, sizePx)
        drawable.draw(canvas)
        bitmap
    } catch (_: OutOfMemoryError) {
        null
    }

    // ---------------------------------------------------------- storage stats

    /**
     * In-memory 60s TTL cache keyed by package name. Storage queries are Binder
     * calls; caching keeps list/summary re-renders cheap and avoids re-hitting
     * [StorageStatsManager] on every recomposition.
     */
    private data class CachedStorage(val usage: StorageUsage, val ts: Long)
    private val storageCache = ConcurrentHashMap<String, CachedStorage>()
    private val storageCacheTtlMs = 60_000L

    /** Drop expired entries and, if over the cap, evict the least-recently-used ones. */
    private fun pruneStorageCache(now: Long) {
        val expired = storageCache.entries.filter { now - it.value.ts >= storageCacheTtlMs }.map { it.key }
        expired.forEach { storageCache.remove(it) }
        if (storageCache.size > STORAGE_CACHE_MAX) {
            val overflow = storageCache.size - STORAGE_CACHE_MAX
            storageCache.entries.sortedBy { it.value.ts }.take(overflow).map { it.key }
                .forEach { storageCache.remove(it) }
        }
    }

    private companion object {
        const val TAG = "YunluStorage"
        const val BACKUP_DIR = "applist-backup"
        const val BACKUP_FORMAT = "yunlu.applist"
        const val CATALOG_DIR = "applist-catalog"
        const val CATALOG_FORMAT = "yunlu.appcatalog"
        const val CATALOG_FORMAT_VERSION = 1
        const val STORAGE_CACHE_MAX = 500
    }

    /**
     * `StorageStats.getExternalCacheBytes()` only exists on API 31+. Calling it
     * unguarded threw `NoSuchMethodError` on Android 11 and below, and because
     * that call sat inside the per-package `runCatching`, every package silently
     * reported 0 B — the whole list and the summary read "0 B" on those devices.
     * Guard by version, and keep the fallback at 0 instead of failing.
     */
    private fun externalCacheBytesOf(stats: android.app.usage.StorageStats): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { stats.externalCacheBytes }.getOrDefault(0L)
        } else {
            0L
        }

    /**
     * Per-package storage breakdown for the detail page.
     *
     * Uses [StorageStatsManager.queryStatsForPackage]; on API 35 also pulls the
     * AOT artifact bytes via [android.app.usage.StorageStats.getAppBytesByDataType],
     * which is absent on lower versions (so [StorageUsage.aotBytes] is null).
     */
    suspend fun queryAppStorage(packageName: String): StorageUsage = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val cached = storageCache[packageName]
        if (cached != null && now - cached.ts < storageCacheTtlMs) {
            return@withContext cached.usage
        }
        val ssm = context.getSystemService(StorageStatsManager::class.java)
        val storageManager = context.getSystemService(StorageManager::class.java)
        val uuid = storageManager.getUuidForPath(context.filesDir)
        val stats = ssm.queryStatsForPackage(uuid, packageName, Process.myUserHandle())
        val usage = StorageUsage(
            appBytes = stats.appBytes,
            dataBytes = stats.dataBytes,
            cacheBytes = stats.cacheBytes,
            externalCacheBytes = externalCacheBytesOf(stats),
            // AOT artifact bytes require StorageStats.getAppBytesByDataType(
            //   APK_DATA_TYPE_FILE_TYPE_DEXOPT_ARTIFACT) which is API 35+ only and whose
            // static symbol does not resolve on this compile toolchain. The AOT row is
            // therefore hidden on every version for now; the field stays nullable and
            // the UI already guards it. Re-enable once verified on a real API 35 device.
            aotBytes = null,
        )
        pruneStorageCache(now)
        storageCache[packageName] = CachedStorage(usage, now)
        usage
    }

    /**
     * Footprint (total bytes) for every installed package, used to populate
     * [com.yunlu.kongjian.core.model.AppInfo.storageBytes] and the list
     * summary. Runs on a bounded parallel IO dispatcher; results are cached in
     * [storageCache] for 60s so the next refresh is instant.
     */
    suspend fun queryAllStorage(): Map<String, Long> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        pruneStorageCache(now)
        val ssm = context.getSystemService(StorageStatsManager::class.java)
        val storageManager = context.getSystemService(StorageManager::class.java)
        val uuid = storageManager.getUuidForPath(context.filesDir)
        val packages = packageManager.getInstalledPackages(0)
        val failures = java.util.concurrent.atomic.AtomicInteger(0)
        val total = java.util.concurrent.atomic.AtomicInteger(0)
        coroutineScope {
            val bounded = Dispatchers.IO.limitedParallelism(8)
            packages.map { pi ->
                async(bounded) {
                    val pkg = pi.packageName
                    val cached = storageCache[pkg]
                    if (cached != null && now - cached.ts < storageCacheTtlMs) {
                        pkg to cached.usage.totalBytes
                    } else {
                        total.incrementAndGet()
                        val value = runCatching {
                            val stats = ssm.queryStatsForPackage(uuid, pkg, Process.myUserHandle())
                            StorageUsage(
                                appBytes = stats.appBytes,
                                dataBytes = stats.dataBytes,
                                cacheBytes = stats.cacheBytes,
                                externalCacheBytes = externalCacheBytesOf(stats),
                                aotBytes = null,
                            ).also { storageCache[pkg] = CachedStorage(it, now) }
                                .totalBytes
                        }.onFailure { error ->
                            // Only the first failures are logged: a missing usage-
                        // stats AppOp fails for every package, and 200 identical
                            // stack traces would hide everything else.
                            if (failures.incrementAndGet() <= 3 && BuildConfig.DEBUG) {
                                Log.w(TAG, "queryStatsForPackage($pkg) failed", error)
                            }
                        }.getOrDefault(0L)
                        pkg to value
                    }
                }
            }.mapNotNull { it.await() }.toMap()
        }.also { result ->
            if (failures.get() > 0 && BuildConfig.DEBUG) {
                Log.w(TAG, "storage stats failed for ${failures.get()}/${total.get()} packages")
            }
        }
    }

    /**
     * Device-wide totals for the global storage page. Needs only
     * [android.Manifest.permission.QUERY_ALL_PACKAGES] (already declared).
     */
    suspend fun queryDeviceStorage(): DeviceStorage = withContext(Dispatchers.IO) {
        val ssm = context.getSystemService(StorageStatsManager::class.java)
        val storageManager = context.getSystemService(StorageManager::class.java)
        val uuid = storageManager.getUuidForPath(context.filesDir)
        DeviceStorage(
            totalBytes = runCatching { ssm.getTotalBytes(uuid) }.getOrDefault(0L),
            freeBytes = runCatching { ssm.getFreeBytes(uuid) }.getOrDefault(0L),
        )
    }

    /**
     * Sum of cache bytes across every package currently held in [storageCache].
     * Call only after [queryAllStorage] has populated the cache for this pass.
     */
    suspend fun queryCacheTotal(): Long = withContext(Dispatchers.IO) {
        storageCache.values.sumOf { it.usage.cacheBytes }
    }

    /**
     * Cache bytes per package, for the "app cache" tab of the boost page. Uses
     * [android.app.usage.StorageStatsManager], which the system gates behind the
     * usage-access AppOp. Entries that cannot be measured are dropped rather than
     * mapped to a sentinel: a "-1" here used to leak into the UI and read as
     * "no cache", so the distinction between "no permission" and "nothing to
     * clear" is now made explicitly by the caller through
     * [hasUsageStatsPermission] before this map is rendered.
     */
    suspend fun queryCachePerApp(): Map<String, Long> = withContext(Dispatchers.IO) {
        val pkgs = packageManager.getInstalledPackages(0).map { it.packageName }
        coroutineScope {
            val bounded = Dispatchers.IO.limitedParallelism(8)
            pkgs.map { pkg ->
                async(bounded) {
                    runCatching { queryAppStorage(pkg).cacheBytes }.getOrNull()?.let { pkg to it }
                }
            }.mapNotNull { it.await() }
                .filter { it.second > 0L }
                .toMap()
        }
    }

    /**
     * Last-resort footprint used when [queryAllStorage] cannot read anything:
     * APK size on disk per package. It is NOT the real footprint (no data, no
     * cache), so callers must flag it as an estimate instead of showing it as
     * the truth.
     */
    suspend fun queryApkSizes(): Map<String, Long> = withContext(Dispatchers.IO) {
        packageManager.getInstalledPackages(0).mapNotNull { pi ->
            val dir = runCatching { pi.applicationInfo?.sourceDir }.getOrNull() ?: return@mapNotNull null
            val len = runCatching { java.io.File(dir).length() }.getOrDefault(0L)
            if (len > 0L) pi.packageName to len else null
        }.toMap()
    }

    // ---------------------------------------------------------- usage stats

    /**
     * Whether the app can read usage stats. [android.Manifest.permission.PACKAGE_USAGE_STATS]
     * is a special (non-runtime) permission; the system holds it via AppOps, not
     * the normal runtime grant flow. Iron rule: when this returns false, callers
     * must HIDE the usage UI rather than treat a blank result as "zero usage"
     * (that would mislabel every app as idle).
     */
    fun hasUsageStatsPermission(): Boolean = try {
        val appOps = context.getSystemService(AppOpsManager::class.java)
        appOps.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName,
        ) == AppOpsManager.MODE_ALLOWED
    } catch (_: Throwable) {
        false
    }

    /**
     * Per-package usage for the last 30 days (last used, foreground time, launch
     * count) for every installed package. Returns an empty map when the
     * permission is not granted. [android.app.usage.UsageStats.getAppLaunchCount]
     * requires API 28+. Cached for [USAGE_CACHE_TTL_MS] because the detail page
     * and the list page both call this — a full 30-day query is expensive.
     */
    private val usageCache = ConcurrentHashMap<String, UsageInfo>()
    private var usageCacheAt = 0L

    suspend fun queryAllUsage(): Map<String, UsageInfo> = withContext(Dispatchers.IO) {
        if (!hasUsageStatsPermission()) return@withContext emptyMap()
        val now = System.currentTimeMillis()
        synchronized(usageCache) {
            if (now - usageCacheAt < usageCacheTtlMs && usageCache.isNotEmpty()) {
                return@withContext HashMap(usageCache)
            }
        }
        val usm = context.getSystemService(UsageStatsManager::class.java) ?: return@withContext emptyMap()
        val endTime = System.currentTimeMillis()
        val startTime = endTime - IDLE_THRESHOLD_MS
        val stats = runCatching {
            usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, startTime, endTime)
        }.getOrNull().orEmpty()
        val result = stats
            .filter { !it.packageName.isNullOrBlank() }
            .associate { s ->
                val launch = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    // getAppLaunchCount() is API 28+ but its static symbol is not
                    // exposed by this compileSdk's platform jar (same class of
                    // problem as the AOT constant). Resolve it reflectively so it
                    // still works at runtime on devices that do expose it.
                    runCatching {
                        s.javaClass.getMethod("getAppLaunchCount").invoke(s) as? Int
                    }.getOrNull() ?: 0
                } else {
                    0
                }
                s.packageName to UsageInfo(
                    lastUsedTime = s.lastTimeUsed,
                    totalForegroundMs = s.totalTimeInForeground,
                    launchCount = launch,
                    hasData = true,
                )
            }
        synchronized(usageCache) {
            usageCache.clear()
            usageCache.putAll(result)
            usageCacheAt = System.currentTimeMillis()
        }
        result
    }

    /**
     * Aggregated foreground time and launch counts over the last [days] days,
     * keyed by package name. Used by the weekly usage report.
     */
    suspend fun queryUsageSince(days: Int): Map<String, UsageInfo> = withContext(Dispatchers.IO) {
        if (!hasUsageStatsPermission()) return@withContext emptyMap()
        val usm = context.getSystemService(UsageStatsManager::class.java)
            ?: return@withContext emptyMap()
        val endTime = System.currentTimeMillis()
        val startTime = endTime - days.toLong() * 24 * 60 * 60 * 1000
        val stats = runCatching {
            usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, startTime, endTime)
        }.getOrNull().orEmpty()
        val merged = HashMap<String, UsageInfo>()
        stats.filter { !it.packageName.isNullOrBlank() }.forEach { s ->
            val launch = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                runCatching {
                    s.javaClass.getMethod("getAppLaunchCount").invoke(s) as? Int
                }.getOrNull() ?: 0
            } else {
                0
            }
            val prev = merged[s.packageName]
            merged[s.packageName] = UsageInfo(
                lastUsedTime = maxOf(prev?.lastUsedTime ?: 0L, s.lastTimeUsed),
                totalForegroundMs = (prev?.totalForegroundMs ?: 0L) + s.totalTimeInForeground,
                launchCount = (prev?.launchCount ?: 0) + launch,
                hasData = true,
            )
        }
        merged
    }

    // ---------------------------------------------------------------- actions

    /**
     * Intent for the system uninstall dialog. Result comes back through
     * EXTRA_RETURN_RESULT: RESULT_OK / RESULT_CANCELED / RESULT_FIRST_USER.
     * Uses ACTION_DELETE (the modern, non-deprecated equivalent of
     * ACTION_UNINSTALL_PACKAGE).
     */
    fun buildUninstallIntent(packageName: String): Intent =
        Intent(Intent.ACTION_DELETE).apply {
            data = Uri.parse("package:$packageName")
            putExtra(Intent.EXTRA_RETURN_RESULT, true)
        }

    fun buildAppSettingsIntent(packageName: String): Intent =
        Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:$packageName")
        }

    fun buildLaunchIntent(packageName: String): Intent? =
        packageManager.getLaunchIntentForPackage(packageName)

    // ----------------------------------------------------- privacy signals

    /**
     * Distinct known tracker/analytics family keys identified from the app's
     * own dex identifiers. Reuses [com.yunlu.kongjian.core.rules.TrackerRules];
     * returns an empty list when nothing matches or the APK cannot be read.
     */
    suspend fun trackerFamilies(packageName: String): List<String> = withContext(Dispatchers.IO) {
        val identifiers = readDexIdentifiers(packageName)
        com.yunlu.kongjian.core.rules.TrackerRules.groupByIdentifiers(identifiers).keys.toList()
    }

    /**
     * Count of sensitive background components (boot/wake receivers and
     * background services) that can launch the app without the user opening
     * it. Read-only; no permission beyond querying packages.
     */
    suspend fun backgroundComponentCount(packageName: String): Int = withContext(Dispatchers.IO) {
        runCatching {
            val info = packageManager.getPackageInfo(
                packageName,
                PackageManager.GET_RECEIVERS or PackageManager.GET_SERVICES or PackageManager.GET_PROVIDERS,
            )
            var count = 0
            // ActivityInfo 不暴露已注册的 intent-filter actions, so the wake
            // receiver check falls back to the component's class/name, which
            // conventionally carries boot / reboot / screen-on keywords.
            info.receivers?.forEach { receiver ->
                val name = (receiver.name ?: "").lowercase()
                if (com.yunlu.kongjian.core.rules.PrivacyScoreRules.isWakeComponentName(name)) count++
            }
            info.services?.forEach { _ -> count++ }
            info.providers?.forEach { _ -> count++ }
            count
        }.getOrDefault(0)
    }

    /**
     * Conservative identifier list pulled from the APK's classes.dex entries.
     * We cannot run a full dex parser here; the source file paths of the APK
     * and its declared class names give enough substrings to match the small
     * built-in tracker rule table.
     */
    private fun readDexIdentifiers(packageName: String): List<String> {
        val appInfo = runCatching {
            packageManager.getApplicationInfo(packageName, 0)
        }.getOrNull() ?: return emptyList()
        val source = appInfo.sourceDir ?: return emptyList()
        val labels = mutableSetOf<String>()
        runCatching {
            // Split the APK zip and pull class-name strings out of the dex
            // entries; entries are already lowercase package paths.
            java.util.zip.ZipFile(source).use { zip ->
                zip.entries().toList().asSequence()
                    .filter { it.name.startsWith("classes") && it.name.endsWith(".dex") }
                    .take(4)
                    .forEach { entry ->
                        zip.getInputStream(entry).use { input ->
                            val bytes = input.readBytes()
                            // ASCII/UTF-8 class path fragments only.
                            val text = String(bytes, Charsets.UTF_8)
                            TrackerRules_PATTERNS.forEach { frag ->
                                if (text.contains(frag, ignoreCase = true)) labels.add(frag)
                            }
                        }
                    }
            }
        }
        return labels.toList()
    }

    /** Fragments shared with [com.yunlu.kongjian.core.rules.TrackerRules] families. */
    private val TrackerRules_PATTERNS = listOf(
        "umeng", "umanalytics", "baidu.mobstat", "mtj.android", "ttma", "mt.a.tencent",
        "alibaba.mob", "umengcloud", "firebase.analytics", "google.firebase",
        "admob", "google.ads", "appsflyer", "sensorsdata", "geetest", "bugly",
    )

    /** 30s TTL for the usage cache: fresh enough for a detail-page revisit. */
    private val usageCacheTtlMs = 30_000L

    // ------------------------------------------------- app list backup / migrate

    /** 导出整份已装应用元信息为结构化 JSON 文件（存在本应用私有目录）。 */
    suspend fun exportAppList(entries: List<BackupEntry>): File = withContext(Dispatchers.IO) {
        val root = File(context.filesDir, BACKUP_DIR).apply { if (!exists()) mkdirs() }
        val arr = JSONArray()
        entries.forEach { e ->
            arr.put(
                JSONObject().apply {
                    put("packageName", e.packageName)
                    put("label", e.label)
                    put("versionName", e.versionName)
                    put("versionCode", e.versionCode)
                    put("installer", e.installer)
                    put("isSystemApp", e.isSystemApp)
                    put("targetSdk", e.targetSdk)
                    put("signatureSha256", e.signatureSha256)
                },
            )
        }
        val rootJson = JSONObject().apply {
            put("format", BACKUP_FORMAT)
            put("formatVersion", 1)
            put("exportedAt", System.currentTimeMillis())
            put("entries", arr)
        }
        val out = File(root, "applist-${System.currentTimeMillis()}.json")
        out.writeText(rootJson.toString(2), Charsets.UTF_8)
        out
    }

    /** 从 JSON 文件读回备份条目；格式不符时返回空列表由调用方提示。 */
    fun importAppList(file: File): List<BackupEntry> = runCatching {
        val root = JSONObject(file.readText(Charsets.UTF_8))
        val arr = root.optJSONArray("entries") ?: return@runCatching emptyList()
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            BackupEntry(
                packageName = o.getString("packageName"),
                label = o.optString("label", o.getString("packageName")),
                versionName = o.optString("versionName", "-"),
                versionCode = o.optLong("versionCode", 0L),
                installer = o.optString("installer").takeIf { it.isNotBlank() },
                isSystemApp = o.optBoolean("isSystemApp", false),
                targetSdk = o.optInt("targetSdk", 0),
                signatureSha256 = o.optString("signatureSha256").takeIf { it.isNotBlank() },
            )
        }
    }.getOrDefault(emptyList())

    /** 把备份条目与当前已装应用比对，返回差异（已装 / 落后 / 缺失 / 更新）。 */
    suspend fun compareBackup(backup: List<BackupEntry>): List<BackupDiff> = withContext(Dispatchers.IO) {
        val installed = packageManager.getInstalledPackages(0).associate { pi ->
            val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pi.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                pi.versionCode.toLong()
            }
            pi.packageName to code
        }
        com.yunlu.kongjian.core.model.compareBackup(backup, installed)
    }

    // ------------------------------------------------- app catalog export

    /**
     * Export the installed app set as a human-readable HTML report (primary
     * artifact, opened straight from the file manager) plus two JSON backups
     * (thirdparty / system). Everything is first written to private storage,
     * then published into the public Download/云麓空间 collection.
     */
    suspend fun exportAppCatalog(): AppCatalogExport = withContext(Dispatchers.IO) {
        val packages = packageManager.getInstalledPackages(0)
        val thirdparty = mutableListOf<CatalogApp>()
        val system = mutableListOf<CatalogApp>()
        packages.forEach { pi ->
            val ai = pi.applicationInfo ?: return@forEach
            val app = CatalogApp(
                label = runCatching { packageManager.getApplicationLabel(ai).toString() }
                    .getOrDefault(pi.packageName),
                packageName = pi.packageName,
                versionName = pi.versionName ?: "-",
                versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    pi.longVersionCode
                } else {
                    @Suppress("DEPRECATION")
                    pi.versionCode.toLong()
                },
                isSystemApp = ai.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                enabled = ai.enabled,
                installer = readInstallerPackageName(pi.packageName),
                targetSdk = ai.targetSdkVersion,
                minSdk = ai.minSdkVersion,
                firstInstallTime = pi.firstInstallTime,
                lastUpdateTime = pi.lastUpdateTime,
                apkSizeBytes = ai.sourceDir?.let { File(it).length() } ?: 0L,
            )
            if (app.isSystemApp) system.add(app) else thirdparty.add(app)
        }
        thirdparty.sortByDescending { it.apkSizeBytes }
        system.sortByDescending { it.apkSizeBytes }

        val ts = System.currentTimeMillis()
        val root = File(context.filesDir, CATALOG_DIR).apply { if (!exists()) mkdirs() }

        // JSON backups (machine-readable, kept for later import/analysis).
        val thirdpartyJson = JSONArray().apply { thirdparty.forEach { put(toJsonEntry(it)) } }
        val systemJson = JSONArray().apply { system.forEach { put(toJsonEntry(it)) } }
        val thirdpartyFile = File(root, "apps-thirdparty-$ts.json")
        val systemFile = File(root, "apps-system-$ts.json")
        thirdpartyFile.writeText(
            catalogRoot("thirdparty", thirdpartyJson, thirdparty.size).toString(2),
            Charsets.UTF_8,
        )
        systemFile.writeText(
            catalogRoot("system", systemJson, system.size).toString(2),
            Charsets.UTF_8,
        )

        // Human-readable HTML report (the artifact the user opens directly).
        val htmlFile = File(root, "应用清单-$ts.html")
        htmlFile.writeText(buildCatalogHtml(thirdparty, system, ts), Charsets.UTF_8)

        val published = listOf(htmlFile, thirdpartyFile, systemFile).count {
            publishCatalogFile(it)
        }
        AppCatalogExport(
            thirdpartyCount = thirdparty.size,
            systemCount = system.size,
            publishedToDownloads = published == 3,
            htmlFile = htmlFile,
            files = listOf(htmlFile, thirdpartyFile, systemFile),
        )
    }

    private data class CatalogApp(
        val label: String,
        val packageName: String,
        val versionName: String,
        val versionCode: Long,
        val isSystemApp: Boolean,
        val enabled: Boolean,
        val installer: String?,
        val targetSdk: Int,
        val minSdk: Int,
        val firstInstallTime: Long,
        val lastUpdateTime: Long,
        val apkSizeBytes: Long,
    )

    private fun toJsonEntry(app: CatalogApp): JSONObject = JSONObject().apply {
        put("packageName", app.packageName)
        put("label", app.label)
        put("versionName", app.versionName)
        put("versionCode", app.versionCode)
        put("isSystemApp", app.isSystemApp)
        put("enabled", app.enabled)
        put("installer", app.installer)
        put("targetSdk", app.targetSdk)
        put("minSdk", app.minSdk)
        put("firstInstallTime", app.firstInstallTime)
        put("lastUpdateTime", app.lastUpdateTime)
        put("apkSizeBytes", app.apkSizeBytes)
    }

    private fun catalogRoot(category: String, apps: JSONArray, count: Int): JSONObject = JSONObject().apply {
        put("format", CATALOG_FORMAT)
        put("formatVersion", CATALOG_FORMAT_VERSION)
        put("exportedAt", System.currentTimeMillis())
        put("category", category)
        put("count", count)
        put("apps", apps)
    }

    /** Publish one catalog file (HTML report or JSON backup) into the public Download/云麓空间 collection. */
    private fun publishCatalogFile(src: File): Boolean {
        val mime = if (src.name.endsWith(".html", ignoreCase = true)) {
            "text/html"
        } else {
            "application/json"
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, src.name)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(
                    MediaStore.Downloads.RELATIVE_PATH,
                    "${Environment.DIRECTORY_DOWNLOADS}/${ApkExtractor.DOWNLOAD_SUBDIR}",
                )
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
            return try {
                resolver.openOutputStream(uri)?.use { out ->
                    src.inputStream().use { input -> input.copyTo(out) }
                }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                true
            } catch (_: Exception) {
                resolver.delete(uri, null, null)
                false
            }
        }
        val dest = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            ApkExtractor.DOWNLOAD_SUBDIR,
        )
        if (!dest.exists() && !dest.mkdirs()) return false
        return runCatching { src.copyTo(File(dest, src.name), overwrite = true); true }
            .getOrDefault(false)
    }

    // ------------------------------------------------------ HTML report helpers

    private fun buildCatalogHtml(
        thirdparty: List<CatalogApp>,
        system: List<CatalogApp>,
        ts: Long,
    ): String {
        val tpSize = thirdparty.sumOf { it.apkSizeBytes }
        val sysSize = system.sumOf { it.apkSizeBytes }
        val exportedAt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(ts))
        val tpRows = thirdparty.joinToString("\n") { catalogRow(it) }
        val sysRows = system.joinToString("\n") { catalogRow(it) }
        return """<!doctype html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>手机应用清单</title>
<style>
:root{--bg:#f5f6f8;--card:#fff;--ink:#1c1e21;--sub:#6b7280;--line:#e5e7eb;--brand:#2563eb;}
*{box-sizing:border-box}
body{margin:0;padding:16px;background:var(--bg);color:var(--ink);font-family:-apple-system,"PingFang SC","Microsoft YaHei",sans-serif;line-height:1.5}
h1{font-size:20px;margin:0 0 4px}
.sub{color:var(--sub);font-size:13px;margin-bottom:16px}
.cards{display:flex;gap:12px;margin-bottom:20px}
.card{flex:1;background:var(--card);border:1px solid var(--line);border-radius:14px;padding:14px}
.card .n{font-size:22px;font-weight:700}
.card .t{color:var(--sub);font-size:13px;margin-top:2px}
.card .s{color:var(--brand);font-size:13px;margin-top:4px}
h2{font-size:16px;margin:24px 0 10px}
table{width:100%;border-collapse:collapse;background:var(--card);border:1px solid var(--line);border-radius:12px;overflow:hidden;font-size:13px}
th,td{padding:10px 8px;border-bottom:1px solid var(--line);text-align:left;vertical-align:top}
th{color:var(--sub);font-weight:600;background:#fafbfc}
tr:last-child td{border-bottom:none}
.name{font-weight:600}
.pkg{color:var(--sub);font-size:11px;font-weight:400;word-break:break-all}
.num{white-space:nowrap;text-align:right}
th.num{text-align:right}
.note{color:#b45309}
.foot{margin-top:24px;color:var(--sub);font-size:12px;line-height:1.7}
.foot li{margin:2px 0}
</style>
</head>
<body>
<h1>手机应用清单</h1>
<div class="sub">导出时间：$exportedAt · 由云麓空间生成</div>
<div class="cards">
  <div class="card"><div class="n">${thirdparty.size}</div><div class="t">自己安装的应用</div><div class="s">安装包合计 ${sizeText(tpSize)}</div></div>
  <div class="card"><div class="n">${system.size}</div><div class="t">系统预装应用</div><div class="s">安装包合计 ${sizeText(sysSize)}</div></div>
</div>
<h2>一、自己安装的应用（可卸载）</h2>
<table>
<thead><tr><th>应用</th><th>版本</th><th class="num">安装包大小</th><th>安装来源</th><th>安装时间</th><th>备注</th></tr></thead>
<tbody>
$tpRows
</tbody>
</table>
<h2>二、系统预装应用（一般不要动）</h2>
<table>
<thead><tr><th>应用</th><th>版本</th><th class="num">安装包大小</th><th>安装来源</th><th>安装时间</th><th>备注</th></tr></thead>
<tbody>
$sysRows
</tbody>
</table>
<div class="foot">
<ul>
<li>「安装包大小」是 APK 安装文件本身的体积，不等于在手机里实际占用的空间（实际占用还会包含缓存和数据，通常更大）。</li>
<li>自己安装的应用可以正常卸载；系统预装是出厂自带的底层组件，删除可能导致功能异常，一般只建议停用。</li>
<li>包名是应用在系统里的唯一编号，用来区分同名应用。</li>
<li>安装来源：vivo 应用商店 / 游戏中心为渠道下载；手动安装(APK)为安装包文件手动安装；ADB/命令行为电脑调试方式安装。</li>
</ul>
</div>
</body>
</html>"""
    }

    private fun catalogRow(app: CatalogApp): String {
        val note = if (!app.enabled) "已停用" else ""
        return """<tr><td class="name">${escapeHtml(app.label)}<div class="pkg">${escapeHtml(app.packageName)}</div></td><td>${escapeHtml(app.versionName)}</td><td class="num">${sizeText(app.apkSizeBytes)}</td><td>${escapeHtml(sourceLabel(app.installer))}</td><td>${dateText(app.firstInstallTime)}</td><td class="note">$note</td></tr>"""
    }

    private fun sizeText(bytes: Long): String {
        if (bytes <= 0) return "0 KB"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format(Locale.getDefault(), "%.1f KB", kb)
        return String.format(Locale.getDefault(), "%.1f MB", kb / 1024.0)
    }

    private fun dateText(ms: Long): String {
        if (ms <= 0) return "未知"
        val d = Date(ms)
        if (d.before(Date(946684800000L))) return "出厂/未知"
        return SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(d)
    }

    private fun sourceLabel(installer: String?): String = when (installer) {
        "com.bbk.appstore" -> "vivo 应用商店"
        "com.android.packageinstaller" -> "手动安装(APK)"
        "com.android.shell" -> "ADB/命令行"
        "com.vivo.game" -> "vivo 游戏中心"
        null -> "预装/未知"
        else -> installer
    }

    private fun escapeHtml(raw: String): String = raw
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
}

/** Result of the app-catalog export: one HTML report plus two JSON backups. */
data class AppCatalogExport(
    val thirdpartyCount: Int,
    val systemCount: Int,
    val publishedToDownloads: Boolean,
    val htmlFile: File?,
    val files: List<File>,
)
