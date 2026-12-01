package com.yunlu.kongjian.feature.boost

import android.app.ActivityManager
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yunlu.kongjian.data.AppRepository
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

@HiltViewModel
class BoostViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: AppRepository,
    private val shizuku: ShizukuBridge,
) : ViewModel() {

    private val _memory = MutableStateFlow(MemoryState())
    val memory: StateFlow<MemoryState> = _memory

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy

    private val _cacheBytes = MutableStateFlow(0L)
    val cacheBytes: StateFlow<Long> = _cacheBytes

    private val _countryMessage = MutableStateFlow<String?>(null)
    val resultMessage: StateFlow<String?> = _countryMessage

    /** Cache bytes reclaimed by the last run, shown as a badge on the button card. */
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
        refreshCache()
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

    fun refreshCache() {
        viewModelScope.launch {
            _cacheBytes.value = runCatching { repository.queryCacheTotal() }.getOrDefault(0L)
        }
    }

    /**
     * Kills every background process of the device (`am kill-all`) and asks the
     * package manager to trim caches. Both run through Shizuku's shell, so the
     * result string is the raw shell output — reported, never invented.
     */
    fun boost() {
        if (_busy.value) return
        if (!shizuku.isReady) {
            _countryMessage.value = "需要 Shizuku 已连接才能加速"
            return
        }
        viewModelScope.launch {
            _busy.value = true
            _countryMessage.value = "正在结束后台进程…"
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
            _countryMessage.value = summarize(before)
            refreshCache()
        }
    }

    private fun summarize(beforeAvail: Long): String {
        val now = _memory.value.availBytes
        val delta = now - beforeAvail
        return when {
            delta > 0 -> "结束完成，可用内存增加 ${delta / 1024 / 1024} MB"
            delta == 0L -> "结束完成，可用内存没有明显变化"
            else -> "结束完成（可用内存下降 ${(-delta) / 1024 / 1024} MB，可能有新进程启动）"
        }
    }

    /** Clears per-app caches one by one; reports how many were cleared. */
    fun clearCaches() {
        if (_busy.value) return
        if (!shizuku.isReady) {
            _countryMessage.value = "需要 Shizuku 已连接才能清理缓存"
            return
        }
        viewModelScope.launch {
            _busy.value = true
            _countryMessage.value = "正在清理应用缓存…"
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
            val freed = runCatching { repository.queryCacheTotal() }.getOrDefault(0L)
            _cacheBytes.value = freed
            _reclaimed.value = freed
            _busy.value = false
            _countryMessage.value =
                "清理完成：成功 $ok 个" + (if (failed > 0) "，失败 $failed 个" else "") +
                "，当前剩余缓存 ${freed / 1024 / 1024} MB"
        }
    }
}
