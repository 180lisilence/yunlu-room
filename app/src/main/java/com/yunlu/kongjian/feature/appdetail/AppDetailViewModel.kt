package com.yunlu.kongjian.feature.appdetail

import android.content.Intent
import android.provider.Settings
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yunlu.kongjian.core.model.AppDetail
import com.yunlu.kongjian.core.model.StorageUsage
import com.yunlu.kongjian.core.model.UsageInfo
import com.yunlu.kongjian.data.ApkExtractResult
import com.yunlu.kongjian.data.ApkExtractor
import com.yunlu.kongjian.data.AppRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AppDetailUiState(
    val isLoading: Boolean = true,
    val detail: AppDetail? = null,
    val notFound: Boolean = false,
)

/** Per-package storage breakdown shown on the detail page (V3 B1). */
data class StorageUiState(
    val isLoading: Boolean = false,
    val usage: StorageUsage? = null,
)

/** V3 B2: per-package usage stats shown on the detail page. */
data class UsageUiState(
    val isLoading: Boolean = false,
    val usage: UsageInfo? = null,
    /** False => feature hidden entirely; true + null usage => show "no data". */
    val permissionGranted: Boolean = false,
)

/** Privacy score report for the currently viewed app (编号 15). */
data class PrivacyReport(
    val score: Int,
    val level: com.yunlu.kongjian.core.rules.PrivacyScoreRules.Level,
    val signals: List<com.yunlu.kongjian.core.rules.PrivacyScoreRules.Signal>,
    val trackerFamilies: List<String>,
)

data class PrivacyUiState(
    val isLoading: Boolean = false,
    val report: PrivacyReport? = null,
)

/**
 * Extraction is kept separate from [AppDetailUiState] so that a long-running
 * copy never re-triggers the detail reload, and so the UI can show progress
 * independently of the page content.
 */
data class ExtractUiState(
    val running: Boolean = false,
    val saving: Boolean = false,
    val result: ApkExtractResult? = null,
    val savedCount: Int? = null,
    /** Bytes written by the last "export as ZIP" run, null when it did not run. */
    val zippedBytes: Long? = null,
    val zipError: String? = null,
    /** Raw failure code (e.g. ERR_NO_SOURCE); the UI maps it to localized text. */
    val error: String? = null,
) {
    val showDialog: Boolean get() = running || result != null
}

@HiltViewModel
class AppDetailViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val repository: AppRepository,
    private val extractor: ApkExtractor,
    private val shizuku: com.yunlu.kongjian.data.shell.ShizukuBridge,
    @dagger.hilt.android.qualifiers.ApplicationContext private val appContext: android.content.Context,
) : ViewModel() {

    /** Results of Shizuku-backed actions (force-stop / freeze / clear cache). */
    private val _shellMessage = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 4)
    val shellMessage: kotlinx.coroutines.flow.SharedFlow<String> = _shellMessage

    val shellReady: Boolean get() = shizuku.isReady

    private var overridePackage: String? = null

    /** 双栏布局下由界面侧注入选中包名；为空时回退导航参数。 */
    fun bindPackage(pkg: String?) {
        if (pkg.isNullOrBlank()) return
        overridePackage = pkg
        load()
    }

    private val packageName: String get() = overridePackage ?: savedStateHandle["packageName"] ?: ""

    private val _uiState = MutableStateFlow(AppDetailUiState())
    val uiState: StateFlow<AppDetailUiState> = _uiState.asStateFlow()

    private val _extractState = MutableStateFlow(ExtractUiState())
    val extractState: StateFlow<ExtractUiState> = _extractState.asStateFlow()

    private val _storageState = MutableStateFlow(StorageUiState())
    val storageState: StateFlow<StorageUiState> = _storageState.asStateFlow()

    private val _usageState = MutableStateFlow(UsageUiState())
    val usageState: StateFlow<UsageUiState> = _usageState.asStateFlow()

    private val _privacyState = MutableStateFlow(PrivacyUiState())
    val privacyState: StateFlow<PrivacyUiState> = _privacyState.asStateFlow()

    init {
        load()
        // Bind the optional Shizuku shell bridge; no-op when it is absent.
        shizuku.bind()
        viewModelScope.launch {
            // If this app gets uninstalled/updated while we're looking at it.
            repository.appChanges.collect { load() }
        }
    }

    fun load() {
        viewModelScope.launch {
            _uiState.value = AppDetailUiState(isLoading = true)
            val detail = repository.loadAppDetail(packageName)
            _uiState.value = if (detail == null) {
                AppDetailUiState(isLoading = false, notFound = true)
            } else {
                AppDetailUiState(isLoading = false, detail = detail)
            }
            // Storage breakdown is queried separately so the page content is
            // not blocked on the (Binder) StorageStatsManager call.
            _storageState.value = StorageUiState(isLoading = true)
            val storage = runCatching { repository.queryAppStorage(packageName) }.getOrNull()
            _storageState.value = StorageUiState(isLoading = false, usage = storage)
            // V3 B2: usage stats are permission-gated. When the permission is
            // absent we surface nothing (iron rule); when present but the app
            // has no record we show "no data" rather than "idle".
            _usageState.value = UsageUiState(isLoading = true)
            val perm = repository.hasUsageStatsPermission()
            if (perm) {
                val all = runCatching { repository.queryAllUsage() }.getOrNull().orEmpty()
                _usageState.value = UsageUiState(isLoading = false, permissionGranted = true, usage = all[packageName])
            } else {
                _usageState.value = UsageUiState(isLoading = false, permissionGranted = false)
            }
            // Privacy report: granted dangerous perms + tracker families +
            // background components. All local reads; failure degrades to no report.
            _privacyState.value = PrivacyUiState(isLoading = true)
            val dangerous = detail?.permissions.orEmpty().count { it.dangerous && it.granted }
            val trackers = runCatching { repository.trackerFamilies(packageName) }.getOrDefault(emptyList())
            val bg = runCatching { repository.backgroundComponentCount(packageName) }.getOrDefault(0)
            val score = com.yunlu.kongjian.core.rules.PrivacyScoreRules.score(dangerous, trackers.size, bg)
            val signals = com.yunlu.kongjian.core.rules.PrivacyScoreRules.evaluate(dangerous, trackers, bg)
            _privacyState.value = PrivacyUiState(
                report = PrivacyReport(score, com.yunlu.kongjian.core.rules.PrivacyScoreRules.level(score), signals, trackers),
            )
        }
    }

    fun buildUninstallIntent() = repository.buildUninstallIntent(packageName)

    fun buildAppSettingsIntent() = repository.buildAppSettingsIntent(packageName)

    fun buildLaunchIntent() = repository.buildLaunchIntent(packageName)

    fun buildUsageSettingsIntent(): Intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)

    // ------------------------------------------------------------- apk extraction

    fun extract() {
        if (_extractState.value.running) return
        viewModelScope.launch {
            _extractState.value = ExtractUiState(running = true)
            val result = extractor.extract(packageName)
            _extractState.value = ExtractUiState(result = result, error = result.error)
        }
    }

    fun saveToDownloads() {
        val dir = _extractState.value.result?.dir ?: return
        if (_extractState.value.saving) return
        viewModelScope.launch {
            _extractState.value = _extractState.value.copy(saving = true, error = null)
            val saveResult = extractor.saveToDownloads(dir)
            _extractState.value = _extractState.value.copy(
                saving = false,
                savedCount = saveResult.count.takeIf { saveResult.success },
                error = saveResult.error,
            )
        }
    }

    fun buildShareIntent(chooserTitle: String): Intent? {
        val dir = _extractState.value.result?.dir ?: return null
        return extractor.buildShareIntent(dir, chooserTitle)
    }

    /** Write the extracted bundle as one ZIP to the SAF URI the user picked. */
    fun exportZipTo(uri: android.net.Uri) {
        val dir = _extractState.value.result?.dir ?: return
        viewModelScope.launch {
            val outcome = runCatching {
                val resolver = appContext.contentResolver
                val info = extractor.inspect(dir)
                resolver.openOutputStream(uri)?.let { out ->
                    extractor.writeZip(dir, out, info.checksumText()).getOrThrow()
                } ?: error("无法写入目标位置")
            }
            _extractState.value = _extractState.value.copy(
                zippedBytes = outcome.getOrNull(),
                zipError = outcome.exceptionOrNull()?.message,
            )
        }
    }

    fun consumeZipNotice() {
        _extractState.value = _extractState.value.copy(zippedBytes = null, zipError = null)
    }

    // ------------------------------------------------------- shizuku actions

    fun forceStop() = runShellAction("强制停止") { shizuku.forceStop(packageName) }

    fun toggleEnabled(enable: Boolean) =
        runShellAction(if (enable) "启用" else "停用") {
            shizuku.setEnabled(packageName, enable)
        }

    fun clearCache() = runShellAction("清除缓存") { shizuku.clearCache(packageName) }

    /** Grants or revokes one runtime permission, then re-reads the package. */
    fun setPermission(permission: String, grant: Boolean) =
        runShellAction(if (grant) "授予权限" else "撤销权限") {
            if (grant) shizuku.grantPermission(packageName, permission)
            else shizuku.revokePermission(packageName, permission)
        }

    private fun runShellAction(label: String, block: () -> String?) {
        viewModelScope.launch {
            val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                block()
            }
            val text = when {
                result == null -> "Shizuku 未就绪，$label 未执行"
                result.startsWith("ERR") -> label + "失败：" + result.removePrefix("ERR").trim()
                else -> label + "完成"
            }
            _shellMessage.emit(text)
            if (label != "清除缓存") load()
        }
    }

    /** True when this app ships configuration splits (base-only won't install). */
    fun hasSplitApks(): Boolean {
        val dir = _extractState.value.result?.dir ?: return false
        return dir.listFiles { f -> f.name.endsWith(".apk") }?.size ?: 0 > 1
    }

    fun dismissExtractDialog() {
        _extractState.value = ExtractUiState()
    }

    fun consumeSavedNotice() {
        _extractState.value = _extractState.value.copy(savedCount = null)
    }

    fun consumeError() {
        _extractState.value = _extractState.value.copy(error = null)
    }

    /** Internal state touch-up used when the screen needs to force-refresh. */
    internal fun refreshExtractState(transform: (ExtractUiState) -> ExtractUiState) {
        _extractState.update(transform)
    }
}