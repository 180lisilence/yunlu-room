package com.yunlu.kongjian.feature.privacy

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yunlu.kongjian.core.AppLinks

/**
 * The full privacy statement, reachable from settings. Written as plain
 * statements instead of legal boilerplate: this app reads a lot locally, and the
 * honest answer to "what do you collect" is "nothing leaves the device".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacyScreen(onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("隐私说明", fontSize = 20.sp, fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Spacer(Modifier.height(8.dp))

            Section(
                "一句话结论",
                "云麓空间把所有数据都留在你的手机上。没有账号、没有服务端数据库、不上传应用列表、使用时长或文件清单。",
            )
            Section(
                "读取哪些信息",
                "· 已安装应用：包名、名称、版本、图标、签名指纹、占用空间 —— 用于列表、详情与排序。\n" +
                    "· 应用使用时长与最近使用时间：需要「使用情况访问」权限，用于「多久没用」这类建议。\n" +
                    "· 存储目录中的文件清单：需要「所有文件访问」权限，用于垃圾、重复文件、卸载残留扫描。",
            )
            Section(
                "是否上传",
                "不上传。所有扫描、比对（含重复文件的 SHA-256 计算）都在本机完成，结果只写在本机内存与本地文件里。",
            )
            Section(
                "存放在哪里",
                "· 应用设置与白名单：应用私有目录的 SharedPreferences。\n" +
                    "· 清理记录与回收站索引：本机存储的 .yunlu_trash 目录。\n" +
                    "· 无需登录，因此没有云端副本。",
            )
            Section(
                "删除方式",
                "清理不会直接抹掉文件，而是先移动到 .yunlu_trash 回收站，7 天后自动清除；" +
                    "你也可以在「空间清理 → 回收站」里手动恢复或立即清空。" +
                    "清理记录可在同一入口逐条查看并清空。",
            )
            Section(
                "权限用途",
                "· 「所有文件访问」：只用于扫描与移动上述目录中的文件。\n" +
                    "· 「使用情况访问」：只读取应用的最后使用时间。\n" +
                    "· 通知权限：仅用于更新下载的前台服务提示。\n" +
                    "· Shizuku（可选）：用于静默停用、静默卸载、清缓存，不装也不影响基础功能。",
            )
            Section(
                "网络请求",
                "仅在检查更新时访问更新地址 ${AppLinks.MANIFEST_URL} 与镜像，用于获取版本号、包大小与 SHA-256；" +
                    "GitHub 仅在你主动打开官网时通过浏览器访问。下载过程不携带任何设备或应用数据。",
            )
            Section(
                "第三方",
                "不接入广告、统计、推送、支付、地图 SDK。崩溃信息只写在本机，由你决定是否手动发送。",
            )
            Section(
                "变更与联系方式",
                "本说明随版本更新，重要变更会在更新说明里写清。发现问题可通过 GitHub 仓库 ${AppLinks.REPO_NAME} 提 issue。",
            )

            Spacer(Modifier.height(28.dp))
            Text(
                text = "最后更新：2026-12",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Section(title: String, body: String) {
    Text(
        text = title,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 18.dp, bottom = 6.dp),
    )
    Text(
        text = body,
        fontSize = 13.sp,
        lineHeight = 20.sp,
        color = MaterialTheme.colorScheme.onSurface,
    )
}
