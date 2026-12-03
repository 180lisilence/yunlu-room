package com.yunlu.kongjian.feature.category

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yunlu.kongjian.core.model.AppInfo
import com.yunlu.kongjian.data.AppRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** One bucket on the category page. */
data class CategoryGroup(
    val key: String,
    val title: String,
    val apps: List<AppInfo>,
) {
    val totalBytes: Long get() = apps.sumOf { it.storageBytes.takeIf { b -> b > 0L } ?: it.apkSizeBytes }
}

@HiltViewModel
class CategoryViewModel @Inject constructor(
    private val repository: AppRepository,
) : ViewModel() {

    private val _groups = MutableStateFlow<List<CategoryGroup>>(emptyList())
    val groups: StateFlow<List<CategoryGroup>> = _groups

    private val _loading = MutableStateFlow(true)
    val loading: StateFlow<Boolean> = _loading

    private val _totalApps = MutableStateFlow(0)
    val totalApps: StateFlow<Int> = _totalApps

    init {
        viewModelScope.launch {
            repository.appChanges.collect { refresh() }
        }
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _loading.value = true
            val apps = runCatching { repository.loadApps() }.getOrDefault(emptyList())
            _groups.value = buildGroups(apps)
            _totalApps.value = apps.size
            _loading.value = false
            // Fill footprints in the background so cards can show real sizes.
            runCatching {
                val footprints = withContext(Dispatchers.IO) { repository.queryAllStorage() }
                val filled = apps.map { it.copy(storageBytes = footprints[it.packageName] ?: 0L) }
                _groups.value = buildGroups(filled)
                _totalApps.value = filled.size
            }
        }
    }

    private fun buildGroups(apps: List<AppInfo>): List<CategoryGroup> {
        val buckets = apps.groupBy { categoryOf(it) }
        return ORDER.mapNotNull { (key, title) ->
            val list = buckets[key]?.sortedByDescending { it.storageBytes } ?: emptyList()
            if (list.isEmpty()) null else CategoryGroup(key, title, list)
        }
    }

    private fun categoryOf(app: AppInfo): String {
        if (app.isSystemApp) return "system"
        val hay = (app.packageName + " " + app.label).lowercase()
        return when {
            hasAny(hay, GAME) -> "game"
            hasAny(hay, MEDIA) -> "media"
            hasAny(hay, SOCIAL) -> "social"
            hasAny(hay, PHOTO) -> "photo"
            hasAny(hay, READ) -> "read"
            hasAny(hay, TOOL) -> "tool"
            else -> "other"
        }
    }

    private fun hasAny(hay: String, keys: List<String>): Boolean =
        keys.any { hay.contains(it) }

    companion object {
        private val ORDER = listOf(
            "game" to "游戏",
            "media" to "影音",
            "social" to "社交",
            "photo" to "摄影与相册",
            "read" to "阅读与学习",
            "tool" to "工具",
            "other" to "其他应用",
            "system" to "系统应用",
        )

        private val GAME = listOf("game", "gaming", "游戏", "playstation", ".mihoyo", "tencent.tmgp")
        private val MEDIA = listOf(
            "music", "video", "player", "movie", "tv.", "bilibili", "douyin", "kuaishou",
            "iqiyi", "youku", "netcast", "audio", "podcast", "音乐", "视频", "影音",
        )
        private val SOCIAL = listOf(
            "chat", "message", "messenger", "wechat", "weixin", "tencent.mobileqq",
            "telegram", "whatsapp", "weibo", "dingtalk", "feishu", "lark", "mail",
            "社交", "聊天", "通讯",
        )
        private val PHOTO = listOf("camera", "photo", "gallery", "album", "相册", "相机", "摄影")
        private val READ = listOf("book", "read", "dict", "learn", "study", "阅读", "学习", "词典")
        private val TOOL = listOf(
            "tool", "file", "manager", "clean", "scan", "pdf", "note", "calc", "keyboard",
            "vpn", "proxy", "browser", "browser", "工具", "助手", "管理",
        )
    }
}
