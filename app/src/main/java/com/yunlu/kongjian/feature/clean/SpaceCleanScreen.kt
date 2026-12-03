package com.yunlu.kongjian.feature.clean

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yunlu.kongjian.data.CleanRecord
import com.yunlu.kongjian.data.JunkItem
import com.yunlu.kongjian.data.MessengerKind
import com.yunlu.kongjian.data.TrashEntry
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val ICON_GREEN = Color(0xFF2ED3A2)
private val ICON_BLUE = Color(0xFF4F8BFF)
private val ICON_ORANGE = Color(0xFFF2A93B)
private val ICON_PURPLE = Color(0xFF9B7BFF)
private val ICON_CYAN = Color(0xFF35C8D6)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpaceCleanScreen(
    onBack: () -> Unit,
    viewModel: SpaceCleanViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var section by remember { mutableStateOf<CleanSection?>(null) }

    // The screen used to open with loading = true and never start the scan: the
    // ViewModel only exposes refresh(), nothing called it from here, so the page
    // sat on "正在扫描…" forever. Kick it off once per visit.
    LaunchedEffect(Unit) { viewModel.refresh() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("空间清理", fontSize = 20.sp, fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        if (state.loading) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = state.scanStage?.let { "正在扫描 · $it" } ?: "正在扫描…",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else if (section != null) {
            SectionList(
                section = section!!,
                state = state,
                modifier = Modifier.padding(padding),
                onBack = { section = null },
                onToggle = viewModel::toggle,
                onDelete = { viewModel.requestDelete(it) },
                onOpenApp = viewModel::openAppInfo,
                onUninstall = viewModel::uninstall,
                onExclude = viewModel::exclude,
                onRemoveExclude = viewModel::removeExclude,
                onClearExcludes = viewModel::clearExcludes,
                onRestore = viewModel::restoreEntry,
                onPurgeTrash = viewModel::purgeTrash,
                onClearLog = viewModel::clearLog,
                onUndo = viewModel::undoLast,
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState()),
            ) {
                Hero(
                    reclaimableMb = state.reclaimable / 1024 / 1024,
                    reclaimable = state.reclaimable,
                    enhanced = state.enhanced,
                )
                StorageBar(state.usedBytes, state.totalBytes, state.freeBytes, state.usedFraction)

                EnhancedCard(
                    enhanced = state.enhanced,
                    sharedAccess = state.sharedAccess,
                    onToggle = viewModel::setEnhanced,
                )

                if (state.canUndo) {
                    UndoRow(onUndo = viewModel::undoLast, busy = state.scanning)
                }

                Spacer(Modifier.height(18.dp))
                Text(
                    text = "应用管理",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 20.dp),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(6.dp))
                CleanRow(
                    color = ICON_GREEN,
                    glyph = Glyph.SHIELD,
                    title = "应用数据",
                    value = mb(state.appCacheBytes),
                    onClick = { section = CleanSection.APP_DATA },
                )
                CleanRow(
                    color = ICON_BLUE,
                    glyph = Glyph.TRASH,
                    title = "应用卸载",
                    value = mb(state.uninstallBytes),
                    onClick = { section = CleanSection.UNINSTALL },
                )

                if (state.enhanced) {
                    Spacer(Modifier.height(18.dp))
                    Text(
                        text = "深度清理",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 20.dp),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(6.dp))
                    CleanRow(
                        color = ICON_ORANGE,
                        glyph = Glyph.DOC,
                        title = "大文件清理",
                        value = mb(state.bigBytes),
                        onClick = { section = CleanSection.BIG_FILE },
                    )
                    CleanRow(
                        color = ICON_PURPLE,
                        glyph = Glyph.COPY,
                        title = "重复文件",
                        value = mb(state.duplicateBytes),
                        onClick = { section = CleanSection.DUPLICATE },
                    )
                    CleanRow(
                        color = ICON_CYAN,
                        glyph = Glyph.FOLDER,
                        title = "空文件夹",
                        value = "${state.emptyDirCount} 个",
                        onClick = { section = CleanSection.EMPTY_DIR },
                    )
                    CleanRow(
                        color = ICON_GREEN,
                        glyph = Glyph.TRASH,
                        title = "卸载残留",
                        value = mb(state.residualBytes),
                        onClick = { section = CleanSection.RESIDUAL },
                    )
                    CleanRow(
                        color = ICON_BLUE,
                        glyph = Glyph.BOX,
                        title = "安装包与压缩包",
                        value = mb(state.archiveBytes),
                        onClick = { section = CleanSection.ARCHIVE },
                    )

                    Spacer(Modifier.height(18.dp))
                    Text(
                        text = "手机管家",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 20.dp),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        HouseCard(
                            title = "微信专清",
                            bytes = state.wechatBytes,
                            tint = Color(0xFF2FA35C),
                            modifier = Modifier.weight(1f),
                            onClick = { section = CleanSection.WECHAT },
                        )
                        HouseCard(
                            title = "QQ 专清",
                            bytes = state.qqBytes,
                            tint = Color(0xFF3D74C9),
                            modifier = Modifier.weight(1f),
                            onClick = { section = CleanSection.QQ },
                        )
                    }

                    Spacer(Modifier.height(18.dp))
                    Text(
                        text = "回收站与记录",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 20.dp),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(6.dp))
                    CleanRow(
                        color = ICON_ORANGE,
                        glyph = Glyph.BOX,
                        title = "回收站",
                        value = if (state.trash.isEmpty()) "空" else {
                            "${state.trash.size} 项 · ${mb(state.trashBytes)}"
                        },
                        onClick = { section = CleanSection.TRASH },
                    )
                    CleanRow(
                        color = ICON_BLUE,
                        glyph = Glyph.DOC,
                        title = "清理记录",
                        value = if (state.logs.isEmpty()) "空" else "${state.logs.size} 次",
                        onClick = { section = CleanSection.LOG },
                    )
                    CleanRow(
                        color = ICON_CYAN,
                        glyph = Glyph.FOLDER,
                        title = "排除项",
                        value = if (state.whitelist.isEmpty()) "未设置" else "${state.whitelist.size} 条",
                        onClick = { section = CleanSection.WHITELIST },
                    )
                } else {
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "基础模式：应用列表、权限、系统卸载照常可用；清理、专清与残留扫描需要开启增强模式。",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp),
                    )
                }

                state.message?.let {
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = it,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp),
                    )
                }

                if (!state.sharedAccess) {
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "未授予「所有文件访问」，暂不能扫描公共存储目录（Download、缩略图、残留等）；应用列表、权限查看与系统卸载不受影响。",
                            fontSize = 11.sp,
                            modifier = Modifier.weight(1f),
                            color = MaterialTheme.colorScheme.error,
                        )
                        Button(onClick = viewModel::requestAccess, shape = RoundedCornerShape(4.dp)) {
                            Text("去授权", fontSize = 12.sp)
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }

        // 首次进入说明：讲清基础/增强两种模式分别要什么权限，避免一上来就弹系统授权页。
        if (state.introVisible) {
            AlertDialog(
                onDismissRequest = viewModel::dismissIntro,
                title = { Text("先选一种模式") },
                text = {
                    Column {
                        Text(
                            text = "基础模式：应用列表、权限查看、签名指纹、系统卸载都能用，不申请任何特殊权限。",
                            fontSize = 13.sp,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "增强模式：额外申请「所有文件访问」，用于垃圾清理、重复文件、卸载残留、微信/QQ 专清。所有扫描与删除都在本机完成，不上传任何数据。",
                            fontSize = 13.sp,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "清理会先把内容移到回收站，7 天内可恢复；随时可以在设置里退回基础模式。",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            viewModel.dismissIntro()
                            viewModel.setEnhanced(true)
                        },
                    ) { Text("开启增强模式") }
                },
                dismissButton = {
                    TextButton(onClick = viewModel::dismissIntro) { Text("先用基础模式") }
                },
            )
        }

        // 二次确认：把即将移动的条数、体积和前几条完整路径摆出来。
        val pending = state.pending
        if (pending != null) {
            AlertDialog(
                onDismissRequest = viewModel::cancelDelete,
                title = { Text("确认清理 ${pending.count} 项？") },
                text = {
                    Column(modifier = Modifier.height(300.dp)) {
                        Text(
                            text = "将移动 ${mb(pending.bytes)} 到回收站（保留 7 天，可恢复）。",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.height(8.dp))
                        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                            pending.paths.forEach { path ->
                                Text(
                                    text = path,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(4.dp))
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = viewModel::confirmDelete) { Text("移动并清理") }
                },
                dismissButton = {
                    TextButton(onClick = viewModel::cancelDelete) { Text("取消") }
                },
            )
        }
    }
}

@Composable
private fun Hero(reclaimableMb: Long, reclaimable: Long, enhanced: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(modifier = Modifier.size(64.dp)) {
            val w = size.width
            drawCircle(color = ICON_BLUE.copy(alpha = 0.12f), radius = w * 0.5f)
            val body = Path().apply {
                moveTo(w * 0.30f, w * 0.42f)
                lineTo(w * 0.70f, w * 0.42f)
                lineTo(w * 0.64f, w * 0.76f)
                lineTo(w * 0.36f, w * 0.76f)
                close()
            }
            drawPath(body, ICON_BLUE, style = Stroke(width = 2.2f * density))
            drawLine(
                ICON_BLUE, Offset(w * 0.26f, w * 0.34f), Offset(w * 0.74f, w * 0.34f),
                strokeWidth = 2.2f * density,
            )
            drawLine(
                ICON_BLUE, Offset(w * 0.44f, w * 0.24f), Offset(w * 0.56f, w * 0.24f),
                strokeWidth = 2.2f * density,
            )
        }
        Spacer(Modifier.width(14.dp))
        Column {
            Text(
                text = when {
                    !enhanced -> "基础模式"
                    reclaimable > 0 -> "可以清理出 ${reclaimableMb} MB"
                    else -> "手机很干净"
                },
                fontSize = 19.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = if (enhanced) "深度清理可释放更多空间" else "开启增强模式后才能扫描垃圾",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * The base/enhanced switch. It sits at the top of the screen instead of hiding
 * inside settings, because the choice changes what the whole page can do.
 */
@Composable
private fun EnhancedCard(
    enhanced: Boolean,
    sharedAccess: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (enhanced) "增强模式" else "基础模式",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = when {
                        enhanced && !sharedAccess -> "已开启，但还没拿到「所有文件访问」，扫描结果会为空"
                        enhanced -> "扫描与清理已启用，删除先进回收站"
                        else -> "只做应用管理；需扫描存储时再开启"
                    },
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = enhanced, onCheckedChange = onToggle)
        }
    }
}

@Composable
private fun UndoRow(onUndo: () -> Unit, busy: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "上次清理的内容还在回收站，可撤销",
            fontSize = 12.sp,
            modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = onUndo, enabled = !busy) {
            Text("撤销", fontSize = 12.sp)
        }
    }
}

@Composable
private fun StorageBar(used: Long, total: Long, free: Long, fraction: Float) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                text = "已使用 ${gb(used)}/${gb(total)}",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "剩余：${gb(free)}",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(10.dp))
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier.fillMaxWidth().height(8.dp),
            color = ICON_BLUE,
            trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = "已使用 ${(fraction * 100).toInt()}%",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CleanRow(
    color: Color,
    glyph: Glyph,
    title: String,
    value: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlyphIcon(glyph, color)
        Spacer(Modifier.width(14.dp))
        Text(
            text = title,
            fontSize = 16.sp,
            modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = value,
            fontSize = 13.sp,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "  ›",
            fontSize = 16.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun HouseCard(
    title: String,
    bytes: Long,
    tint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = tint.copy(alpha = 0.16f),
        modifier = modifier.clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlyphIcon(if (title.startsWith("微")) Glyph.BUBBLE else Glyph.PENGUIN, tint)
            Spacer(Modifier.width(10.dp))
            Column {
                Text(
                    text = title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = mb(bytes),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private enum class Glyph { SHIELD, TRASH, DOC, BUBBLE, PENGUIN, COPY, FOLDER, BOX }

@Composable
private fun GlyphIcon(glyph: Glyph, color: Color) {
    Canvas(modifier = Modifier.size(30.dp)) {
        val w = size.width
        val sw = 2.0f * density
        when (glyph) {
            Glyph.SHIELD -> {
                val p = Path().apply {
                    moveTo(w * 0.5f, w * 0.16f)
                    lineTo(w * 0.82f, w * 0.30f)
                    lineTo(w * 0.82f, w * 0.56f)
                    quadraticBezierTo(w * 0.5f, w * 0.86f, w * 0.18f, w * 0.56f)
                    lineTo(w * 0.18f, w * 0.30f)
                    close()
                }
                drawPath(p, color, style = Stroke(width = sw))
                val check = Path().apply {
                    moveTo(w * 0.36f, w * 0.48f)
                    lineTo(w * 0.48f, w * 0.60f)
                    lineTo(w * 0.66f, w * 0.38f)
                }
                drawPath(check, color, style = Stroke(width = sw))
            }
            Glyph.TRASH -> {
                drawRoundRect(
                    color, Offset(w * 0.26f, w * 0.34f), Size(w * 0.48f, w * 0.50f),
                    CornerRadius(4f * density), style = Stroke(width = sw),
                )
                drawLine(
                    color, Offset(w * 0.18f, w * 0.26f), Offset(w * 0.82f, w * 0.26f),
                    strokeWidth = sw,
                )
                drawLine(
                    color, Offset(w * 0.40f, w * 0.14f), Offset(w * 0.60f, w * 0.14f),
                    strokeWidth = sw,
                )
            }
            Glyph.DOC -> {
                val p = Path().apply {
                    moveTo(w * 0.28f, w * 0.14f)
                    lineTo(w * 0.62f, w * 0.14f)
                    lineTo(w * 0.78f, w * 0.32f)
                    lineTo(w * 0.78f, w * 0.86f)
                    lineTo(w * 0.28f, w * 0.86f)
                    close()
                }
                drawPath(p, color, style = Stroke(width = sw))
                for (i in 0..2) {
                    val y = w * (0.48f + i * 0.14f)
                    drawLine(color, Offset(w * 0.38f, y), Offset(w * 0.68f, y), strokeWidth = sw)
                }
            }
            Glyph.BUBBLE -> {
                drawCircle(color, radius = w * 0.30f, center = Offset(w * 0.42f, w * 0.44f),
                    style = Stroke(width = sw))
                drawCircle(color, radius = w * 0.22f, center = Offset(w * 0.66f, w * 0.64f),
                    style = Stroke(width = sw))
            }
            Glyph.PENGUIN -> {
                drawCircle(color, radius = w * 0.24f, center = Offset(w * 0.5f, w * 0.40f),
                    style = Stroke(width = sw))
                val body = Path().apply {
                    moveTo(w * 0.26f, w * 0.84f)
                    quadraticBezierTo(w * 0.5f, w * 0.52f, w * 0.74f, w * 0.84f)
                }
                drawPath(body, color, style = Stroke(width = sw))
            }
            Glyph.COPY -> {
                drawRoundRect(
                    color, Offset(w * 0.20f, w * 0.20f), Size(w * 0.44f, w * 0.54f),
                    CornerRadius(3f * density), style = Stroke(width = sw),
                )
                drawRoundRect(
                    color, Offset(w * 0.36f, w * 0.30f), Size(w * 0.44f, w * 0.54f),
                    CornerRadius(3f * density), style = Stroke(width = sw),
                )
            }
            Glyph.FOLDER -> {
                val p = Path().apply {
                    moveTo(w * 0.16f, w * 0.34f)
                    lineTo(w * 0.40f, w * 0.34f)
                    lineTo(w * 0.48f, w * 0.44f)
                    lineTo(w * 0.84f, w * 0.44f)
                    lineTo(w * 0.84f, w * 0.78f)
                    lineTo(w * 0.16f, w * 0.78f)
                    close()
                }
                drawPath(p, color, style = Stroke(width = sw))
            }
            Glyph.BOX -> {
                drawRect(
                    color, Offset(w * 0.20f, w * 0.36f), Size(w * 0.60f, w * 0.44f),
                    style = Stroke(width = sw),
                )
                drawLine(color, Offset(w * 0.20f, w * 0.36f), Offset(w * 0.34f, w * 0.20f),
                    strokeWidth = sw)
                drawLine(color, Offset(w * 0.80f, w * 0.36f), Offset(w * 0.66f, w * 0.20f),
                    strokeWidth = sw)
                drawLine(color, Offset(w * 0.34f, w * 0.20f), Offset(w * 0.66f, w * 0.20f),
                    strokeWidth = sw)
                drawLine(color, Offset(w * 0.50f, w * 0.36f), Offset(w * 0.50f, w * 0.80f),
                    strokeWidth = sw)
            }
        }
    }
}

@Composable
private fun SectionList(
    section: CleanSection,
    state: CleanState,
    modifier: Modifier,
    onBack: () -> Unit,
    onToggle: (String) -> Unit,
    onDelete: (CleanSection) -> Unit,
    onOpenApp: (String) -> Unit,
    onUninstall: (String) -> Unit,
    onExclude: (JunkItem) -> Unit,
    onRemoveExclude: (String) -> Unit,
    onClearExcludes: () -> Unit,
    onRestore: (TrashEntry) -> Unit,
    onPurgeTrash: () -> Unit,
    onClearLog: () -> Unit,
    onUndo: () -> Unit,
) {
    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "‹ ${sectionTitle(section)}",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f).clickable(onClick = onBack),
                color = MaterialTheme.colorScheme.primary,
            )
            if (section != CleanSection.UNINSTALL && !section.isReadOnly()) {
                Button(
                    onClick = { onDelete(section) },
                    shape = RoundedCornerShape(4.dp),
                    enabled = !state.scanning,
                ) { Text(if (state.scanning) "处理中…" else "清理选中项", fontSize = 12.sp) }
            }
            if (section == CleanSection.TRASH && state.trash.isNotEmpty()) {
                TextButton(onClick = onPurgeTrash) { Text("清空回收站", fontSize = 12.sp) }
            }
            if (section == CleanSection.LOG && state.logs.isNotEmpty()) {
                TextButton(onClick = onClearLog) { Text("清空记录", fontSize = 12.sp) }
            }
            if (section == CleanSection.WHITELIST && state.whitelist.isNotEmpty()) {
                TextButton(onClick = onClearExcludes) { Text("全部移除", fontSize = 12.sp) }
            }
        }

        when (section) {
            CleanSection.APP_DATA -> AppList(
                rows = state.appCacheRows,
                actionLabel = "清除缓存",
                onAction = onOpenApp,
            )
            CleanSection.UNINSTALL -> AppList(
                rows = state.uninstallRows,
                actionLabel = "卸载",
                onAction = onUninstall,
            )
            CleanSection.BIG_FILE -> JunkList(state.bigFiles, onToggle, onExclude)
            CleanSection.WECHAT -> JunkList(state.wechatItems, onToggle, onExclude)
            CleanSection.QQ -> JunkList(state.qqItems, onToggle, onExclude)
            CleanSection.DUPLICATE -> JunkList(state.duplicateFiles, onToggle, onExclude)
            CleanSection.EMPTY_DIR -> JunkList(state.emptyDirs, onToggle, onExclude, unit = "个")
            CleanSection.RESIDUAL -> JunkList(state.residualDirs, onToggle, onExclude)
            CleanSection.ARCHIVE -> JunkList(state.archives, onToggle, onExclude)
            CleanSection.TRASH -> TrashList(state.trash, onRestore)
            CleanSection.LOG -> LogList(state.logs, onUndo)
            CleanSection.WHITELIST -> WhitelistList(state.whitelist, onRemoveExclude)
        }

        state.message?.let {
            Text(
                text = it,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }
    }
}

private fun CleanSection.isReadOnly(): Boolean = when (this) {
    CleanSection.TRASH, CleanSection.LOG, CleanSection.WHITELIST, CleanSection.APP_DATA,
    CleanSection.UNINSTALL -> true
    else -> false
}

private fun sectionTitle(section: CleanSection): String = when (section) {
    CleanSection.APP_DATA -> "应用数据"
    CleanSection.UNINSTALL -> "应用卸载"
    CleanSection.BIG_FILE -> "大文件清理"
    CleanSection.WECHAT -> "微信专清"
    CleanSection.QQ -> "QQ 专清"
    CleanSection.DUPLICATE -> "重复文件"
    CleanSection.EMPTY_DIR -> "空文件夹"
    CleanSection.RESIDUAL -> "卸载残留"
    CleanSection.ARCHIVE -> "安装包与压缩包"
    CleanSection.TRASH -> "回收站"
    CleanSection.LOG -> "清理记录"
    CleanSection.WHITELIST -> "排除项"
}

@Composable
private fun AppList(rows: List<CleanAppRow>, actionLabel: String, onAction: (String) -> Unit) {
    if (rows.isEmpty()) {
        Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
            Text("没有数据（可能需要「使用情况访问」权限）", fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    LazyColumn(contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp)) {
        items(rows, key = { it.packageName }) { row ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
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
                        text = buildString {
                            append(mb(row.bytes))
                            row.daysUnused?.let { append(" · ${it} 天未使用") }
                        },
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = actionLabel,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clickable { onAction(row.packageName) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun JunkList(
    items: List<JunkItem>,
    onToggle: (String) -> Unit,
    onExclude: ((JunkItem) -> Unit)? = null,
    unit: String? = null,
) {
    if (items.isEmpty()) {
        Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
            Text("没有扫到内容", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
        items(items, key = { it.path }) { item ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggle(item.path) }
                    .padding(vertical = 4.dp),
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
                        text = item.path,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = if (unit != null) "空$unit" else mb(item.bytes),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (onExclude != null) {
                    TextButton(onClick = { onExclude(item) }) {
                        Text("排除", fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun TrashList(entries: List<TrashEntry>, onRestore: (TrashEntry) -> Unit) {
    if (entries.isEmpty()) {
        EmptyHint("回收站是空的。清理的内容会在这里保留 7 天。")
        return
    }
    LazyColumn(contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp)) {
        items(entries, key = { it.id }) { entry ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.name,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "${timeText(entry.deletedAt)} · ${entry.source}",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = entry.originalPath,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = mb(entry.bytes),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = { onRestore(entry) }) { Text("恢复", fontSize = 11.sp) }
            }
        }
    }
}

@Composable
private fun LogList(records: List<CleanRecord>, onUndo: () -> Unit) {
    if (records.isEmpty()) {
        EmptyHint("还没有清理记录。每次清理都会记下时间、项目数和具体路径。")
        return
    }
    LazyColumn(contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp)) {
        items(records, key = { it.id }) { record ->
            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "${timeText(record.at)} · ${record.source}",
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "${record.count} 项 · ${mb(record.bytes)}",
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                record.paths.take(4).forEach { path ->
                    Text(
                        text = path,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (record.paths.size > 4) {
                    Text(
                        text = "等 ${record.paths.size} 项",
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "记录只保存在本机",
            fontSize = 11.sp,
            modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = onUndo) { Text("撤销最近一次", fontSize = 11.sp) }
    }
}

@Composable
private fun WhitelistList(paths: List<String>, onRemove: (String) -> Unit) {
    if (paths.isEmpty()) {
        EmptyHint("还没有排除项。清理列表里点「排除」即可让某个文件或目录不再出现。")
        return
    }
    LazyColumn(contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp)) {
        items(paths, key = { it }) { path ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = path,
                    fontSize = 11.sp,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                TextButton(onClick = { onRemove(path) }) { Text("移除", fontSize = 11.sp) }
            }
        }
    }
}

@Composable
private fun EmptyHint(text: String) {
    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun timeText(ms: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(ms))

private fun gb(bytes: Long): String =
    "%.0f GB".format(bytes.toDouble() / 1024 / 1024 / 1024)

private fun mb(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> "%.2f GB".format(bytes.toDouble() / 1024 / 1024 / 1024)
    bytes >= 1024L * 1024 -> "%.1f MB".format(bytes.toDouble() / 1024 / 1024)
    bytes > 0 -> "${bytes / 1024} KB"
    else -> "0 MB"
}
