package com.yunlu.kongjian.feature.settings

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yunlu.kongjian.BuildConfig
import com.yunlu.kongjian.data.ApkExtractor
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
    @dagger.hilt.android.qualifiers.ApplicationContext private val appContext: android.content.Context,
) : ViewModel() {

    private val _shizukuStatus = MutableStateFlow(com.yunlu.kongjian.data.shell.ShellStatus.UNAVAILABLE)
    val shizukuStatus: StateFlow<com.yunlu.kongjian.data.shell.ShellStatus> = _shizukuStatus.asStateFlow()

    init {
        refresh()
        shizuku.bind { _shizukuStatus.value = com.yunlu.kongjian.data.shell.ShellStatus.READY }
        _shizukuStatus.value = shizuku.status()
    }

    fun refreshShizuku() {
        shizuku.bind { _shizukuStatus.value = shizuku.status() }
        _shizukuStatus.value = shizuku.status()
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

    private val _apkSummary = MutableStateFlow<com.yunlu.kongjian.data.ApkFileSummary?>(null)
    val apkSummary: StateFlow<com.yunlu.kongjian.data.ApkFileSummary?> = _apkSummary.asStateFlow()

    private val _apkParseFailed = MutableStateFlow(false)
    val apkParseFailed: StateFlow<Boolean> = _apkParseFailed.asStateFlow()

    private val _openDirResult = MutableSharedFlow<OpenDirResult>(extraBufferCapacity = 1)
    val openDirResult: SharedFlow<OpenDirResult> = _openDirResult.asSharedFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch(Dispatchers.IO) {
            val bundles = extractor.listExtracted()
            val total = bundles.sumOf { dir ->
                dir.listFiles()?.sumOf { it.length() } ?: 0L
            }
            _bundleSummary.value = bundles.size to total
            _bundles.value = bundles.map { dir ->
                ExtractedBundleItem(dir, runCatching { extractor.inspect(dir) }.getOrNull())
            }
        }
    }

    /** Install an already-extracted APK via the system installer. */
    fun buildInstallIntent(dir: java.io.File): Intent? = extractor.buildInstallIntent(dir)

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

    /** Ask GitHub Releases for a newer build and, if found, download it right away. */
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
                    _updateState.value = UpdateUiState.UpToDate(BuildConfig.VERSION_NAME)
                    return@onSuccess
                }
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
            }.onFailure { error ->
                _updateState.value = UpdateUiState.Error(
                    "ERR_CHECK:" + (error.message ?: error.javaClass.simpleName)
                )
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

    /** Parse an APK the user picked from any document provider. */
    fun parseApk(uri: android.net.Uri, displayName: String?) {
        viewModelScope.launch(Dispatchers.IO) {
            val summary = runCatching { inspector.inspect(uri, displayName) }.getOrNull()
            _apkSummary.value = summary
            _apkParseFailed.value = summary == null
        }
    }

    fun consumeApkSummary() {
        _apkSummary.value = null
        _apkParseFailed.value = false
    }
}

/** Outcome of "open extract dir". */
sealed interface OpenDirResult {
    data object Empty : OpenDirResult
    data object NoIntent : OpenDirResult
    data class Ready(val intent: Intent) : OpenDirResult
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
    data class UpToDate(val currentVersion: String) : UpdateUiState
    data class Downloading(val versionName: String, val totalBytes: Long, val percent: Int) : UpdateUiState
    data class Ready(val versionName: String, val apk: java.io.File) : UpdateUiState
    data class Error(val code: String) : UpdateUiState
}