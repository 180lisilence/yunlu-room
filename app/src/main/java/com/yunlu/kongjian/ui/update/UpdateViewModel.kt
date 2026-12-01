package com.yunlu.kongjian.ui.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yunlu.kongjian.data.UpdateInfo
import com.yunlu.kongjian.data.Updater
import com.yunlu.kongjian.data.WifiOnlyBlockedException
import com.yunlu.kongjian.data.download.UpdateDownloadService
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

/**
 * Drives the launch-time update prompt: silently ask the release channel once,
 * show a dialog only when a newer build exists, then download + install.
 *
 * The download itself runs inside [UpdateDownloadService] as a foreground
 * service, so it survives backgrounding; this ViewModel only relays the
 * service broadcasts into UI state.
 */
@HiltViewModel
class UpdateViewModel @Inject constructor(
    private val updater: Updater,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    sealed interface State {
        /** Nothing to show (no update, or already dismissed). */
        data object Silent : State
        data class Found(val info: UpdateInfo) : State

        /** Wi-Fi-only is on and the device is on mobile data. */
        data class WaitingWifi(val info: UpdateInfo) : State
        data class Downloading(val versionName: String, val percent: Int) : State
        data class Ready(val versionName: String, val apk: File) : State
        data class Failed(val versionName: String, val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Silent)
    val state: StateFlow<State> = _state.asStateFlow()

    private var checkedOnce = false
    private var lastInfo: UpdateInfo? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            val versionName = intent.getStringExtra(UpdateDownloadService.EXTRA_VERSION_NAME)
                ?: lastInfo?.versionName ?: "unknown"
            when (action) {
                UpdateDownloadService.ACTION_PROGRESS -> {
                    val percent = intent.getIntExtra(UpdateDownloadService.EXTRA_PERCENT, 0)
                    _state.value = State.Downloading(versionName, percent)
                }
                UpdateDownloadService.ACTION_READY -> {
                    val path = intent.getStringExtra(UpdateDownloadService.EXTRA_APK_PATH)
                    if (path != null) {
                        _state.value = State.Ready(versionName, File(path))
                    }
                }
                UpdateDownloadService.ACTION_FAILED -> {
                    val message = intent.getStringExtra(UpdateDownloadService.EXTRA_MESSAGE)
                        ?: "下载失败"
                    _state.value = State.Failed(versionName, message)
                }
            }
        }
    }

    init {
        val filter = IntentFilter().apply {
            addAction(UpdateDownloadService.ACTION_PROGRESS)
            addAction(UpdateDownloadService.ACTION_READY)
            addAction(UpdateDownloadService.ACTION_FAILED)
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    override fun onCleared() {
        runCatching { context.unregisterReceiver(receiver) }
        super.onCleared()
    }

    /** Runs at most once per process; failures stay silent so launch is never blocked. */
    fun checkOnLaunch() {
        if (checkedOnce) return
        checkedOnce = true
        viewModelScope.launch {
            updater.check().onSuccess { info ->
                if (info != null) {
                    lastInfo = info
                    _state.value = State.Found(info)
                }
            }.onFailure { updater.recordFailure("检查", it) }
        }
    }

    fun startDownload(force: Boolean = false) {
        val info: UpdateInfo = when (val current = _state.value) {
            is State.Found -> current.info
            is State.WaitingWifi -> current.info
            else -> lastInfo ?: return
        }
        if (!force && updater.wifiOnly && !updater.isOnUnmeteredNetwork()) {
            _state.value = State.WaitingWifi(info)
            return
        }
        _state.value = State.Downloading(info.versionName, 0)
        runCatching {
            ContextCompat.startForegroundService(context, UpdateDownloadService.startIntent(context, info))
        }.onFailure {
            // Service refused to start (rare): fall back to an in-process download.
            viewModelScope.launch {
                runCatching { updater.download(info) { p -> _state.value = State.Downloading(info.versionName, p) } }
                    .onSuccess { apk -> _state.value = State.Ready(info.versionName, apk) }
                    .onFailure { e ->
                        _state.value = if (e is WifiOnlyBlockedException) {
                            State.WaitingWifi(info)
                        } else {
                            State.Failed(info.versionName, e.message ?: e.javaClass.simpleName)
                        }
                    }
            }
        }
    }

    fun retry() {
        val info = lastInfo ?: run {
            _state.value = State.Silent
            return
        }
        _state.value = State.Found(info)
        startDownload(force = true)
    }

    /** Skip this build: launch checks will not prompt for it again. */
    fun ignoreThisVersion() {
        val info = when (val current = _state.value) {
            is State.Found -> current.info
            is State.WaitingWifi -> current.info
            else -> lastInfo
        }
        if (info != null) updater.ignoredVersionCode = info.versionCode
        _state.value = State.Silent
    }

    /** Mandatory builds cannot be dismissed or skipped. */
    fun isMandatory(): Boolean = lastInfo?.critical == true &&
        (_state.value is State.Found || _state.value is State.WaitingWifi)

    fun dismiss() {
        _state.value = State.Silent
    }

    fun canInstallPackages(): Boolean = updater.canInstallPackages()

    /** Null when the APK is not ready or installation permission is missing. */
    fun installIntent(): Intent? {
        val ready = _state.value as? State.Ready ?: return null
        if (!updater.canInstallPackages()) {
            updater.recordInstallBlocked(ready.versionName)
            return null
        }
        return updater.installIntent(ready.apk)
    }

    fun unknownSourcesIntent(): Intent = updater.unknownSourcesSettingsIntent()
}
