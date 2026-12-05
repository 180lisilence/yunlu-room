package com.yunlu.kongjian.feature.clean

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import com.yunlu.kongjian.BuildConfig
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yunlu.kongjian.core.model.AppInfo
import com.yunlu.kongjian.core.model.DeviceStorage
import com.yunlu.kongjian.core.model.UsageInfo
import com.yunlu.kongjian.data.AppRepository
import com.yunlu.kongjian.data.CleanLog
import com.yunlu.kongjian.data.CleanRecord
import com.yunlu.kongjian.data.JunkItem
import com.yunlu.kongjian.data.JunkScanner
import com.yunlu.kongjian.data.JunkTrash
import com.yunlu.kongjian.data.MessengerKind
import com.yunlu.kongjian.data.SafeStore
import com.yunlu.kongjian.data.TrashEntry
import com.yunlu.kongjian.data.shell.ShizukuBridge
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import javax.inject.Inject

enum class CleanSection {
    APP_DATA, UNINSTALL, BIG_FILE, WECHAT, QQ, DUPLICATE, EMPTY_DIR, RESIDUAL, ARCHIVE,
    TRASH, LOG, WHITELIST,
}

data class CleanAppRow(
    val packageName: String,
    val label: String,
    val bytes: Long,
    val daysUnused: Int?,
)

/** What the confirmation sheet is about to do, shown before anything moves. */
data class PendingClean(
    val section: CleanSection,
    val count: Int,
    val bytes: Long,
    val paths: List<String>,
)

data class CleanState(
    val loading: Boolean = true,
    val scanning: Boolean = false,
    /** Current step of the scan pipeline, e.g. "重复文件 4/9". Null when idle. */
    val scanStage: String? = null,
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
    val enhanced: Boolean = false,
    val introVisible: Boolean = false,
    val whitelist: List<String> = emptyList(),
    val trash: List<TrashEntry> = emptyList(),
    val trashBytes: Long = 0L,
    val logs: List<CleanRecord> = emptyList(),
    val pending: PendingClean? = null,
    val canUndo: Boolean = false,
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

    /** Junk totals only make sense once enhanced scans are allowed to run. */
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
    private val safeStore: SafeStore,
    private val trash: JunkTrash,
    private val cleanLog: CleanLog,
) : ViewModel() {

    private val _state = MutableStateFlow(CleanState())
    val state: StateFlow<CleanState> = _state

    /** Paths the user ticked, shared across every list that allows selection. */
    private val selected = HashSet<String>()

    private companion object {
        const val TAG = "YunluScan"

        /** Per-step ceiling; a stuck folder costs one step, not the whole scan. */
        const val STEP_TIMEOUT_MS = 45_000L
    }

    /**
     * One scan step with a visible stage label, a hard timeout and a timing log.
     * The timeout matters: a single pathological folder (a 20k-file cache dir, a
     * broken FUSE mount) used to leave the sheet spinning forever.
     */
    private suspend fun <T> step(stage: String, fallback: T, block: suspend () -> T): T {
        _state.value = _state.value.copy(scanStage = stage)
        val started = SystemClock.elapsedRealtime()
        val value = withContext(Dispatchers.IO) {
            runCatching { withTimeout(STEP_TIMEOUT_MS) { block() } }.getOrDefault(fallback)
        }
        val took = SystemClock.elapsedRealtime() - started
        val count = when (value) {
            is Collection<*> -> " n=${value.size}"
            is Map<*, *> -> " n=${value.size}"
            else -> ""
        }
        if (BuildConfig.DEBUG) Log.i(TAG, "$stage ${took}ms$count")
        return value
    }

    /**
     * [preserveMessage] keeps an action's own feedback line ("已清理 N 项…")
     * instead of replacing it with the usual scan summary — otherwise the result
     * of a delete or an undo would be wiped by the rescan that follows it.
     */
    fun refresh(preserveMessage: Boolean = false) {
        viewModelScope.launch {
            val keptMessage = if (preserveMessage) _state.value.message else null
            _state.value = _state.value.copy(scanning = true, loading = true, scanStage = "准备中 0/9")
            val enhanced = safeStore.enhanced
            val hasAccess = scanner.hasSharedAccess()

            val storage = step<DeviceStorage?>("读取空间 1/9", null) {
                repository.queryDeviceStorage()
            }
            // Sweeping stale trash on every open keeps the 7-day promise honest
            // without a background job.
            withContext(Dispatchers.IO) { runCatching { trash.purgeOlderThan() } }

            val junk = if (enhanced && hasAccess) {
                step("垃圾文件 2/9", emptyList<JunkItem>()) { safeStore.filter(scanner.scan()) }
            } else {
                emptyList()
            }
            val caches = step("应用缓存 3/9", emptyMap<String, Long>()) {
                repository.queryCachePerApp()
            }
            val apps = step("应用列表 4/9", emptyList<AppInfo>()) { repository.loadApps() }
            val sizes = step("应用占用 5/9", emptyMap<String, Long>()) {
                repository.queryAllStorage()
            }
            val usage = step("使用记录 6/9", emptyMap<String, UsageInfo>()) {
                repository.queryUsageSince(30)
            }
            val big = if (enhanced && hasAccess) {
                step("大文件 7/9", emptyList<JunkItem>()) { safeStore.filter(scanner.scanBigFiles()) }
            } else {
                emptyList()
            }
            val wechat = if (enhanced && hasAccess) {
                step("微信专清", emptyList<JunkItem>()) {
                    safeStore.filter(scanner.scanMessenger(MessengerKind.WECHAT))
                }
            } else {
                emptyList()
            }
            val qq = if (enhanced && hasAccess) {
                step("QQ 专清", emptyList<JunkItem>()) {
                    safeStore.filter(scanner.scanMessenger(MessengerKind.QQ))
                }
            } else {
                emptyList()
            }
            val installedPackages = apps.map { it.packageName }.toSet()
            val duplicates = if (enhanced && hasAccess) {
                step("重复文件 8/9", emptyList<JunkItem>()) {
                    safeStore.filter(scanner.scanDuplicates())
                }
            } else {
                emptyList()
            }
            val emptyDirs = if (enhanced && hasAccess) {
                step("空文件夹 9/9", emptyList<JunkItem>()) {
                    safeStore.filter(scanner.scanEmptyDirs())
                }
            } else {
                emptyList()
            }
            val residuals = if (enhanced && hasAccess) {
                step("卸载残留", emptyList<JunkItem>()) {
                    safeStore.filter(scanner.scanResiduals(installedPackages))
                }
            } else {
                emptyList()
            }
            val archives = if (enhanced && hasAccess) {
                step("安装包归档", emptyList<JunkItem>()) {
                    safeStore.filter(scanner.scanArchives())
                }
            } else {
                emptyList()
            }
            val trashEntries = step("回收站", emptyList<TrashEntry>()) { trash.entries() }
            val records = step("清理记录", emptyList<CleanRecord>()) { cleanLog.list() }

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
                sharedAccess = hasAccess,
                enhanced = enhanced,
                introVisible = !safeStore.introSeen,
                whitelist = safeStore.whitelist(),
                trash = trashEntries,
                trashBytes = trashEntries.sumOf { it.bytes },
                logs = records,
                // "撤销最近一次" is only meaningful while something is still in
                // the trash: restoring a single entry empties it, and the log
                // line would otherwise keep offering an undo that cannot work.
                canUndo = records.isNotEmpty() && trashEntries.isNotEmpty(),
                message = keptMessage ?: if (enhanced && hasAccess) {
                    summarize(junk.size, big.size, wechat.size, qq.size)
                } else {
                    null
                },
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

    // ---- selection -------------------------------------------------------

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

    // ---- confirm / execute / undo ---------------------------------------

    /**
     * Step one of deleting: nothing is touched yet. The sheet shows how many
     * entries and how many bytes, plus the first few full paths, because a
     * cleaner that deletes on a single tap is one people stop trusting.
     */
    fun requestDelete(section: CleanSection) {
        val items = sectionItems(section).filter { it.checked }
        if (items.isEmpty()) {
            _state.value = _state.value.copy(message = "先勾选要清理的项目")
            return
        }
        _state.value = _state.value.copy(
            pending = PendingClean(
                section = section,
                count = items.size,
                bytes = items.sumOf { it.bytes },
                paths = items.map { it.path }.take(10),
            ),
        )
    }

    fun cancelDelete() {
        _state.value = _state.value.copy(pending = null)
    }

    /** Step two: move to trash (not unlink), record what moved, then rescan. */
    fun confirmDelete() {
        val pending = _state.value.pending ?: return
        val items = sectionItems(pending.section).filter { it.checked }
        if (items.isEmpty()) {
            _state.value = _state.value.copy(pending = null, message = "没有可清理的项目")
            return
        }
        viewModelScope.launch {
            _state.value = _state.value.copy(scanning = true, pending = null)
            val moved = withContext(Dispatchers.IO) {
                runCatching { trash.move(items, sectionTitle(pending.section)) }
                    .getOrDefault(emptyList())
            }
            items.forEach { selected.remove(it.path) }
            if (moved.isNotEmpty()) {
                val record = CleanRecord(
                    id = System.currentTimeMillis().toString(),
                    at = System.currentTimeMillis(),
                    source = sectionTitle(pending.section),
                    count = moved.size,
                    bytes = moved.sumOf { it.bytes },
                    paths = moved.map { it.originalPath },
                    entryIds = moved.map { it.id },
                )
                val freed = moved.sumOf { it.bytes }
                withContext(Dispatchers.IO) { runCatching { cleanLog.add(record) } }
                _state.value = _state.value.copy(
                    scanning = false,
                    message = "已清理 ${moved.size} 项，释放 ${mb(freed)}，可在回收站恢复（保留 7 天）",
                )
            } else {
                _state.value = _state.value.copy(
                    scanning = false,
                    message = "没有清理成功，可能路径已不存在或无权限",
                )
            }
            refresh(preserveMessage = true)
        }
    }

    /** Reverts the most recent pass by moving its entries back. */
    fun undoLast() {
        val record = _state.value.logs.firstOrNull() ?: return
        viewModelScope.launch {
            _state.value = _state.value.copy(scanning = true)
            val restored = withContext(Dispatchers.IO) {
                val entries = runCatching { trash.entries() }.getOrDefault(emptyList())
                var ok = 0
                for (id in record.entryIds) {
                    val entry = entries.firstOrNull { it.id == id } ?: continue
                    if (runCatching { trash.restore(entry) }.getOrDefault(false)) ok++
                }
                ok
            }
            withContext(Dispatchers.IO) { runCatching { cleanLog.remove(record.id) } }
            _state.value = _state.value.copy(
                scanning = false,
                message = if (restored > 0) {
                    "已恢复 $restored 项到原位置"
                } else {
                    "恢复失败，文件可能已被其他应用改动"
                },
            )
            refresh(preserveMessage = true)
        }
    }

    // ---- whitelist -------------------------------------------------------

    fun exclude(item: JunkItem) {
        safeStore.addExclude(item.path)
        selected.remove(item.path)
        _state.value = _state.value.copy(message = "已排除：${item.path}")
        refresh(preserveMessage = true)
    }

    fun removeExclude(path: String) {
        safeStore.removeExclude(path)
        _state.value = _state.value.copy(message = "已移出排除项，下次扫描会重新出现")
        refresh(preserveMessage = true)
    }

    fun clearExcludes() {
        safeStore.clearExcludes()
        _state.value = _state.value.copy(message = "排除项已全部移除")
        refresh(preserveMessage = true)
    }

    // ---- trash -----------------------------------------------------------

    fun restoreEntry(entry: TrashEntry) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { trash.restore(entry) }.getOrDefault(false)
            }
            _state.value = _state.value.copy(
                message = if (ok) "已恢复到原位置" else "恢复失败，原位置可能已被占用",
            )
            refresh(preserveMessage = true)
        }
    }

    fun purgeTrash() {
        viewModelScope.launch {
            _state.value = _state.value.copy(scanning = true)
            val freed = withContext(Dispatchers.IO) {
                runCatching { trash.purge() }.getOrDefault(0L)
            }
            _state.value = _state.value.copy(
                scanning = false,
                message = "回收站已清空，释放 ${mb(freed)}（不可恢复）",
            )
            refresh(preserveMessage = true)
        }
    }

    fun clearLog() {
        cleanLog.clear()
        _state.value = _state.value.copy(message = "清理记录已清空")
        refresh(preserveMessage = true)
    }

    // ---- tiering ---------------------------------------------------------

    /**
     * Enhanced mode is an explicit opt-in. Turning it on without the system
     * grant jumps to the permission page instead of silently doing nothing;
     * turning it off keeps the app usable in base mode.
     */
    fun setEnhanced(on: Boolean) {
        safeStore.enhanced = on
        if (on && !scanner.hasSharedAccess()) {
            requestAccess()
            _state.value = _state.value.copy(
                message = "开启增强模式需要「所有文件访问」权限，已跳到授权页",
            )
            refresh(preserveMessage = true)
            return
        }
        _state.value = _state.value.copy(
            message = if (on) "增强模式已开启" else "已切回基础模式，清理功能暂停",
        )
        refresh(preserveMessage = true)
    }

    fun dismissIntro() {
        safeStore.introSeen = true
        _state.value = _state.value.copy(introVisible = false)
    }

    // ---- app level actions ----------------------------------------------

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
        val intent = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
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
            refresh(preserveMessage = true)
        }
    }

    fun clearMessage() {
        _state.value = _state.value.copy(message = null)
    }

    private fun sectionTitle(section: CleanSection): String = when (section) {
        CleanSection.APP_DATA -> "应用数据"
        CleanSection.UNINSTALL -> "应用卸载"
        CleanSection.BIG_FILE -> "大文件清理"
        CleanSection.WECHAT -> "微信专清"
        CleanSection.QQ -> "QQ 专清"
        CleanSection.DUPLICATE -> "重复文件"
        CleanSection.EMPTY_DIR -> "空文件夹"
        CleanSection.RESIDUAL -> "卸载残留"
        CleanSection.ARCHIVE -> "安装包与压缩包"
        CleanSection.TRASH -> "回收站"
        CleanSection.LOG -> "清理记录"
        CleanSection.WHITELIST -> "排除项"
    }

    private fun mb(bytes: Long): String = when {
        bytes >= 1024L * 1024 * 1024 -> "%.2f GB".format(bytes.toDouble() / 1024 / 1024 / 1024)
        bytes >= 1024L * 1024 -> "%.1f MB".format(bytes.toDouble() / 1024 / 1024)
        bytes > 0 -> "${bytes / 1024} KB"
        else -> "0 B"
    }
}
