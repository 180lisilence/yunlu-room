package com.yunlu.kongjian.feature.boost

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yunlu.kongjian.core.util.formatFileSize

@Composable
fun BoostScreen(
    onOpenClean: () -> Unit = {},
    viewModel: BoostViewModel = hiltViewModel(),
) {
    val mem by viewModel.memory.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val junk by viewModel.junk.collectAsStateWithLifecycle()
    val scanning by viewModel.scanning.collectAsStateWithLifecycle()
    val cacheRows by viewModel.cacheRows.collectAsStateWithLifecycle()
    val cacheLoading by viewModel.cacheLoading.collectAsStateWithLifecycle()
    val cacheReadable by viewModel.cacheReadable.collectAsStateWithLifecycle()
    val shared by viewModel.sharedAccess.collectAsStateWithLifecycle()
    val message by viewModel.resultMessage.collectAsStateWithLifecycle()

    var tab by remember { mutableIntStateOf(0) }

    LaunchedEffect(tab) {
        if (tab == 1 && cacheRows.isEmpty()) viewModel.loadCacheRows()
        if (tab == 0) viewModel.refreshAccessState()
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "清理与加速",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "垃圾文件 · 应用缓存 · 内存",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        MemoryCard(mem.availBytes, mem.totalBytes, mem.usedFraction, mem.lowMemory)

        Spacer(Modifier.height(10.dp))

        Surface(
            shape = RoundedCornerShape(4.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .clickable(onClick = onOpenClean),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "空间清理",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "应用数据 · 应用卸载 · 大文件 · 微信 / QQ 专清",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = "›",
                    fontSize = 18.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        TabRow(
            selectedTabIndex = tab,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.primary,
        ) {
            Tab(
                selected = tab == 0,
                onClick = { tab = 0 },
                text = { Text("垃圾清理", fontSize = 14.sp) },
            )
            Tab(
                selected = tab == 1,
                onClick = { tab = 1 },
                text = { Text("应用缓存", fontSize = 14.sp) },
            )
        }

        Box(modifier = Modifier.weight(1f)) {
            if (tab == 0) {
                JunkTab(
                    shared = shared,
                    scanning = scanning,
                    busy = busy,
                    junk = junk,
                    onRequestAccess = viewModel::requestSharedAccess,
                    onScan = viewModel::scanJunk,
                    onToggle = viewModel::toggleJunk,
                    onDelete = viewModel::deleteJunk,
                )
            } else {
                CacheTab(
                    rows = cacheRows,
                    loading = cacheLoading,
                    statsReadable = cacheReadable,
                    busy = busy,
                    shellReady = viewModel.shellReady,
                    onRefresh = viewModel::loadCacheRows,
                    onOpen = viewModel::openAppStorage,
                    onSilent = viewModel::silentClearAll,
                )
            }
        }

        message?.let {
            Text(
                text = it,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun MemoryCard(avail: Long, total: Long, fraction: Float, low: Boolean) {
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = "${avail / 1024 / 1024} MB",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = " 可用 / 共 ${total / 1024 / 1024} MB",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth().height(5.dp),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "已占用 ${(fraction * 100).toInt()}%" +
                    (if (low) " · 系统正在低内存状态" else ""),
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun JunkTab(
    shared: Boolean,
    scanning: Boolean,
    busy: Boolean,
    junk: List<com.yunlu.kongjian.data.JunkItem>,
    onRequestAccess: () -> Unit,
    onScan: () -> Unit,
    onToggle: (String) -> Unit,
    onDelete: () -> Unit,
) {
    val selectedBytes = junk.filter { it.checked }.sumOf { it.bytes }
    val selectedCount = junk.count { it.checked }
    var confirmOpen by remember { mutableStateOf(false) }
    val context = LocalContext.current

    Column(modifier = Modifier.fillMaxSize()) {
        if (!shared) {
            Surface(
                shape = RoundedCornerShape(4.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 1.dp,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "还没拿到「所有文件访问」权限",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "没有它暂不能扫描公共存储目录；授权后可以扫 Download、缩略图缓存和残留安装包。这个权限只用于清扫，不读你的文件内容。",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = onRequestAccess,
                        shape = RoundedCornerShape(4.dp),
                    ) { Text("去授权") }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (scanning) "扫描中…" else "可清理 ${formatFileSize(context, selectedBytes)}",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "共 ${junk.size} 项垃圾，已勾选 $selectedCount 项",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedButton(
                onClick = onScan,
                enabled = !scanning && !busy,
                shape = RoundedCornerShape(4.dp),
            ) { Text(if (scanning) "扫描…" else "重新扫描") }
            Spacer(Modifier.width(8.dp))
            val cleanReady = !busy && selectedCount > 0
            Button(
                onClick = { confirmOpen = true },
                enabled = cleanReady,
                shape = RoundedCornerShape(4.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    // 不可点时不再是一片灰：保留品牌色的浅底 + 描边，让按钮边界仍然清晰。
                    disabledContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.20f),
                    disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f),
                ),
                modifier = Modifier.border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.primary.copy(
                        alpha = if (cleanReady) 0f else 0.55f,
                    ),
                    shape = RoundedCornerShape(4.dp),
                ),
            ) { Text(if (busy) "清理中…" else "立即清理") }
        }

        if (scanning) {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else if (junk.isEmpty()) {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                Text("没扫到可清理的东西", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(junk, key = { it.path }) { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onToggle(item.path) }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = item.checked, onCheckedChange = { onToggle(item.path) })
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.label,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = item.category.title + " · " + item.path,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = formatFileSize(context, item.bytes),
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    if (confirmOpen) {
        AlertDialog(
            onDismissRequest = { confirmOpen = false },
            title = { Text("确认清理 $selectedCount 项？") },
            text = {
                Text(
                    text = "将移动 ${formatFileSize(context, selectedBytes)} 到回收站，7 天内可在「空间清理 → 回收站」恢复。",
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmOpen = false
                        onDelete()
                    },
                ) { Text("移动并清理") }
            },
            dismissButton = {
                TextButton(onClick = { confirmOpen = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun CacheTab(
    rows: List<CacheRow>,
    loading: Boolean,
    statsReadable: Boolean?,
    busy: Boolean,
    shellReady: Boolean,
    onRefresh: () -> Unit,
    onOpen: (String) -> Unit,
    onSilent: () -> Unit,
) {
    val context = LocalContext.current
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "缓存合计",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = formatFileSize(context, rows.sumOf { it.cacheBytes }),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            OutlinedButton(
                onClick = onRefresh,
                enabled = !loading && !busy,
                shape = RoundedCornerShape(4.dp),
            ) { Text(if (loading) "读取…" else "刷新") }
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = onSilent,
                enabled = shellReady && !busy && !loading,
                shape = RoundedCornerShape(4.dp),
            ) { Text("静默清理") }
        }

        Text(
            text = if (shellReady) {
                "Shizuku 已连接，可以静默清理；也可以点任意应用跳到系统存储页手动清。"
            } else {
                "没有 Shizuku，这里只显示占用；点应用会跳转到它的系统存储页，由你确认清理。"
            },
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp),
        )

        Spacer(Modifier.height(8.dp))

        when {
            loading -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            rows.isEmpty() -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(
                    // "Can't read" and "nothing there" look identical in the
                    // list; the sentence has to say which one happened.
                    text = if (statsReadable == false) {
                        "没有读取应用缓存的权限，需要在系统设置里打开「使用情况访问」"
                    } else {
                        "当前没有应用缓存需要清理"
                    },
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 12.dp),
            ) {
                items(rows, key = { it.packageName }) { row ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpen(row.packageName) }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = row.label,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = row.packageName,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = formatFileSize(context, row.cacheBytes),
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "  ›",
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
