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
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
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
import com.yunlu.kongjian.data.JunkItem
import com.yunlu.kongjian.data.MessengerKind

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
                    Text("正在扫描…", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else if (section != null) {
            SectionList(
                section = section!!,
                state = state,
                modifier = Modifier.padding(padding),
                onBack = { section = null },
                onToggle = viewModel::toggle,
                onDelete = { viewModel.deleteSection(it) },
                onOpenApp = viewModel::openAppInfo,
                onUninstall = viewModel::uninstall,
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
                )
                StorageBar(state.usedBytes, state.totalBytes, state.freeBytes, state.usedFraction)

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
                            text = "未授予「所有文件访问」，只能看到本应用自己的缓存。",
                            fontSize = 11.sp,
                            modifier = Modifier.weight(1f),
                            color = MaterialTheme.colorScheme.error,
                        )
                        Button(onClick = viewModel::requestAccess, shape = RoundedCornerShape(4.dp)) {
                            Text("去授权", fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Hero(reclaimableMb: Long, reclaimable: Long) {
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
                text = if (reclaimable > 0) "可以清理出 ${reclaimableMb} MB" else "手机很干净",
                fontSize = 19.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "深度清理可释放更多空间",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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
            if (section != CleanSection.UNINSTALL) {
                Button(
                    onClick = { onDelete(section) },
                    shape = RoundedCornerShape(4.dp),
                    enabled = !state.scanning,
                ) { Text(if (state.scanning) "处理中…" else "清理选中项", fontSize = 12.sp) }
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
            CleanSection.BIG_FILE -> JunkList(state.bigFiles, onToggle)
            CleanSection.WECHAT -> JunkList(state.wechatItems, onToggle)
            CleanSection.QQ -> JunkList(state.qqItems, onToggle)
            CleanSection.DUPLICATE -> JunkList(state.duplicateFiles, onToggle)
            CleanSection.EMPTY_DIR -> JunkList(state.emptyDirs, onToggle, unit = "个")
            CleanSection.RESIDUAL -> JunkList(state.residualDirs, onToggle)
            CleanSection.ARCHIVE -> JunkList(state.archives, onToggle)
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
private fun JunkList(items: List<JunkItem>, onToggle: (String) -> Unit, unit: String? = null) {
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
            }
        }
    }
}

private fun gb(bytes: Long): String =
    "%.0f GB".format(bytes.toDouble() / 1024 / 1024 / 1024)

private fun mb(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> "%.2f GB".format(bytes.toDouble() / 1024 / 1024 / 1024)
    bytes >= 1024L * 1024 -> "%.1f MB".format(bytes.toDouble() / 1024 / 1024)
    bytes > 0 -> "${bytes / 1024} KB"
    else -> "0 MB"
}
