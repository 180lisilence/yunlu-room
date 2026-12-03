package com.yunlu.kongjian.feature.storage

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yunlu.kongjian.data.AppRepository
import com.yunlu.kongjian.core.model.DeviceStorage
import com.yunlu.kongjian.feature.applist.StorageSummary
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Backs the global storage page (V3 B1). Aggregates device totals and the
 * per-app footprint summary by re-using [AppRepository] (its 60s storage cache
 * makes this cheap when the list already populated it).
 */
@HiltViewModel
class StorageViewModel @Inject constructor(
    private val repository: AppRepository,
    @dagger.hilt.android.qualifiers.ApplicationContext private val appContext: android.content.Context,
) : ViewModel() {

    private val _device = MutableStateFlow<DeviceStorage?>(null)
    val device: StateFlow<DeviceStorage?> = _device.asStateFlow()

    private val _summary = MutableStateFlow(StorageSummary(0, 0, 0))
    val summary: StateFlow<StorageSummary> = _summary.asStateFlow()

    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    /** Daily used-storage snapshots: 7-day and 30-day windows (oldest first). */
    private val _trend7 = MutableStateFlow<List<com.yunlu.kongjian.core.util.StoragePoint>>(emptyList())
    val trend7: StateFlow<List<com.yunlu.kongjian.core.util.StoragePoint>> = _trend7.asStateFlow()

    private val _trend30 = MutableStateFlow<List<com.yunlu.kongjian.core.util.StoragePoint>>(emptyList())
    val trend30: StateFlow<List<com.yunlu.kongjian.core.util.StoragePoint>> = _trend30.asStateFlow()

    init { load() }

    fun load() {
        viewModelScope.launch {
            _isLoading.value = true
            val device = runCatching { repository.queryDeviceStorage() }.getOrNull()
            _device.value = device
            if (device != null) {
                com.yunlu.kongjian.core.util.StorageHistory.record(appContext, device.usedBytes)
            }
            _trend30.value = com.yunlu.kongjian.core.util.StorageHistory.lastDays(appContext, 30)
            _trend7.value = _trend30.value.takeLast(7)
            val apps = runCatching { repository.loadApps() }.getOrDefault(emptyList())
            val measured = runCatching { repository.queryAllStorage() }.getOrDefault(emptyMap())
            // Mirror the list page: without the usage-stats grant storage stats
            // can still return a few non-zero packages, so judge by permission
            // first and use "all zero" only as a fallback for quiet ROMs.
            val usageAllowed = runCatching {
                repository.hasUsageStatsPermission()
            }.getOrDefault(false)
            val statsUnreadable = !usageAllowed || measured.values.none { it > 0L }
            val footprints = if (statsUnreadable) {
                runCatching { repository.queryApkSizes() }.getOrDefault(emptyMap())
            } else {
                measured
            }
            var userTotal = 0L
            var systemTotal = 0L
            apps.forEach { app ->
                val total = footprints[app.packageName] ?: 0L
                if (app.isSystemApp) systemTotal += total else userTotal += total
            }
            val cacheTotal = if (statsUnreadable) {
                0L
            } else {
                runCatching { repository.queryCacheTotal() }.getOrDefault(0L)
            }
            _summary.value = StorageSummary(
                userTotalBytes = userTotal,
                systemTotalBytes = systemTotal,
                cacheTotalBytes = cacheTotal,
                estimateOnly = statsUnreadable,
                cacheReadable = !statsUnreadable,
            )
            _isLoading.value = false
        }
    }
}
