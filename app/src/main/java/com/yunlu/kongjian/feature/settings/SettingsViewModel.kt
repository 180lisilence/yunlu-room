package com.yunlu.kongjian.feature.settings

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yunlu.kongjian.BuildConfig
import com.yunlu.kongjian.data.ApkExtractor
import com.yunlu.kongjian.data.AppCatalogExport
import com.yunlu.kongjian.data.AppRepository
import com.yunlu.kongjian.data.Updater
import com.yunlu.kongjian.data.WifiOnlyBlockedException
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val extractor: ApkExtractor,
    private val updater: Updater,
    private val shizuku: com.yunlu.kongjian.data.shell.ShizukuBridge,
    private val inspector: com.yunlu.kongjian.data.ApkFileInspector,
    private val capabilities: com.yunlu.kongjian.core.permission.CapabilityRepository,
    private val repository: AppRepository,
    @dagger.hilt.android.qualifiers.ApplicationContext private val appContext: android.content.Context,
) : ViewModel() {

    private val _apkSummary = MutableStateFlow<com.yunlu.kongjian.data.ApkFileSummary?>(null)
    /** Metadata of the APK the user picked, shown in the inspect panel. */
    val apkSummary: StateFlow<com.yunlu.kongjian.data.ApkFileSummary?> = _apkSummary.asStateFlow()

    private val _apkFailed = MutableStateFlow(false)
    /** True when the picked file could not be parsed as an APK. */
    val apkFailed: StateFlow<Boolean> = _apkFailed.asStateFlow()

    /** Reads an APK from any document provider without installing it. */
    fun parsePickedApk(uri: android.net.Uri, name: String?) {
        viewModelScope.launch(Dispatchers.IO) {
            val result = runCatching { inspector.inspect(uri, name) }.getOrNull()
            _apkSummary.value = result
            _apkFailed.value = result == null
        }
    }

    fun clearApkSummary() {
        _apkSummary.value = null
        _apkFailed.value = false
    }

    private val _shizukuStatus = MutableStateFlow(com.yunlu.kongjian.data.shell.ShellStatus.UNAVAILABLE)
    val shizukuStatus: StateFlow<com.yunlu.kongjian.data.shell.ShellStatus> = _shizukuStatus.asStateFlow()

    /** Snapshot of which capability tiers are unlocked, refreshed on [refresh]. */
    private val _capabilitySummary = MutableStateFlow(CapabilitySummary())
    val capabilitySummary: StateFlow<CapabilitySummary> = _capabilitySummary.asStateFlow()

    /**
     * Re-evaluates every capability through the central repository. Pure local
     * probes (usage stats, all-files, install/query) run here; the privileged
     * tier still delegates to the Shizuku bridge.
     */
    fun refreshCapabilities() {
        val granted = capabilities.granted()
        _capabilitySummary.value = CapabilitySummary(
            canShowUsageUi = capabilities.canShowUsageUi(),
            canScanPublicStorage = capabilities.canScanPublicStorage(),
            hasPrivilegedBackend = capabilities.hasPrivilegedBackend(),
            missingPermissionTier = com.yunlu.kongjian.core.permission.CapabilityRules
                .missingInTier(granted, com.yunlu.kongjian.core.permission.CapabilityTier.PERMISSION)
                .map { it.name },
        )
    }

    /**
     * Re-evaluates the bridge. Commands go through Shizuku.newProcess, so status
     * is a plain availability+permission check — there is no connection phase
     * that could hang.
     */
    fun refreshShizuku() {
        _shizukuStatus.value = shizuku.status()
        refreshCapabilities()
    }

    private val _shizukuTest = MutableStateFlow<String?>(null)
    /** Result text of the last self-test (the `id` a command would run as). */
    val shizukuTest: StateFlow<String?> = _shizukuTest.asStateFlow()

    /** Runs a throwaway command so the user can see whether it really works. */
    fun runShizukuSelfTest() {
        _shizukuTest.value = "检测中…"
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val result = shizuku.exec("id")
            _shizukuTest.value = result?.let { humanizeIdentity(it) }
                ?: ("失败：" + (shizuku.errorDetail ?: "未知"))
            _shizukuStatus.value = shizuku.status()
        }
    }

    /**
     * Turns the raw `id` output into a plain-language report.
     *
     * The raw line is technically precise but unreadable for most people, so we
     * translate the uid/groups into what the shell can actually do, and keep a
     * single condensed raw line at the end for cross-checking.
     */
    private fun humanizeIdentity(raw: String): String {
        val uid = Regex("uid=(\\d+)\\(([^)]*)\\)").find(raw)
        val uidValue = uid?.groupValues?.get(1)?.toIntOrNull()
        val userLabel = when {
            uidValue == 0 -> "root（最高权限）"
            uidValue == 2000 -> "shell（与电脑端 adb 同级别，但不是 root）"
            uidValue != null -> "uid ${uidValue}（非 shell）"
            else -> "无法识别"
        }

        val groupsPart = raw.substringAfter("groups=", "").substringBefore("context=", "")
        val groups = Regex("(\\d+)\\(([^)]*)\\)").findAll(groupsPart)
            .map { it.groupValues[2] }.toList()

        val known = mapOf(
            "shell" to "基础命令",
            "input" to "模拟点击按键",
            "log" to "读取系统日志",
            "adb" to "安装/卸载/停止应用",
            "sdcard_rw" to "共享存储读写",
            "sdcard_r" to "共享存储只读",
            "ext_data_rw" to "外置存储数据读写",
            "ext_obb_rw" to "外置存储 OBB 读写",
            "net_bt_admin" to "蓝牙管理",
            "net_bt" to "蓝牙连接",
            "inet" to "网络访问",
            "net_bw_stats" to "流量统计",
            "readproc" to "读取进程信息",
            "uhid" to "虚拟输入设备",
            "readtracefs" to "系统跟踪调试",
        )
        val readable = groups.map { known[it] ?: it }.distinct()

        val capabilities = mutableListOf<String>()
        if (uidValue == 0) capabilities += "可修改系统分区与任意应用数据"
        if ("adb" in groups) capabilities += "可静默安装/卸载与停止应用"
        if ("input" in groups) capabilities += "可发送模拟触控"
        if ("readproc" in groups) capabilities += "可统计内存与进程占用"
        if (capabilities.isEmpty()) capabilities += "仅能执行基础 shell 命令"

        val selinux = Regex("context=([^\\s]+)").find(raw)?.groupValues?.get(1)
        val domain = when {
            selinux == null -> "未报告"
            selinux.contains(":shell:") -> "shell 域（正常）"
            selinux.contains("untrusted_app") -> "普通应用域（未真正提权）"
            else -> selinux
        }

        val lines = mutableListOf<String>()
        lines += "身份：$userLabel"
        lines += "可用能力："
        capabilities.forEach { lines += "· $it" }
        lines += "权限组：" + readable.joinToString("、")
        lines += "安全域：$domain"
        lines += "自检结论：" + if (uidValue == 2000 || uidValue == 0) "通过" else "异常，建议重新授权"
        lines += "（原始：${raw.lineSequence().take(1).joinToString(" ")}）"
        return lines.joinToString("\n")
    }

    /** Ask Shizuku for permission; the Shizuku app shows its own dialog. */
    fun requestShizukuPermission() {
        shizuku.requestPermission(com.yunlu.kongjian.data.shell.ShizukuBridge.PERMISSION_REQUEST_CODE)
        refreshShizuku()
    }

    fun openShizuku(): android.content.Intent? = shizuku.openShizukuApp()

    private val _bundleSummary = MutableStateFlow(0 to 0L)
    /** extracted bundle count to total bytes on disk. */
    val bundleSummary: StateFlow<Pair<Int, Long>> = _bundleSummary.asStateFlow()

    private val _bundles = MutableStateFlow<List<ExtractedBundleItem>>(emptyList())
    /** Every extracted bundle with its inner APK metadata (for the detail sheet). */
    val bundles: StateFlow<List<ExtractedBundleItem>> = _bundles.asStateFlow()

    private val _updateState = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val updateState: StateFlow<UpdateUiState> = _updateState.asStateFlow()

    private val _clearedCount = MutableStateFlow<Int?>(null)
    val clearedCount: StateFlow<Int?> = _clearedCount.asStateFlow()

    private val _wifiOnly = MutableStateFlow(updater.wifiOnly)
    val wifiOnly: StateFlow<Boolean> = _wifiOnly.asStateFlow()

    private val _ignoredVersionCode = MutableStateFlow(updater.ignoredVersionCode)
    val ignoredVersionCode: StateFlow<Int> = _ignoredVersionCode.asStateFlow()

    private val _betaChannel = MutableStateFlow(updater.channel == "beta")
    val betaChannel: StateFlow<Boolean> = _betaChannel.asStateFlow()

    private val _history = MutableStateFlow(updater.updateHistory())
    val updateHistory: StateFlow<List<String>> = _history.asStateFlow()

    private val _lastFailure = MutableStateFlow(updater.lastFailure())
    val lastFailure: StateFlow<String?> = _lastFailure.asStateFlow()

    private val _openDirResult = MutableSharedFlow<OpenDirResult>(extraBufferCapacity = 1)
    val openDirResult: SharedFlow<OpenDirResult> = _openDirResult.asSharedFlow()

    fun refresh() {
        viewModelScope.launch(Dispatchers.IO) {
            val bundles = runCatching { extractor.listExtracted() }.getOrDefault(emptyList())
            val total = bundles.sumOf { dir ->
                runCatching { dir.listFiles()?.sumOf { it.length() } ?: 0L }.getOrDefault(0L)
            }
            _bundleSummary.value = bundles.size to total
            _bundles.value = bundles.map { dir ->
                ExtractedBundleItem(dir, runCatching { extractor.inspect(dir) }.getOrNull())
            }
        }
    }

    /** Install an already-extracted APK via the system installer. */
    fun buildInstallIntent(dir: java.io.File): Intent? = extractor.buildInstallIntent(dir)

    private val _silentState = MutableStateFlow<String?>(null)
    /** Progress / result of a silent install through Shizuku. */
    val silentState: StateFlow<String?> = _silentState.asStateFlow()

    /** Guards against a second install launching while one run is in flight. */
    private val _installBusy = MutableStateFlow(false)
    val installBusy: StateFlow<Boolean> = _installBusy.asStateFlow()

    /**
     * Installs an extracted APK in place through Shizuku, skipping the system
     * installer dialog. Falls back to nothing when Shizuku is not ready.
     */
    fun silentInstallApk(file: java.io.File) {
        if (_installBusy.value) return
        if (_shizukuStatus.value != com.yunlu.kongjian.data.shell.ShellStatus.READY) {
            _silentState.value = "需要 Shizuku 已就绪"
            return
        }
        _installBusy.value = true
        _silentState.value = "准备中…"
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val result = shizuku.silentInstall(file) { percent ->
                    _silentState.value = "上传 $percent%"
                }
                _silentState.value = result
            } finally {
                _installBusy.value = false
            }
        }
    }

    fun clearSilentState() {
        _silentState.value = null
    }

    /** Delete one extracted bundle. */
    fun deleteBundle(dir: java.io.File) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { dir.deleteRecursively() }
            refresh()
        }
    }

    fun clearExtracted() {
        viewModelScope.launch(Dispatchers.IO) {
            _clearedCount.value = extractor.clearAll()
            refresh()
        }
    }

    /**
     * Sync every extracted bundle into the public Download/云麓空间 folder,
     * then expose an Intent that opens that folder in the system file manager.
     */
    fun openExtractDir() {
        viewModelScope.launch(Dispatchers.IO) {
            val bundles = extractor.listExtracted()
            if (bundles.isEmpty()) {
                _openDirResult.emit(OpenDirResult.Empty)
                return@launch
            }
            var failed = false
            for (dir in bundles) {
                val result = extractor.saveToDownloads(dir)
                if (!result.success) failed = true
            }
            val intent = extractor.buildOpenDownloadsDirIntent()
            if (intent == null || failed) {
                _openDirResult.emit(OpenDirResult.NoIntent)
            } else {
                _openDirResult.emit(OpenDirResult.Ready(intent))
            }
        }
    }

    // ------------------------------------------------------------ update channel

    /**
     * Manual check: only asks the manifest, never starts a download. A newer
     * build lands in [UpdateUiState.Found] and the user taps 「下载更新」,
     * so a tap on 「检查更新」 can never burn mobile data behind their back.
     */
    fun checkUpdate() {
        val current = _updateState.value
        if (current is UpdateUiState.Checking ||
            current is UpdateUiState.Downloading ||
            current is UpdateUiState.Ready
        ) {
            return
        }
        viewModelScope.launch {
            _updateState.value = UpdateUiState.Checking
            updater.check(force = true).onSuccess { info ->
                if (info == null) {
                    _updateState.value = UpdateUiState.UpToDate(
                        currentVersion = BuildConfig.VERSION_NAME,
                        remoteVersion = updater.lastRemoteVersion(),
                        checkedAt = updater.lastCheckText(),
                    )
                    _history.value = updater.updateHistory()
                    return@onSuccess
                }
                _updateState.value = UpdateUiState.Found(info)
                _history.value = updater.updateHistory()
            }.onFailure { error ->
                _updateState.value = UpdateUiState.Error(
                    "ERR_CHECK:" + (error.message ?: error.javaClass.simpleName)
                )
            }
        }
    }

    /** Download the build that [checkUpdate] just offered. */
    fun startDownload() {
        val found = _updateState.value as? UpdateUiState.Found ?: return
        val info = found.info
        viewModelScope.launch {
            _updateState.value = UpdateUiState.Downloading(info.versionName, info.sizeBytes, 0)
            runCatching {
                updater.download(info) { percent ->
                    _updateState.value = UpdateUiState.Downloading(info.versionName, info.sizeBytes, percent)
                }
            }.onSuccess { apk ->
                _updateState.value = UpdateUiState.Ready(info.versionName, apk)
            }.onFailure { error ->
                _updateState.value = if (error is WifiOnlyBlockedException) {
                    UpdateUiState.Error("ERR_WIFI:")
                } else {
                    UpdateUiState.Error(
                        "ERR_DOWNLOAD:" + (error.message ?: error.javaClass.simpleName)
                    )
                }
            }
        }
    }

    /** Non-null only when the downloaded APK is present and installation is allowed. */
    fun installIntent(): Intent? {
        val state = _updateState.value
        if (state !is UpdateUiState.Ready) return null
        if (!updater.canInstallPackages()) return null
        return updater.installIntent(state.apk)
    }

    fun canInstallPackages(): Boolean = updater.canInstallPackages()

    fun unknownSourcesIntent(): Intent = updater.unknownSourcesSettingsIntent()

    fun consumeNotice() {
        _clearedCount.value = null
    }

    fun setWifiOnly(enabled: Boolean) {
        updater.wifiOnly = enabled
        _wifiOnly.value = enabled
    }

    fun clearIgnoredVersion() {
        updater.ignoredVersionCode = 0
        _ignoredVersionCode.value = 0
    }

    fun setBetaChannel(enabled: Boolean) {
        updater.channel = if (enabled) "beta" else "stable"
        _betaChannel.value = enabled
        _updateState.value = UpdateUiState.Idle
        _history.value = updater.updateHistory()
    }

    fun refreshHistory() {
        _history.value = updater.updateHistory()
        _lastFailure.value = updater.lastFailure()
    }

    fun clearLastFailure() {
        updater.clearFailure()
        _lastFailure.value = null
    }

    // ---------------------------------------------------- app catalog export

    private val _catalogBusy = MutableStateFlow(false)
    val catalogBusy: StateFlow<Boolean> = _catalogBusy.asStateFlow()

    private val _catalogResult = MutableSharedFlow<CatalogResult>(extraBufferCapacity = 1)
    val catalogResult: SharedFlow<CatalogResult> = _catalogResult.asSharedFlow()

    /** Write a readable HTML catalog plus two JSON backups to the Download folder. */
    fun exportCatalog() {
        if (_catalogBusy.value) return
        _catalogBusy.value = true
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { repository.exportAppCatalog() }
                .onSuccess { _catalogResult.emit(CatalogResult.Done(it)) }
                .onFailure { _catalogResult.emit(CatalogResult.Failed(it.message ?: "未知错误")) }
            _catalogBusy.value = false
        }
    }

    fun consumeApkSummary() {
        // kept for binary compatibility with older callers; no state to clear now
    }

    /**
     * Position matters: this init must stay at the END of the class body so that
     * every MutableStateFlow above is already assigned. It used to sit near the
     * top, and `refresh()` on Dispatchers.IO then wrote to a still-null
     * `_bundleSummary`, throwing an NPE that crashed the settings screen.
     */
    init {
        refresh()
        refreshCapabilities()
        // Shizuku is optional: a missing/denied server must never break settings.
        runCatching {
            shizuku.bind { _shizukuStatus.value = com.yunlu.kongjian.data.shell.ShellStatus.READY }
            _shizukuStatus.value = shizuku.status()
        }
    }
}

/** Snapshot used to render the permission-tier summary in the settings screen. */
data class CapabilitySummary(
    val canShowUsageUi: Boolean = false,
    val canScanPublicStorage: Boolean = false,
    val hasPrivilegedBackend: Boolean = false,
    val missingPermissionTier: List<String> = emptyList(),
)

/** Outcome of "open extract dir". */
sealed interface OpenDirResult {
    data object Empty : OpenDirResult
    data object NoIntent : OpenDirResult
    data class Ready(val intent: Intent) : OpenDirResult
}

/** Outcome of the two-file app-catalog export. */
sealed interface CatalogResult {
    data class Done(val export: AppCatalogExport) : CatalogResult
    data class Failed(val message: String) : CatalogResult
}

/** One row of the "already extracted APKs" list. */
data class ExtractedBundleItem(
    val dir: java.io.File,
    val info: com.yunlu.kongjian.data.ExtractedApkInfo?,
)

/** State machine of the in-app updater. */
sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState

    /** Nothing newer: keeps the channel's own version and the check timestamp. */
    data class UpToDate(
        val currentVersion: String,
        val remoteVersion: String = "",
        val checkedAt: String = "",
    ) : UpdateUiState

    /** A newer build was offered; waiting for the user to start the download. */
    data class Found(val info: com.yunlu.kongjian.data.UpdateInfo) : UpdateUiState
    data class Downloading(val versionName: String, val totalBytes: Long, val percent: Int) : UpdateUiState
    data class Ready(val versionName: String, val apk: java.io.File) : UpdateUiState
    data class Error(val code: String) : UpdateUiState
}