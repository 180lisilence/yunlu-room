package com.yunlu.kongjian.ui.update

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yunlu.kongjian.data.UpdateInfo
import com.yunlu.kongjian.data.Updater
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

/**
 * Drives the launch-time update prompt: silently ask the release channel once,
 * show a dialog only when a newer build exists, then download + install.
 */
@HiltViewModel
class UpdateViewModel @Inject constructor(
    private val updater: Updater,
) : ViewModel() {

    sealed interface State {
        /** Nothing to show (no update, or already dismissed). */
        data object Silent : State
        data class Found(val info: UpdateInfo) : State
        data class Downloading(val versionName: String, val percent: Int) : State
        data class Ready(val versionName: String, val apk: File) : State
        data class Failed(val versionName: String, val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Silent)
    val state: StateFlow<State> = _state.asStateFlow()

    private var checkedOnce = false
    private var lastInfo: UpdateInfo? = null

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
            }
        }
    }

    fun startDownload() {
        val found = _state.value as? State.Found ?: return
        val info = found.info
        _state.value = State.Downloading(info.versionName, 0)
        viewModelScope.launch {
            runCatching {
                updater.download(info) { percent ->
                    _state.value = State.Downloading(info.versionName, percent)
                }
            }.onSuccess { apk ->
                _state.value = State.Ready(info.versionName, apk)
            }.onFailure { error ->
                _state.value = State.Failed(
                    info.versionName,
                    error.message ?: error.javaClass.simpleName,
                )
            }
        }
    }

    fun retry() {
        val info = lastInfo ?: return
        _state.value = State.Downloading(info.versionName, 0)
        viewModelScope.launch {
            runCatching {
                updater.download(info) { percent ->
                    _state.value = State.Downloading(info.versionName, percent)
                }
            }.onSuccess { apk ->
                _state.value = State.Ready(info.versionName, apk)
            }.onFailure { error ->
                _state.value = State.Failed(
                    info.versionName,
                    error.message ?: error.javaClass.simpleName,
                )
            }
        }
    }

    fun dismiss() {
        _state.value = State.Silent
    }

    fun canInstallPackages(): Boolean = updater.canInstallPackages()

    /** Null when the APK is not ready or installation permission is missing. */
    fun installIntent(): Intent? {
        val ready = _state.value as? State.Ready ?: return null
        if (!updater.canInstallPackages()) return null
        return updater.installIntent(ready.apk)
    }

    fun unknownSourcesIntent(): Intent = updater.unknownSourcesSettingsIntent()
}
