package com.yunlu.kongjian.feature.clean

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yunlu.kongjian.data.AppRepository
import com.yunlu.kongjian.data.JunkItem
import com.yunlu.kongjian.data.JunkScanner
import com.yunlu.kongjian.data.MessengerKind
import com.yunlu.kongjian.data.shell.ShizukuBridge
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

enum class CleanSection {
    APP_DATA, UNINSTALL, BIG_FILE, WECHAT, QQ, DUPLICATE, EMPTY_DIR, RESIDUAL, ARCHIVE,
}

data class CleanAppRow(
    val packageName: String,
    val label: String,
    val bytes: Long,
    val daysUnused: Int?,
)

data class CleanState(
    val loading: Boolean = true,
    val scanning: Boolean = false,
    val totalBytes: Long = 0L,
    val freeBytes: Long = 0L,
    val junkBytes: Long = 0L,
    val appCacheBytes: Long = 0L,
    val appCacheRows: List<CleanAppRow> = emptyList(),
    val uninstallRows: List<CleanAppRow> = emptyList(),
    val bigFiles: List<JunkItem> = emptyList(),
    val wechatItems: List<JunkItem> = emptyList(),
    val qqItems: List<JunkItem> = emptyList(),
    val duplicateFiles: List<JunkItem> = emptyList(),
    val emptyDirs: List<JunkItem> = emptyList(),
    val residualDirs: List<JunkItem> = emptyList(),
    val archives: List<JunkItem> = emptyList(),
    val sharedAccess: Boolean = false,
    val message: String? = null,
) {
    val usedBytes: Long get() = (totalBytes - freeBytes).coerceAtLeast(0L)
    val usedFraction: Float
        get() = if (totalBytes <= 0L) 0f else usedBytes.toDouble().toFloat() / totalBytes

    val bigBytes: Long get() = bigFiles.sumOf { it.bytes }
    val wechatBytes: Long get() = wechatItems.sumOf { it.bytes }
    val qqBytes: Long get() = qqItems.sumOf { it.bytes }
    val uninstallBytes: Long get() = uninstallRows.sumOf { it.bytes }
    val duplicateBytes: Long get() = duplicateFiles.sumOf { it.bytes }
    val residualBytes: Long get() = residualDirs.sumOf { it.bytes }
    val archiveBytes: Long get() = archives.sumOf { it.bytes }
    val emptyDirCount: Int get() = emptyDirs.size

    /** What a full pass would reclaim: junk + big files + messenger copies + the new three. */
    val reclaimable: Long
        get() = junkBytes + bigBytes + wechatBytes + qqBytes +
            duplicateBytes + residualBytes + archiveBytes
}

@HiltViewModel
class SpaceCleanViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: AppRepository,
    private val scanner: JunkScanner,
    private val shizuku: ShizukuBridge,
) : ViewModel() {

    private val _state = MutableStateFlow(CleanState())
    val state: StateFlow<CleanState> = _state

    /** Paths the user ticked, shared across the two lists that allow selection. */
    private val selected = HashSet<String>()

    fun refresh() {
        viewModelScope.launch {
            _state.value = _state.value.copy(scanning = true, loading = true)
            val storage = withContext(Dispatchers.IO) {
                runCatching { repository.queryDeviceStorage() }.getOrNull()
            }
            val junk = withContext(Dispatchers.IO) {
                runCatching { scanner.scan() }.getOrDefault(emptyList())
            }
            val caches = withContext(Dispatchers.IO) {
                runCatching { repository.queryCachePerApp() }.getOrDefault(emptyMap())
            }
            val apps = withContext(Dispatchers.IO) {
                runCatching { repository.loadApps() }.getOrDefault(emptyList())
            }
            val sizes = withContext(Dispatchers.IO) {
                runCatching { repository.queryAllStorage() }.getOrDefault(emptyMap())
            }
            val usage = withContext(Dispatchers.IO) {
                runCatching { repository.queryUsageSince(30) }.getOrDefault(emptyMap())
            }
            val big = withContext(Dispatchers.IO) {
                runCatching { scanner.scanBigFiles() }.getOrDefault(emptyList())
            }
            val wechat = withContext(Dispatchers.IO) {
                runCatching { scanner.scanMessenger(MessengerKind.WECHAT) }.getOrDefault(emptyList())
            }
            val qq = withContext(Dispatchers.IO) {
                runCatching { scanner.scanMessenger(MessengerKind.QQ) }.getOrDefault(emptyList())
            }
            val installedPackages = apps.map { it.packageName }.toSet()
            val duplicates = withContext(Dispatchers.IO) {
                runCatching { scanner.scanDuplicates() }.getOrDefault(emptyList())
            }
            val emptyDirs = withContext(Dispatchers.IO) {
                runCatching { scanner.scanEmptyDirs() }.getOrDefault(emptyList())
            }
            val residuals = withContext(Dispatchers.IO) {
                runCatching { scanner.scanResiduals(installedPackages) }.getOrDefault(emptyList())
            }
            val archives = withContext(Dispatchers.IO) {
                runCatching { scanner.scanArchives() }.getOrDefault(emptyList())
            }

            val labels = apps.associate { it.packageName to it.label }
            val now = System.currentTimeMillis()
            val cacheRows = caches.entries
                .filter { it.key != context.packageName }
                .map { (pkg, bytes) ->
                    CleanAppRow(
                        packageName = pkg,
                        label = labels[pkg] ?: pkg,
                        bytes = bytes,
                        daysUnused = daysSince(usage[pkg]?.lastUsedTime, now),
                    )
                }
                .sortedByDescending { it.bytes }

            val uninstallRows = apps
                .filter { !it.isSystemApp && it.packageName != context.packageName }
                .map { app ->
                    CleanAppRow(
                        packageName = app.packageName,
                        label = app.label,
                        bytes = sizes[app.packageName] ?: 0L,
                        daysUnused = daysSince(usage[app.packageName]?.lastUsedTime, now),
                    )
                }
                .sortedByDescending { it.bytes }

            _state.value = CleanState(
                loading = false,
                scanning = false,
                totalBytes = storage?.totalBytes ?: 0L,
                freeBytes = storage?.freeBytes ?: 0L,
                junkBytes = junk.filter { it.checked }.sumOf { it.bytes },
                appCacheBytes = caches.values.sum(),
                appCacheRows = cacheRows,
                uninstallRows = uninstallRows,
                bigFiles = big,
                wechatItems = wechat,
                qqItems = qq,
                duplicateFiles = duplicates,
                emptyDirs = emptyDirs,
                residualDirs = residuals,
                archives = archives,
                sharedAccess = scanner.hasSharedAccess(),
                message = summarize(junk.size, big.size, wechat.size, qq.size),
            )
        }
    }

    private fun daysSince(lastUsed: Long?, now: Long): Int? {
        if (lastUsed == null || lastUsed <= 0L) return null
        return ((now - lastUsed) / (24 * 60 * 60 * 1000)).toInt()
    }

    private fun summarize(junk: Int, big: Int, wechat: Int, qq: Int): String {
        if (junk + big + wechat + qq == 0) return "没有扫到可以清理的内容"
        return "扫到 常规垃圾 $junk 项 · 大文件 $big 个 · 微信缓存 $wechat 项 · QQ 缓存 $qq 项"
    }

    fun toggle(path: String) {
        if (!selected.add(path)) selected.remove(path)
        val tick = { list: List<JunkItem> ->
            list.map { if (it.path == path) it.copy(checked = selected.contains(path)) else it }
        }
        val s = _state.value
        _state.value = s.copy(
            bigFiles = tick(s.bigFiles),
            wechatItems = tick(s.wechatItems),
            qqItems = tick(s.qqItems),
            duplicateFiles = tick(s.duplicateFiles),
            emptyDirs = tick(s.emptyDirs),
            residualDirs = tick(s.residualDirs),
            archives = tick(s.archives),
        )
    }

    fun selectedCount(section: CleanSection): Int = sectionItems(section).count { it.checked }

    fun selectedBytes(section: CleanSection): Long =
        sectionItems(section).filter { it.checked }.sumOf { it.bytes }

    private fun sectionItems(section: CleanSection): List<JunkItem> {
        val s = _state.value
        return when (section) {
            CleanSection.BIG_FILE -> s.bigFiles
            CleanSection.WECHAT -> s.wechatItems
            CleanSection.QQ -> s.qqItems
            CleanSection.DUPLICATE -> s.duplicateFiles
            CleanSection.EMPTY_DIR -> s.emptyDirs
            CleanSection.RESIDUAL -> s.residualDirs
            CleanSection.ARCHIVE -> s.archives
            else -> emptyList()
        }
    }

    /** Deletes the ticked rows of one section and rescans afterwards. */
    fun deleteSection(section: CleanSection) {
        val items = sectionItems(section).filter { it.checked }
        if (items.isEmpty()) {
            _state.value = _state.value.copy(message = "先勾选要清理的项目")
            return
        }
        viewModelScope.launch {
            _state.value = _state.value.copy(scanning = true)
            val (freed, ok, failed) = withContext(Dispatchers.IO) {
                runCatching { scanner.delete(items) }.getOrDefault(Triple(0L, 0, items.size))
            }
            items.forEach { selected.remove(it.path) }
            _state.value = _state.value.copy(
                scanning = false,
                message = "清理完成：删除 $ok 项" +
                    (if (failed > 0) "，$failed 项无权删除或被占用" else "") +
                    "，释放 ${mb(freed)}",
            )
            refresh()
        }
    }

    /**
     * "微信专清 / QQ 专清" one-tap path: everything found in that section is
     * deleted. Kept as a separate action because the button reads as
     * "clear all", and the per-item list is still there for careful users.
     */
    fun cleanMessenger(kind: MessengerKind) {
        val section = if (kind == MessengerKind.WECHAT) CleanSection.WECHAT else CleanSection.QQ
        val items = when (section) {
            CleanSection.WECHAT -> _state.value.wechatItems
            else -> _state.value.qqItems
        }
        if (items.isEmpty()) {
            _state.value = _state.value.copy(message = "没有找到${kind.title}可清理的缓存")
            return
        }
        viewModelScope.launch {
            _state.value = _state.value.copy(scanning = true)
            val (freed, ok, failed) = withContext(Dispatchers.IO) {
                runCatching { scanner.delete(items) }.getOrDefault(Triple(0L, 0, items.size))
            }
            _state.value = _state.value.copy(
                scanning = false,
                message = "${kind.title}完成：清理 $ok 项" +
                    (if (failed > 0) "，$failed 项失败" else "") +
                    "，释放 ${mb(freed)}",
            )
            refresh()
        }
    }

    /** Opens the system app-info page, where the user can clear data/cache. */
    fun openAppInfo(packageName: String) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData(Uri.parse("package:$packageName"))
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { _state.value = _state.value.copy(message = "打不开该应用的系统页面") }
    }

    /** Standard uninstall dialog; the system shows it and does the work. */
    fun uninstall(packageName: String) {
        val intent = repository.buildUninstallIntent(packageName)
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { _state.value = _state.value.copy(message = "无法唤起卸载界面") }
    }

    fun requestAccess() {
        val intent = if (android.os.Build.VERSION.SDK_INT >= 30) {
            Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:" + context.packageName),
            )
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData(Uri.parse("package:" + context.packageName))
        }
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { _state.value = _state.value.copy(message = "打不开系统授权页") }
    }

    /** Silent per-app cache clear, available only with Shizuku. */
    fun silentClearAll() {
        if (!shizuku.isReady) {
            _state.value = _state.value.copy(message = "Shizuku 未连接，只能逐个跳到系统页清理")
            return
        }
        viewModelScope.launch {
            _state.value = _state.value.copy(scanning = true)
            var ok = 0
            var failed = 0
            withContext(Dispatchers.IO) {
                _state.value.appCacheRows.forEach { row ->
                    val out = runCatching { shizuku.clearCache(row.packageName) }.getOrNull()
                    if (out != null) ok++ else failed++
                }
            }
            _state.value = _state.value.copy(
                scanning = false,
                message = "静默清理完成：成功 $ok 个" + (if (failed > 0) "，失败 $failed 个" else ""),
            )
            refresh()
        }
    }

    fun clearMessage() {
        _state.value = _state.value.copy(message = null)
    }

    private fun mb(bytes: Long): String = when {
        bytes >= 1024L * 1024 * 1024 -> "%.2f GB".format(bytes.toDouble() / 1024 / 1024 / 1024)
        bytes >= 1024L * 1024 -> "%.1f MB".format(bytes.toDouble() / 1024 / 1024)
        bytes > 0 -> "${bytes / 1024} KB"
        else -> "0 B"
    }
}
