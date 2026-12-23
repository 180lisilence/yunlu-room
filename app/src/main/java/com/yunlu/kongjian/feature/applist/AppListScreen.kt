package com.yunlu.kongjian.feature.applist

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yunlu.kongjian.R
import com.yunlu.kongjian.core.model.AppInfo
import com.yunlu.kongjian.core.model.SortMode
import com.yunlu.kongjian.core.model.isIdle
import com.yunlu.kongjian.core.util.formatDateTime
import com.yunlu.kongjian.core.util.formatFileSize
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppListScreen(
    onAppClick: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenStorage: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AppListViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val storageSummary by viewModel.storageSummary.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var tabIndex by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    // 显式多选模式：由「多选」按钮或长按进入；进入后点条目即勾选，无需先选中才触发批量栏。
    var selectionMode by remember { mutableStateOf(false) }
    var sortMenuOpen by remember { mutableStateOf(false) }
    // 低频操作（刷新 / 瘦身建议 / 设置）收进溢出菜单，顶栏只留"排序 + 更多"两个入口。
    var moreMenuOpen by remember { mutableStateOf(false) }
    var itemMenuFor by remember { mutableStateOf<String?>(null) }

    // ---- Batch uninstall queue -------------------------------------------
    // The system only shows one uninstall dialog at a time, so a queue drives
    // them sequentially. `tick` (re)starts the driver effect; `index` advances
    // on each result callback.
    var pendingUninstall by remember { mutableStateOf<List<String>>(emptyList()) }
    var uninstallIndex by remember { mutableIntStateOf(-1) }
    var uninstallTick by remember { mutableIntStateOf(0) }

    val uninstallLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val message = when (result.resultCode) {
            Activity.RESULT_OK -> context.getString(R.string.uninstall_done)
            Activity.RESULT_CANCELED -> context.getString(R.string.uninstall_canceled)
            else -> context.getString(R.string.uninstall_failed)
        }
        scope.launch { snackbarHostState.showSnackbar(message) }
        viewModel.refresh()
        uninstallIndex += 1
    }

    // ---- Batch APK extract -----------------------------------------------
    val batchExtractState by viewModel.batchExtractState.collectAsStateWithLifecycle()
    var showSlim by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        viewModel.batchExtractMessage.collect { msg ->
            snackbarHostState.showSnackbar(msg)
            selected = emptySet()
            selectionMode = false
        }
    }

    LaunchedEffect(uninstallTick, uninstallIndex) {
        if (uninstallIndex in pendingUninstall.indices) {
            uninstallLauncher.launch(
                viewModel.buildUninstallIntent(pendingUninstall[uninstallIndex])
            )
        } else if (pendingUninstall.isNotEmpty() && uninstallIndex >= pendingUninstall.size) {
            // Queue finished.
            pendingUninstall = emptyList()
            uninstallIndex = -1
            selected = emptySet()
            selectionMode = false
        }
    }

    fun startUninstall(packageNames: List<String>) {
        val filtered = packageNames.filterNot { it == context.packageName }
        if (filtered.isEmpty()) {
            scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.uninstall_self_error)) }
            return
        }
        if (filtered.size > 1) {
            scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.uninstall_batch_notice)) }
        }
        pendingUninstall = filtered
        uninstallIndex = 0
        uninstallTick += 1
    }

    val currentList = if (tabIndex == 0) state.userApps else state.systemApps
    // 顶部批量操作栏在「多选模式 + 已选中」时才出现；进入多选但还没勾选时，条目仍处于点选态。
    val selectionActive = selectionMode && selected.isNotEmpty()

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (selectionActive) {
                val extracting = batchExtractState is BatchExtractState.Running
                TopAppBar(
                    title = {
                        if (extracting) {
                            val running = batchExtractState as BatchExtractState.Running
                            Text("提取中 ${running.done}/${running.total}")
                        } else {
                            Text(stringResource(R.string.selection_count, selected.size))
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = { selected = emptySet(); selectionMode = false }) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = stringResource(R.string.action_exit_selection),
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = { selected = currentList.map { it.packageName }.toSet() }) {
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = stringResource(R.string.action_select_all),
                            )
                        }
                        androidx.compose.material3.IconButton(
                            onClick = { viewModel.extractPackages(selected) },
                            enabled = !extracting,
                        ) {
                            androidx.compose.material3.Text("提取")
                        }
                        if (batchExtractState is BatchExtractState.Done) {
                            androidx.compose.material3.IconButton(
                                onClick = {
                                    val intent = viewModel.buildBatchShareIntent(
                                        context.getString(R.string.extract_share)
                                    )
                                    if (intent != null) {
                                        runCatching { context.startActivity(intent) }
                                    } else {
                                        scope.launch {
                                            snackbarHostState.showSnackbar(
                                                context.getString(R.string.extract_no_share)
                                            )
                                        }
                                    }
                                },
                            ) {
                                Icon(
                                    Icons.Filled.Share,
                                    contentDescription = stringResource(R.string.extract_share),
                                )
                            }
                        }
                        if (viewModel.shellReady) {
                            androidx.compose.material3.TextButton(
                                onClick = {
                                    viewModel.silentSetEnabled(selected, false)
                                },
                            ) { androidx.compose.material3.Text("停用") }
                            androidx.compose.material3.TextButton(
                                onClick = {
                                    val systemPkgs = state.systemApps
                                        .map { it.packageName }
                                        .toSet()
                                    viewModel.silentUninstall(selected, systemPkgs)
                                },
                            ) { androidx.compose.material3.Text("静默卸载") }
                        }
                        IconButton(onClick = { startUninstall(selected.toList()) }) {
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = stringResource(R.string.action_uninstall_selected),
                            )
                        }
                    },
                )
            } else {
                TopAppBar(
                    title = { Text(stringResource(R.string.app_name)) },
                    actions = {
                        Box {
                            IconButton(onClick = { sortMenuOpen = true }) {
                                Icon(
                                    Icons.AutoMirrored.Filled.List,
                                    contentDescription = stringResource(R.string.sort_label),
                                )
                            }
                            DropdownMenu(
                                expanded = sortMenuOpen,
                                onDismissRequest = { sortMenuOpen = false },
                            ) {
                                SortMode.entries.forEach { mode ->
                                    // B2: usage-based sorts are only offered when the
                                    // permission is granted (iron rule: never surface
                                    // them as "zero usage" when there is no data).
                                    if (mode == SortMode.LAST_USED ||
                                        mode == SortMode.USAGE_DURATION ||
                                        mode == SortMode.LAUNCH_COUNT
                                    ) {
                                        if (!state.usageAvailable) return@forEach
                                    }
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                stringResource(
                                                    when (mode) {
                                                        SortMode.NAME -> R.string.sort_by_name
                                                        SortMode.SIZE -> R.string.sort_by_size
                                                        SortMode.INSTALL_TIME -> R.string.sort_by_install_time
                                                        SortMode.STORAGE -> R.string.sort_by_storage
                                                        SortMode.LAST_USED -> R.string.sort_by_last_used
                                                        SortMode.USAGE_DURATION -> R.string.sort_by_usage_duration
                                                        SortMode.LAUNCH_COUNT -> R.string.sort_by_launch_count
                                                    }
                                                )
                                            )
                                        },
                                        onClick = {
                                            viewModel.onSortModeChange(mode)
                                            sortMenuOpen = false
                                        },
                                    )
                                }
                            }
                        }
                        Box {
                            IconButton(onClick = { moreMenuOpen = true }) {
                                Icon(
                                    Icons.Filled.MoreVert,
                                    contentDescription = stringResource(R.string.more_actions),
                                )
                            }
                            DropdownMenu(
                                expanded = moreMenuOpen,
                                onDismissRequest = { moreMenuOpen = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_refresh)) },
                                    leadingIcon = { Icon(Icons.Filled.Refresh, contentDescription = null) },
                                    onClick = {
                                        moreMenuOpen = false
                                        viewModel.refresh()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.slim_menu)) },
                                    leadingIcon = { Icon(Icons.Filled.Warning, contentDescription = null) },
                                    onClick = {
                                        moreMenuOpen = false
                                        showSlim = true
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.settings_title)) },
                                    leadingIcon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                                    onClick = {
                                        moreMenuOpen = false
                                        onOpenSettings()
                                    },
                                )
                            }
                        }
                    },
                )
            }
        },
    ) { padding ->
        Column(modifier = Modifier.padding(padding)) {
            StorageSummaryCard(
                summary = storageSummary,
                onClick = onOpenStorage,
            )
            OutlinedTextField(
                value = state.query,
                onValueChange = viewModel::onQueryChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = { Text(stringResource(R.string.search_hint)) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (state.usageAvailable) {
                    FilterChip(
                        selected = state.idleOnly,
                        onClick = viewModel::onToggleIdleOnly,
                        label = { Text(stringResource(R.string.filter_idle_only)) },
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.filter_idle_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.weight(1f))
                FilterChip(
                    selected = selectionMode,
                    onClick = {
                        if (selectionMode) {
                            selectionMode = false
                            selected = emptySet()
                        } else {
                            selectionMode = true
                        }
                    },
                    label = {
                        Text(
                            stringResource(
                                if (selectionMode) R.string.action_exit_selection
                                else R.string.action_multi_select
                            )
                        )
                    },
                )
            }

            TabRow(selectedTabIndex = tabIndex) {
                Tab(
                    selected = tabIndex == 0,
                    onClick = { tabIndex = 0; selected = emptySet(); selectionMode = false },
                    text = { Text("${stringResource(R.string.tab_user_apps)} ${state.userApps.size}") },
                )
                Tab(
                    selected = tabIndex == 1,
                    onClick = { tabIndex = 1; selected = emptySet(); selectionMode = false },
                    text = { Text("${stringResource(R.string.tab_system_apps)} ${state.systemApps.size}") },
                )
            }

            Box(modifier = Modifier.fillMaxSize()) {
                when {
                    state.isLoading && currentList.isEmpty() -> {
                        CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                    }

                    currentList.isEmpty() -> {
                        Text(
                            text = stringResource(R.string.empty_list),
                            modifier = Modifier.align(Alignment.Center),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }

                    else -> {
                        LazyColumn(
                            contentPadding = PaddingValues(vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            items(currentList, key = { it.packageName }) { app ->
                                AppRow(
                                    app = app,
                                    selected = app.packageName in selected,
                                    selectionActive = selectionMode,
                                    onClick = {
                                        if (selectionMode) {
                                            selected = if (app.packageName in selected) {
                                                selected - app.packageName
                                            } else {
                                                selected + app.packageName
                                            }
                                        } else {
                                            onAppClick(app.packageName)
                                        }
                                    },
                                    onLongClick = {
                                        selectionMode = true
                                        selected = selected + app.packageName
                                    },
                                    menuExpanded = itemMenuFor == app.packageName,
                                    onMenuDismiss = { itemMenuFor = null },
                                    onMenuOpen = { itemMenuFor = app.packageName },
                                    onUninstall = {
                                        itemMenuFor = null
                                        if (app.isSystemApp) {
                                            scope.launch {
                                                snackbarHostState.showSnackbar(
                                                    context.getString(R.string.uninstall_system_notice)
                                                )
                                            }
                                        } else {
                                            startUninstall(listOf(app.packageName))
                                        }
                                    },
                                    onDetail = {
                                        itemMenuFor = null
                                        onAppClick(app.packageName)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // ---- Slim-down suggestions: big + idle apps --------------------------
    if (showSlim) {
        val suggestions = state.userApps
            .filter { it.storageBytes >= SLIM_MIN_BYTES && it.usage.isIdle() }
            .sortedByDescending { it.storageBytes }
            .take(SLIM_MAX_ITEMS)
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showSlim = false },
            title = { Text(stringResource(R.string.slim_title)) },
            text = {
                Column {
                    Text(
                        text = stringResource(R.string.slim_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    if (suggestions.isEmpty()) {
                        Text(
                            text = stringResource(R.string.slim_empty),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    } else {
                        androidx.compose.foundation.lazy.LazyColumn(
                            modifier = Modifier.height(360.dp),
                        ) {
                            items(suggestions, key = { it.packageName }) { app ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = app.label,
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = com.yunlu.kongjian.core.util.formatSizeOrUnknown(
                                                context, app.storageBytes,
                                            ) + " · " + stringResource(R.string.slim_idle_tag),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    androidx.compose.material3.TextButton(
                                        onClick = {
                                            showSlim = false
                                            startUninstall(listOf(app.packageName))
                                        },
                                    ) {
                                        Text(stringResource(R.string.menu_uninstall))
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSlim = false }) {
                    Text(stringResource(R.string.extract_close))
                }
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AppRow(
    app: AppInfo,
    selected: Boolean,
    selectionActive: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    menuExpanded: Boolean,
    onMenuOpen: () -> Unit,
    onMenuDismiss: () -> Unit,
    onUninstall: () -> Unit,
    onDetail: () -> Unit,
) {
    val context = LocalContext.current
    val compact = com.yunlu.kongjian.core.util.UiPrefs.compactRows
    val rowVertical = if (compact) 4.dp else 10.dp
    val iconSize = if (compact) 32.dp else 44.dp
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
        },
        border = androidx.compose.foundation.BorderStroke(
            width = 1.dp,
            color = if (selected) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
            },
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(start = 12.dp, end = 12.dp, top = rowVertical, bottom = rowVertical),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(app, iconSize)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = app.label,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val sizeBytes = if (app.storageBytes > 0L) app.storageBytes else app.apkSizeBytes
                val sizeText = com.yunlu.kongjian.core.util.formatSizeOrUnknown(context, sizeBytes)
                val secondLine = buildString {
                    append(sizeText)
                    val version = app.versionName
                    if (!version.isBlank() && version != "-") append(" · v$version")
                    val usage = app.usage
                    if (usage != null && usage.hasData && usage.lastUsedTime > 0) {
                        append(" · 最近 ")
                        append(com.yunlu.kongjian.core.util.formatDateTime(usage.lastUsedTime))
                    }
                }
                Text(
                    text = secondLine,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!selectionActive) {
                Box {
                    IconButton(onClick = onMenuOpen) {
                        Icon(Icons.Filled.MoreVert, contentDescription = null)
                    }
                    DropdownMenu(expanded = menuExpanded, onDismissRequest = onMenuDismiss) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.menu_app_detail)) },
                            onClick = onDetail,
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.menu_uninstall)) },
                            onClick = onUninstall,
                        )
                    }
                }
            } else if (selected) {
                Icon(
                    Icons.Filled.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun AppIcon(app: AppInfo, size: Dp = 44.dp) {
    val bitmap = app.icon
    // Converting Bitmap -> ImageBitmap is not free; only do it once per icon.
    val image = remember(bitmap) { bitmap?.asImageBitmap() }
    if (image != null) {
        Image(
            bitmap = image,
            contentDescription = app.label,
            modifier = Modifier.size(size),
        )
    } else {
        Box(
            modifier = Modifier
                .size(size)
                .background(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(10.dp),
                ),
        )
    }
}

@Composable
private fun StorageSummaryCard(
    summary: StorageSummary,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val total = summary.userTotalBytes + summary.systemTotalBytes
    val share = if (total > 0) {
        summary.userTotalBytes.toFloat() / total.toFloat()
    } else {
        0f
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 面板顶盖：一层极窄的品牌色渐变，代替常见的纯色标题栏。
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                MaterialTheme.colorScheme.primary,
                                MaterialTheme.colorScheme.secondary,
                                Color.Transparent,
                            ),
                        ),
                    ),
            )
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "应用存储控制台",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.weight(1f))
                    if (summary.estimateOnly) {
                        Text(
                            text = "按安装包估算",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFFFB74D),
                            modifier = Modifier.padding(end = 8.dp),
                        )
                    }
                    Text(
                        text = "详情 ›",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SummaryItem(
                        label = stringResource(R.string.storage_user_apps),
                        value = formatFileSize(context, summary.userTotalBytes),
                        accent = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                    SummaryItem(
                        label = stringResource(R.string.storage_system_apps),
                        value = formatFileSize(context, summary.systemTotalBytes),
                        accent = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.weight(1f),
                    )
                    SummaryItem(
                        label = stringResource(R.string.storage_cache),
                        value = if (summary.cacheReadable) {
                            formatFileSize(context, summary.cacheTotalBytes)
                        } else {
                            "--"
                        },
                        accent = Color(0xFFFFB74D),
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(14.dp))
                // 双色占用条：用户应用 / 系统应用各自一段，读一眼就懂比例。
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
                            RoundedCornerShape(2.dp),
                        ),
                ) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Box(
                            modifier = Modifier
                                .weight(share.coerceAtLeast(0.001f))
                                .height(4.dp)
                                .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp)),
                        )
                        Box(
                            modifier = Modifier
                                .weight((1f - share).coerceAtLeast(0.001f))
                                .height(4.dp)
                                .background(MaterialTheme.colorScheme.secondary, RoundedCornerShape(2.dp)),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryItem(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            color = accent,
            maxLines = 1,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/** 瘦身建议：占用达到该阈值且长期未使用才纳入候选。 */
private const val SLIM_MIN_BYTES = 50L * 1024 * 1024

/** 瘦身建议最多展示的条目数。 */
private const val SLIM_MAX_ITEMS = 15
