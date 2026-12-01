package com.yunlu.kongjian.feature.usage

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yunlu.kongjian.data.AppRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** One row of the weekly report. */
data class UsageRow(
    val packageName: String,
    val label: String,
    val foregroundMs: Long,
    val launches: Int,
)

data class WeeklyState(
    val loading: Boolean = true,
    val permissionGranted: Boolean = false,
    val totalMs: Long = 0L,
    val totalLaunches: Int = 0,
    val rows: List<UsageRow> = emptyList(),
)

@HiltViewModel
class UsageViewModel @Inject constructor(
    private val repository: AppRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(WeeklyState())
    val state: StateFlow<WeeklyState> = _state

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true)
            val granted = repository.hasUsageStatsPermission()
            if (!granted) {
                _state.value = WeeklyState(loading = false, permissionGranted = false)
                return@launch
            }
            val apps = runCatching { repository.loadApps() }.getOrDefault(emptyList())
            val usage = runCatching { repository.queryUsageSince(7) }.getOrDefault(emptyMap())
            val labels = apps.associate { it.packageName to it.label }
            val rows = usage.entries
                .mapNotNull { (pkg, info) ->
                    if (info.totalForegroundMs <= 0L && info.launchCount <= 0) return@mapNotNull null
                    UsageRow(
                        packageName = pkg,
                        label = labels[pkg] ?: pkg,
                        foregroundMs = info.totalForegroundMs,
                        launches = info.launchCount,
                    )
                }
                .sortedByDescending { it.foregroundMs }
            _state.value = WeeklyState(
                loading = false,
                permissionGranted = true,
                totalMs = rows.sumOf { it.foregroundMs },
                totalLaunches = rows.sumOf { it.launches },
                rows = rows,
            )
        }
    }
}
