package com.yunlu.kongjian.feature.boost

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yunlu.kongjian.data.AppRepository
import com.yunlu.kongjian.data.JunkItem
import com.yunlu.kongjian.data.CleanLog
import com.yunlu.kongjian.data.CleanRecord
import com.yunlu.kongjian.data.JunkScanner
import com.yunlu.kongjian.data.JunkTrash
import com.yunlu.kongjian.data.SafeStore
import com.yunlu.kongjian.data.shell.ShizukuBridge
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class MemoryState(
    val totalBytes: Long = 0L,
    val availBytes: Long = 0L,
    val lowMemory: Boolean = false,
) {
    val usedBytes: Long get() = (totalBytes - availBytes).coerceAtLeast(0L)
    val usedFraction: Float
        get() = if (totalBytes <= 0L) 0f else (usedBytes.toDouble() / totalBytes).toFloat()
}

/** One row of the per-app cache list. */
data class CacheRow(
    val packageName: String,
    val label: String,
    val cacheBytes: Long,
)

@HiltViewModel
class BoostViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: AppRepository,
    private val shizuku: ShizukuBridge,
    private val junkScanner: JunkScanner,
    private val safeStore: SafeStore,
    private val trash: JunkTrash,
    private val cleanLog: CleanLog,
) : ViewModel() {

    private val _memory = MutableStateFlow(MemoryState())
    val memory: StateFlow<MemoryState> = _memory

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy

    private val _junk = MutableStateFlow<List<JunkItem>>(emptyList())
    val junk: StateFlow<List<JunkItem>> = _junk

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning

    private val _cacheRows = MutableStateFlow<List<CacheRow>>(emptyList())
    val cacheRows: StateFlow<List<CacheRow>> = _cacheRows

    private val _cacheLoading = MutableStateFlow(false)
    val cacheLoading: StateFlow<Boolean> = _cacheLoading

    /** null = not measured yet; false = no usage-stats grant; true = readable. */
    private val _cacheReadable = MutableStateFlow<Boolean?>(null)
    val cacheReadable: StateFlow<Boolean?> = _cacheReadable

    private val _sharedAccess = MutableStateFlow(false)
    val sharedAccess: StateFlow<Boolean> = _sharedAccess

    private val _message = MutableStateFlow<String?>(null)
    val resultMessage: StateFlow<String?> = _message

    private val _reclaimed = MutableStateFlow(0L)
    val reclaimed: StateFlow<Long> = _reclaimed

    val shellReady: Boolean get() = shizuku.isReady

    init {
        viewModelScope.launch {
            while (isActive) {
                _memory.value = readMemory()
                delay(3000)
            }
        }
        _sharedAccess.value = junkScanner.hasSharedAccess()
        scanJunk()
    }

    private fun readMemory(): MemoryState = runCatching {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        MemoryState(
            totalBytes = info.totalMem,
            availBytes = info.availMem,
            lowMemory = info.lowMemory,
        )
    }.getOrDefault(MemoryState())

    // ------------------------------------------------------------- junk tab

    fun refreshAccessState() {
        _sharedAccess.value = junkScanner.hasSharedAccess()
    }

    /** Sends the user to the system page that grants "all files access". */
    fun requestSharedAccess() {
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
            .onFailure { _message.value = "打不开系统授权页，请在设置里手动找到本应用" }
    }

    fun scanJunk() {
        if (_scanning.value) return
        viewModelScope.launch {
            _scanning.value = true
            _sharedAccess.value = junkScanner.hasSharedAccess()
            val found = withContext(Dispatchers.IO) {
                runCatching { safeStore.filter(junkScanner.scan()) }.getOrDefault(emptyList())
            }
            _junk.value = found
            _scanning.value = false
            val total = found.filter { it.checked }.sumOf { it.bytes }
            _message.value = if (found.isEmpty()) {
                "没有找到可以清理的垃圾文件"
            } else {
                "扫描完成：${found.size} 项，可清理 ${mb(total)}"
            }
        }
    }

    fun toggleJunk(path: String) {
        _junk.value = _junk.value.map {
            if (it.path == path) it.copy(checked = !it.checked) else it
        }
    }

    /**
     * Moves the ticked entries into the shared trash instead of unlinking them,
     * so the 清理与加速 tab keeps the same "restorable for 7 days" promise as
     * the dedicated cleaning page.
     */
    fun deleteJunk() {
        if (_busy.value) return
        val selected = _junk.value.filter { it.checked }
        if (selected.isEmpty()) {
            _message.value = "先勾选要清理的项目"
            return
        }
        viewModelScope.launch {
            _busy.value = true
            _message.value = "正在清理…"
            val moved = withContext(Dispatchers.IO) {
                runCatching { trash.move(selected, "快速清理") }.getOrDefault(emptyList())
            }
            val freed = moved.sumOf { it.bytes }
            if (moved.isNotEmpty()) {
                val record = CleanRecord(
                    id = System.currentTimeMillis().toString(),
                    at = System.currentTimeMillis(),
                    source = "快速清理",
                    count = moved.size,
                    bytes = freed,
                    paths = moved.map { it.originalPath },
                    entryIds = moved.map { it.id },
                )
                withContext(Dispatchers.IO) { runCatching { cleanLog.add(record) } }
            }
            _reclaimed.value = freed
            _message.value = if (moved.isEmpty()) {
                "没有清理成功，可能路径已不存在或无权限"
            } else {
                "已清理 ${moved.size} 项，释放 ${mb(freed)}，可在回收站恢复（保留 7 天）"
            }
            _busy.value = false
            scanJunk()
        }
    }

    // ------------------------------------------------------------ cache tab

    fun loadCacheRows() {
        if (_cacheLoading.value) return
        viewModelScope.launch {
            _cacheLoading.value = true
            // Distinguish "no permission to read stats" from "there is really
            // nothing cached": both render as an empty list, but they need
            // different wording and different next steps.
            val canReadStats = repository.hasUsageStatsPermission()
            val rows = withContext(Dispatchers.IO) {
                val apps = runCatching { repository.loadApps() }.getOrDefault(emptyList())
                val caches = runCatching { repository.queryCachePerApp() }.getOrDefault(emptyMap())
                caches.entries
                    .filter { it.key != context.packageName }
                    .map { (pkg, bytes) ->
                        CacheRow(
                            packageName = pkg,
                            label = apps.firstOrNull { it.packageName == pkg }?.label ?: pkg,
                            cacheBytes = bytes,
                        )
                    }
                    .sortedByDescending { it.cacheBytes }
            }
            _cacheRows.value = rows
            _cacheLoading.value = false
            _cacheReadable.value = canReadStats
            // The empty state itself explains why there is nothing to show, so
            // only a successful listing produces a message here.
            _message.value = if (rows.isNotEmpty()) {
                "共 ${rows.size} 个应用有缓存，合计 ${mb(rows.sumOf { it.cacheBytes })}"
            } else {
                null
            }
        }
    }

    /** Opens the system app-info page where the user can clear that app's cache. */
    fun openAppStorage(packageName: String) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData(Uri.parse("package:$packageName"))
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { _message.value = "打不开该应用的系统页面" }
    }

    /** Shizuku-only path: silent clear for every user app in one pass. */
    fun silentClearAll() {
        if (_busy.value) return
        if (!shizuku.isReady) {
            _message.value = "Shizuku 未连接，只能逐个跳转手动清理"
            return
        }
        viewModelScope.launch {
            _busy.value = true
            _message.value = "正在静默清理缓存…"
            val apps = withContext(Dispatchers.IO) {
                runCatching { repository.loadApps() }.getOrDefault(emptyList())
                    .filter { !it.isSystemApp && it.packageName != context.packageName }
            }
            var ok = 0
            var failed = 0
            withContext(Dispatchers.IO) {
                apps.forEach { app ->
                    val out = runCatching { shizuku.clearCache(app.packageName) }.getOrNull()
                    if (out != null) ok++ else failed++
                }
            }
            _busy.value = false
            _message.value = "静默清理完成：成功 $ok 个" +
                (if (failed > 0) "，失败 $failed 个" else "")
            loadCacheRows()
        }
    }

    /** Shizuku-only path: kill background processes and trim caches. */
    fun boost() {
        if (_busy.value) return
        if (!shizuku.isReady) {
            _message.value = "Shizuku 未连接，无法结束后台进程"
            return
        }
        viewModelScope.launch {
            _busy.value = true
            _message.value = "正在结束后台进程…"
            val before = _memory.value.availBytes
            runCatching {
                withContext(Dispatchers.IO) {
                    shizuku.exec("am kill-all")
                    shizuku.exec("pm trim-caches 128G")
                }
            }
            delay(1200)
            _memory.value = readMemory()
            _busy.value = false
            val delta = _memory.value.availBytes - before
            _message.value = when {
                delta > 0 -> "结束完成，可用内存增加 ${delta / 1024 / 1024} MB"
                delta == 0L -> "结束完成，可用内存没有明显变化"
                else -> "结束完成（可用内存下降 ${(-delta) / 1024 / 1024} MB，可能有新进程启动）"
            }
        }
    }

    private fun mb(bytes: Long): String = when {
        bytes >= 1024L * 1024 * 1024 -> "%.2f GB".format(bytes.toDouble() / 1024 / 1024 / 1024)
        bytes >= 1024L * 1024 -> "%.1f MB".format(bytes.toDouble() / 1024 / 1024)
        bytes > 0 -> "${bytes / 1024} KB"
        else -> "0 B"
    }
}
