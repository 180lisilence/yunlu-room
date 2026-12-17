package com.yunlu.kongjian.feature.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yunlu.kongjian.core.rules.AdaptiveLayoutRules
import com.yunlu.kongjian.feature.appdetail.AppDetailScreen
import com.yunlu.kongjian.feature.applist.AppListScreen
import com.yunlu.kongjian.feature.boost.BoostScreen
import com.yunlu.kongjian.feature.category.CategoryScreen
import com.yunlu.kongjian.feature.profile.ProfileScreen

private val TABS = listOf("应用", "分类", "加速", "我的")

/** Height reserved for the bottom bar so inner lists can scroll clear of it. */
val BOTTOM_BAR_HEIGHT = 64.dp

/**
 * Four-level navigation shell: the bottom bar stays mounted while the content
 * above it swaps between apps / categories / boost / profile.
 */
@Composable
fun HomeShell(
    onAppClick: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenStorage: () -> Unit,
    onOpenUsage: () -> Unit,
    onOpenClean: () -> Unit,
    onOpenSite: () -> Unit,
    onOpenFeedback: () -> Unit,
) {
    // rememberSaveable keeps the selected tab across navigating to a secondary
    // screen (settings/storage/...) and back, instead of resetting to 应用.
    var tab by rememberSaveable { mutableIntStateOf(0) }

    Box(modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = BOTTOM_BAR_HEIGHT)
        ) {
            // 宽屏（平板 / 折叠屏展开）：应用页走列表-详情双栏；窄屏保持跳转式单栏。
            val wide = AdaptiveLayoutRules.shouldUseTwoPane(maxWidth.value)
            var selectedPackage by rememberSaveable { mutableStateOf<String?>(null) }

            if (wide && tab == 0) {
                val (listWeight, detailWeight) = AdaptiveLayoutRules.twoPaneWeights()
                Row(Modifier.fillMaxSize()) {
                    AppListScreen(
                        onAppClick = { selectedPackage = it },
                        onOpenSettings = onOpenSettings,
                        onOpenStorage = onOpenStorage,
                        modifier = Modifier.weight(listWeight),
                    )
                    AppDetailScreen(
                        onBack = { selectedPackage = null },
                        initialPackage = selectedPackage,
                        modifier = Modifier.weight(detailWeight),
                    )
                }
            } else {
                when (tab) {
                    0 -> AppListScreen(
                        onAppClick = onAppClick,
                        onOpenSettings = onOpenSettings,
                        onOpenStorage = onOpenStorage,
                    )
                    1 -> CategoryScreen(onAppClick = onAppClick)
                    2 -> BoostScreen(onOpenClean = onOpenClean)
                    else -> ProfileScreen(
                        onOpenSettings = onOpenSettings,
                        onOpenStorage = onOpenStorage,
                        onOpenUsage = onOpenUsage,
                        onOpenSite = onOpenSite,
                        onOpenFeedback = onOpenFeedback,
                    )
                }
            }
        }
        BottomNavBar(
            current = tab,
            onSelect = { tab = it },
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}

@Composable
private fun BottomNavBar(current: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val active = MaterialTheme.colorScheme.primary
    val idle = MaterialTheme.colorScheme.onSurfaceVariant

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .height(BOTTOM_BAR_HEIGHT),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TABS.forEachIndexed { index, label ->
                val selected = index == current
                val color = if (selected) active else idle
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .clickable { onSelect(index) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    TabIcon(index = index, color = color, active = selected)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = label,
                        fontSize = 12.sp,
                        color = color,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    )
                    // Bottom indicator bar: a filled pill under the selected tab
                    // keeps the active state legible against the dark background.
                    Spacer(Modifier.height(5.dp))
                    Box(
                        modifier = Modifier
                            .width(18.dp)
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(if (selected) active else Color.Transparent),
                    )
                }
            }
        }
    }
}

@Composable
private fun TabIcon(index: Int, color: Color, active: Boolean) {
    Canvas(modifier = Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val stroke = if (active) 2.2f else 1.6f
        when (index) {
            // 应用：房子
            0 -> {
                val roof = Path().apply {
                    moveTo(w * 0.12f, h * 0.46f)
                    lineTo(w * 0.5f, h * 0.14f)
                    lineTo(w * 0.88f, h * 0.46f)
                }
                drawPath(roof, color, style = Stroke(width = stroke * density))
                val body = Path().apply {
                    moveTo(w * 0.22f, h * 0.44f)
                    lineTo(w * 0.22f, h * 0.86f)
                    lineTo(w * 0.78f, h * 0.86f)
                    lineTo(w * 0.78f, h * 0.44f)
                }
                drawPath(body, color, style = Stroke(width = stroke * density))
            }
            // 分类：四宫格
            1 -> {
                val r = w * 0.28f
                val gap = w * 0.16f
                drawRoundRect(
                    color = color,
                    topLeft = Offset(gap, gap),
                    size = Size(r, r),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.05f),
                    style = Stroke(width = stroke * density),
                )
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w - gap - r, gap),
                    size = Size(r, r),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.05f),
                    style = Stroke(width = stroke * density),
                )
                drawRoundRect(
                    color = color,
                    topLeft = Offset(gap, h - gap - r),
                    size = Size(r, r),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.05f),
                    style = Stroke(width = stroke * density),
                )
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w - gap - r, h - gap - r),
                    size = Size(r, r),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.05f),
                    style = Stroke(width = stroke * density),
                )
            }
            // 加速：闪电
            2 -> {
                val p = Path().apply {
                    moveTo(w * 0.58f, h * 0.08f)
                    lineTo(w * 0.20f, h * 0.56f)
                    lineTo(w * 0.46f, h * 0.56f)
                    lineTo(w * 0.40f, h * 0.92f)
                    lineTo(w * 0.80f, h * 0.42f)
                    lineTo(w * 0.54f, h * 0.42f)
                    close()
                }
                drawPath(p, color, style = Stroke(width = stroke * density))
            }
            // 我的：人形
            else -> {
                drawCircle(
                    color = color,
                    radius = w * 0.17f,
                    center = Offset(w * 0.5f, h * 0.30f),
                    style = Stroke(width = stroke * density),
                )
                val shoulders = Path().apply {
                    moveTo(w * 0.16f, h * 0.88f)
                    quadraticBezierTo(w * 0.5f, h * 0.50f, w * 0.84f, h * 0.88f)
                }
                drawPath(shoulders, color, style = Stroke(width = stroke * density))
            }
        }
    }
}
