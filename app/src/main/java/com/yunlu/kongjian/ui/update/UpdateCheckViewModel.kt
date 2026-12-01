package com.yunlu.kongjian.ui.update

import android.content.Context
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yunlu.kongjian.data.UpdateInfo
import com.yunlu.kongjian.data.Updater
import com.yunlu.kongjian.data.WifiOnlyBlockedException
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

/**
 * Manual "检查更新" entry point used by the 「我的」 page.
 *
 * It always bypasses the 30-minute manifest cache (a tap means "ask now"), and
 * it never downloads on its own: a newer build is only *offered*, and the user
 * decides whether to pull the APK.
 */
@HiltViewModel
class UpdateCheckViewModel @Inject constructor(
    private val updater: Updater,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    sealed interface State {
        /** Nothing on screen until the row is tapped. */
        data object Hidden : State
        data object Checking : State

        /** Channel answered; [remote] is what the server currently ships. */
        data class UpToDate(val remote: String, val checkedAt: String) : State
        data class Found(val info: UpdateInfo) : State
        data class Downloading(val versionName: String, val percent: Int) : State
        data class Ready(val versionName: String, val apk: File) : State
        data class Failed(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Hidden)
    val state: StateFlow<State> = _state.asStateFlow()

    private var lastInfo: UpdateInfo? = null

    fun check() {
        val current = _state.value
        if (current is State.Checking || current is State.Downloading) return
        viewModelScope.launch {
            _state.value = State.Checking
            updater.check(force = true)
                .onSuccess { info ->
                    if (info == null) {
                        _state.value = State.UpToDate(
                            remote = updater.lastRemoteVersion(),
                            checkedAt = updater.lastCheckText(),
                        )
                    } else {
                        lastInfo = info
                        _state.value = State.Found(info)
                    }
                }
                .onFailure { error ->
                    _state.value = State.Failed(error.message ?: error.javaClass.simpleName)
                }
        }
    }

    fun download() {
        val info = (_state.value as? State.Found)?.info ?: lastInfo ?: return
        viewModelScope.launch {
            _state.value = State.Downloading(info.versionName, 0)
            runCatching {
                updater.download(info) { percent ->
                    _state.value = State.Downloading(info.versionName, percent)
                }
            }.onSuccess { apk ->
                _state.value = State.Ready(info.versionName, apk)
            }.onFailure { error ->
                _state.value = if (error is WifiOnlyBlockedException) {
                    State.Failed("已开启「仅 Wi-Fi 下载」，当前走的是移动数据；可在设置里关掉该开关")
                } else {
                    State.Failed(error.message ?: error.javaClass.simpleName)
                }
            }
        }
    }

    /** Null when the APK is missing or the install permission was never granted. */
    fun installIntent(): Intent? {
        val ready = _state.value as? State.Ready ?: return null
        if (!updater.canInstallPackages()) return null
        return updater.installIntent(ready.apk)
    }

    fun canInstallPackages(): Boolean = updater.canInstallPackages()

    fun unknownSourcesIntent(): Intent = updater.unknownSourcesSettingsIntent()

    fun dismiss() {
        _state.value = State.Hidden
    }
}
