package com.yunlu.kongjian.feature.appdetail

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yunlu.kongjian.R
import com.yunlu.kongjian.core.model.AppDetail
import com.yunlu.kongjian.core.model.PermissionInfo
import com.yunlu.kongjian.core.model.StorageUsage
import com.yunlu.kongjian.core.model.UsageInfo
import com.yunlu.kongjian.core.util.formatDateTime
import com.yunlu.kongjian.core.util.formatFileSize
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppDetailScreen(
    onBack: () -> Unit,
    initialPackage: String? = null,
    modifier: Modifier = Modifier,
    viewModel: AppDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val extractState by viewModel.extractState.collectAsStateWithLifecycle()
    val storageState by viewModel.storageState.collectAsStateWithLifecycle()
    val usageState by viewModel.usageState.collectAsStateWithLifecycle()
    val privacyState by viewModel.privacyState.collectAsStateWithLifecycle()

    // 双栏布局：选中包名由界面侧注入；单栏跳转时 initialPackage 为空，回退导航参数。
    LaunchedEffect(initialPackage) {
        if (!initialPackage.isNullOrBlank()) viewModel.bindPackage(initialPackage)
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val uninstallLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val message = when (result.resultCode) {
            Activity.RESULT_OK -> context.getString(R.string.uninstall_done)
            Activity.RESULT_CANCELED -> context.getString(R.string.uninstall_canceled)
            else -> context.getString(R.string.uninstall_failed)
        }
        scope.launch { snackbarHostState.showSnackbar(message) }
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.load()
        }
    }

    // API 28 and below need WRITE_EXTERNAL_STORAGE to publish into Download/;
    // API 29+ uses MediaStore and requires nothing.
    val storagePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.saveToDownloads()
        } else {
            scope.launch {
                snackbarHostState.showSnackbar(
                    context.getString(R.string.extract_storage_permission_needed)
                )
            }
        }
    }

    fun requestSaveToDownloads() {
        val needsPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
            ) != PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            viewModel.saveToDownloads()
        }
    }

    // Export the extracted bundle as a single ZIP to a directory the user picks.
    val zipLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) viewModel.exportZipTo(uri)
    }

    LaunchedEffect(extractState.zippedBytes, extractState.zipError) {
        val bytes = extractState.zippedBytes
        val err = extractState.zipError
        when {
            bytes != null -> {
                snackbarHostState.showSnackbar(context.getString(R.string.extract_zip_saved))
                viewModel.consumeZipNotice()
            }
            err != null -> {
                snackbarHostState.showSnackbar(context.getString(R.string.extract_zip_failed, err))
                viewModel.consumeZipNotice()
            }
        }
    }

    // Surfacing Shizuku action results.
    LaunchedEffect(Unit) {
        viewModel.shellMessage.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    // Surface extraction / save outcomes as a snackbar, then clear the flag.
    LaunchedEffect(extractState.savedCount) {
        val count = extractState.savedCount
        if (count != null) {
            snackbarHostState.showSnackbar(context.getString(R.string.extract_saved, count))
            viewModel.consumeSavedNotice()
        }
    }
    // Resolve the localized text outside the effect: LaunchedEffect's block is
    // not a @Composable scope, so stringResource cannot be called inside it.
    val pendingError = extractState.error
    val pendingErrorText = if (pendingError != null) extractErrorText(pendingError) else null
    LaunchedEffect(pendingError) {
        if (pendingError != null && pendingErrorText != null) {
            snackbarHostState.showSnackbar(pendingErrorText)
            viewModel.consumeError()
        }
    }

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = state.detail?.info?.label ?: stringResource(R.string.app_name),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = null,
                        )
                    }
                },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when {
                state.isLoading -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }

                state.notFound || state.detail == null -> {
                    Text(
                        text = stringResource(R.string.empty_list),
                        modifier = Modifier.align(Alignment.Center),
                    )
                }

                else -> {
                    // `state.detail` is a delegated property (cannot smart-cast);
                    // copy into a local val and check explicitly.
                    val detail = state.detail
                    if (detail != null) {
                        DetailContent(
                            detail = detail,
                            storageUsage = storageState.usage,
                            storageLoading = storageState.isLoading,
                            usageState = usageState,
                            privacyReport = privacyState.report,
                            onOpenSettingsUsage = {
                                try {
                                    context.startActivity(viewModel.buildUsageSettingsIntent())
                                } catch (_: Exception) {
                                    // Some ROMs may not expose this settings page.
                                }
                            },
                            onOpen = {
                                val intent = viewModel.buildLaunchIntent()
                                if (intent != null) {
                                    try {
                                        context.startActivity(intent)
                                    } catch (_: Exception) {
                                        scope.launch {
                                            snackbarHostState.showSnackbar(
                                                context.getString(R.string.detail_cannot_launch)
                                            )
                                        }
                                    }
                                } else {
                                    scope.launch {
                                        snackbarHostState.showSnackbar(
                                            context.getString(R.string.detail_cannot_launch)
                                        )
                                    }
                                }
                            },
                            onAppInfo = {
                                try {
                                    context.startActivity(viewModel.buildAppSettingsIntent())
                                } catch (_: Exception) {
                                    // Some OEM ROMs may not resolve this intent.
                                }
                            },
                            onExtract = { viewModel.extract() },
                            shellReady = viewModel.shellReady,
                            onForceStop = { viewModel.forceStop() },
                            onToggleEnabled = { viewModel.toggleEnabled(!detail.info.enabled) },
                            onClearCache = { viewModel.clearCache() },
                            onPermissionToggle = { name, grant ->
                                viewModel.setPermission(name, grant)
                            },
                            onUninstall = {
                                if (!detail.info.isSystemApp) {
                                    uninstallLauncher.launch(viewModel.buildUninstallIntent())
                                } else {
                                    scope.launch {
                                        snackbarHostState.showSnackbar(
                                            context.getString(R.string.uninstall_system_notice)
                                        )
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    // ---- dialogs ------------------------------------------------------------

    if (extractState.running) {
        AlertDialog(
            onDismissRequest = { /* extraction cannot be cancelled mid-copy */ },
            confirmButton = {},
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(28.dp),
                        strokeWidth = 3.dp,
                    )
                    Spacer(Modifier.width(16.dp))
                    Text(stringResource(R.string.extract_running))
                }
            },
        )
    }

    val result = extractState.result
    if (!extractState.running && result != null) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissExtractDialog() },
            title = {
                Text(
                    text = stringResource(
                        R.string.extract_done,
                        result.fileCount,
                        formatFileSize(context, result.totalBytes),
                    )
                )
            },
            text = {
                Column {
                    Text(
                        text = stringResource(R.string.extract_list_header),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    result.dir?.listFiles { f -> f.isFile }
                        ?.sortedBy { it.name }
                        ?.forEach { file ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Filled.Share,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = file.name,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = formatFileSize(context, file.length()),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.extract_path_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = result.dir?.absolutePath ?: "-",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val title = context.getString(R.string.extract_share)
                        val intent = viewModel.buildShareIntent(title)
                        if (intent != null) {
                            try {
                                context.startActivity(intent)
                            } catch (_: Exception) {
                                scope.launch {
                                    snackbarHostState.showSnackbar(
                                        context.getString(R.string.extract_no_share)
                                    )
                                }
                            }
                        } else {
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    context.getString(R.string.extract_no_share)
                                )
                            }
                        }
                    }
                ) {
                    Text(stringResource(R.string.extract_share))
                }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = {
                            zipLauncher.launch((result.dir?.name ?: "apk").trimEnd('/') + ".zip")
                        },
                    ) {
                        Text(stringResource(R.string.extract_zip))
                    }
                    TextButton(
                        onClick = { requestSaveToDownloads() },
                        enabled = !extractState.saving,
                    ) {
                        Text(stringResource(R.string.extract_save))
                    }
                    TextButton(onClick = { viewModel.dismissExtractDialog() }) {
                        Text(stringResource(R.string.extract_close))
                    }
                }
            },
        )
    }
}

@Composable
private fun extractErrorText(code: String): String = when {
    code.startsWith("ERR_APP_GONE") -> stringResource(R.string.extract_err_gone)
    code.startsWith("ERR_NO_SOURCE") -> stringResource(R.string.extract_err_no_source)
    code.startsWith("ERR_MKDIR") -> stringResource(R.string.extract_err_mkdir)
    code.startsWith("ERR_EMPTY") -> stringResource(R.string.extract_err_empty)
    code.startsWith("ERR_SAVE") -> stringResource(R.string.extract_err_save)
    else -> stringResource(R.string.extract_err_copy)
}

@Composable
private fun DetailContent(
    detail: AppDetail,
    storageUsage: StorageUsage?,
    storageLoading: Boolean,
    usageState: UsageUiState,
    privacyReport: PrivacyReport?,
    onOpenSettingsUsage: () -> Unit,
    onOpen: () -> Unit,
    onAppInfo: () -> Unit,
    onExtract: () -> Unit,
    onUninstall: () -> Unit,
    shellReady: Boolean = false,
    onForceStop: () -> Unit = {},
    onToggleEnabled: () -> Unit = {},
    onClearCache: () -> Unit = {},
    onPermissionToggle: (String, Boolean) -> Unit = { _, _ -> },
) {
    val context = LocalContext.current
    val app = detail.info
    val isSystem = app.isSystemApp

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // ---- Header ----
        item {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (app.icon != null) {
                        Image(
                            bitmap = app.icon.asImageBitmap(),
                            contentDescription = app.label,
                            modifier = Modifier.size(64.dp),
                        )
                    }
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Text(
                            text = app.label,
                            style = MaterialTheme.typography.headlineSmall,
                        )
                        Text(
                            text = app.packageName,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (isSystem) {
                                AssistChip(onClick = {}, label = { Text("系统应用") })
                            }
                            if (!app.enabled) {
                                AssistChip(
                                    onClick = {},
                                    label = { Text(stringResource(R.string.detail_app_disabled)) },
                                )
                            }
                        }
                    }
                }
            }
        }

        // ---- Actions ----
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(onClick = onOpen, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.detail_open))
                }
                OutlinedButton(onClick = onAppInfo, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.Info, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.detail_app_info))
                }
                if (!isSystem) {
                    Button(
                        onClick = onUninstall,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                    ) {
                        Icon(Icons.Filled.Delete, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.detail_uninstall))
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onExtract, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.Share, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.detail_extract))
            }
            if (isSystem) {
                Text(
                    text = stringResource(R.string.detail_system_app_notice),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }

        // ---- Storage (V3 B1) ----
        item {
            StorageCard(usage = storageUsage, isLoading = storageLoading)
        }

        // ---- Usage stats (V3 B2) ----
        item {
            UsageCard(state = usageState, onOpenSettings = onOpenSettingsUsage)
        }

        // ---- Privacy score report (编号 15) ----
        privacyReport?.let { report ->
            item { PrivacyCard(report = report) }
        }

        // ---- Shizuku-backed actions (only when the bridge is ready) ----
        if (shellReady) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = stringResource(R.string.shell_section_title),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.shell_section_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        Row {
                            OutlinedButton(onClick = onForceStop) {
                                Text(stringResource(R.string.shell_force_stop))
                            }
                            Spacer(Modifier.width(8.dp))
                            OutlinedButton(onClick = onToggleEnabled) {
                                Text(
                                    if (app.enabled) {
                                        stringResource(R.string.shell_disable)
                                    } else {
                                        stringResource(R.string.shell_enable)
                                    }
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            OutlinedButton(onClick = onClearCache) {
                                Text(stringResource(R.string.shell_clear_cache))
                            }
                        }
                    }
                }
            }
        }

        // ---- Basic info ----
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = stringResource(R.string.detail_section_basic),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(8.dp))
                    InfoRow(stringResource(R.string.detail_field_package), app.packageName, monospace = true)
                    InfoRow(
                        stringResource(R.string.detail_field_version),
                        "${app.versionName} (${app.versionCode})",
                    )
                    InfoRow(
                        stringResource(R.string.detail_field_sdk),
                        com.yunlu.kongjian.data.PlainWords.systemRequirement(
                            app.minSdk, app.targetSdk,
                        ),
                    )
                    InfoRow(
                        stringResource(R.string.detail_field_first_install),
                        formatDateTime(app.firstInstallTime),
                    )
                    InfoRow(
                        stringResource(R.string.detail_field_last_update),
                        formatDateTime(app.lastUpdateTime),
                    )
                    InfoRow(
                        stringResource(R.string.detail_field_installer),
                        com.yunlu.kongjian.data.PlainWords.installer(detail.installerPackage),
                    )
                    InfoRow(
                        stringResource(R.string.detail_field_apk_size),
                        formatFileSize(context, app.apkSizeBytes),
                    )
                    InfoRow(
                        stringResource(R.string.detail_field_source_path),
                        com.yunlu.kongjian.data.PlainWords.installPath(detail.sourceDir),
                    )
                }
            }
        }

        // ---- Signing certificate ----
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = stringResource(R.string.detail_section_signature),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(4.dp))
                    if (detail.signatures.isEmpty()) {
                        Text(
                            text = stringResource(R.string.detail_no_signature),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        detail.signatures.forEach { signature ->
                            InfoRow(
                                stringResource(R.string.detail_signature_subject),
                                com.yunlu.kongjian.data.PlainWords.certificate(signature.subject),
                            )
                            InfoRow(
                                stringResource(R.string.detail_signature_sha256),
                                signature.sha256,
                                monospace = true,
                            )
                            InfoRow(
                                stringResource(R.string.detail_signature_sha1),
                                signature.sha1,
                                monospace = true,
                            )
                            InfoRow(
                                stringResource(R.string.detail_signature_validity),
                                "自 ${formatDateTime(signature.validFrom)} 起，" +
                                    "至 ${formatDateTime(signature.validTo)} 到期",
                            )
                            Spacer(Modifier.height(6.dp))
                        }
                    }
                }
            }
        }

        // ---- Permissions ----
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = stringResource(R.string.detail_section_permissions),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(4.dp))
                    if (detail.permissions.isEmpty()) {
                        Text(
                            text = stringResource(R.string.detail_no_permissions),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        val dangerousCount = detail.permissions.count { it.dangerous }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.detail_permission_danger_count,
                                    dangerousCount,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (dangerousCount > 0) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = onAppInfo) {
                                Text(stringResource(R.string.detail_open_permission_settings))
                            }
                        }
                    }
                }
            }
        }
        items(detail.permissions, key = { it.name }) { permission ->
            PermissionRow(
                permission = permission,
                shellReady = shellReady,
                onToggle = { grant -> onPermissionToggle(permission.name, grant) },
            )
        }
    }
}

@Composable
private fun PrivacyCard(report: PrivacyReport) {
    val levelText = when (report.level) {
        com.yunlu.kongjian.core.rules.PrivacyScoreRules.Level.EXCELLENT ->
            stringResource(R.string.privacy_level_excellent)
        com.yunlu.kongjian.core.rules.PrivacyScoreRules.Level.GOOD ->
            stringResource(R.string.privacy_level_good)
        com.yunlu.kongjian.core.rules.PrivacyScoreRules.Level.FAIR ->
            stringResource(R.string.privacy_level_fair)
        com.yunlu.kongjian.core.rules.PrivacyScoreRules.Level.WARN ->
            stringResource(R.string.privacy_level_warn)
        com.yunlu.kongjian.core.rules.PrivacyScoreRules.Level.POOR ->
            stringResource(R.string.privacy_level_poor)
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.privacy_section_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = stringResource(R.string.privacy_score_label, report.score),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = levelText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            report.signals.forEach { signal ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (signal.ok) "✓" else "!",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (signal.ok) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                        modifier = Modifier.width(20.dp),
                    )
                    Text(
                        text = signal.label,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.width(96.dp),
                    )
                    Text(
                        text = signal.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (report.trackerFamilies.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.privacy_trackers) +
                        "：" + report.trackerFamilies.joinToString("、"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.privacy_note),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String, monospace: Boolean = false) {    Column(modifier = Modifier.padding(vertical = 4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = if (monospace) FontFamily.Monospace else null,
        )
    }
}

@Composable
private fun PermissionRow(
    permission: PermissionInfo,
    shellReady: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = com.yunlu.kongjian.data.PlainWords.permission(permission.name),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val hint = com.yunlu.kongjian.data.PlainWords.permissionHint(permission.name)
            if (hint.isNotEmpty()) {
                Text(
                    text = hint,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        SuggestionChip(
            onClick = {},
            label = {
                Text(
                    text = stringResource(
                        if (permission.granted) R.string.detail_permission_granted
                        else R.string.detail_permission_denied
                    ),
                    style = MaterialTheme.typography.labelSmall,
                )
            },
        )
        if (permission.dangerous) {
            Spacer(Modifier.width(6.dp))
            SuggestionChip(
                onClick = {},
                label = {
                    Text(
                        text = stringResource(R.string.detail_permission_dangerous),
                        style = MaterialTheme.typography.labelSmall,
                    )
                },
            )
        }
        if (shellReady && permission.dangerous) {
            Spacer(Modifier.width(4.dp))
            TextButton(
                onClick = { onToggle(!permission.granted) },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            ) {
                Text(
                    text = stringResource(
                        if (permission.granted) R.string.detail_permission_revoke
                        else R.string.detail_permission_grant
                    ),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}

@Composable
private fun StorageCard(usage: StorageUsage?, isLoading: Boolean) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.detail_section_storage),
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(8.dp))
            when {
                isLoading && usage == null -> {
                    Text(
                        text = stringResource(R.string.storage_loading),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                usage != null -> {
                    StorageRow(stringResource(R.string.storage_apk), usage.appBytes)
                    StorageRow(stringResource(R.string.storage_data), usage.dataBytes)
                    StorageRow(stringResource(R.string.storage_cache), usage.cacheBytes)
                    StorageRow(stringResource(R.string.storage_external), usage.externalCacheBytes)
                    if (usage.aotBytes != null) {
                        StorageRow(stringResource(R.string.storage_aot), usage.aotBytes)
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    StorageRow(stringResource(R.string.storage_total), usage.totalBytes, bold = true)
                }

                else -> {
                    Text(
                        text = stringResource(R.string.storage_unavailable),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun UsageCard(state: UsageUiState, onOpenSettings: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.usage_section),
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(8.dp))
            when {
                // Iron rule: without the permission we never show usage data.
                state.isLoading -> {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    }
                }

                !state.permissionGranted -> {
                    Text(
                        text = stringResource(R.string.usage_no_permission),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = onOpenSettings) {
                        Text(stringResource(R.string.usage_open_settings))
                    }
                }

                state.usage == null -> {
                    Text(
                        text = stringResource(R.string.usage_no_data),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                else -> {
                    val u = state.usage ?: return@Column
                    val totalMin = u.totalForegroundMs / 60_000L
                    val durText = if (totalMin >= 60) {
                        "${totalMin / 60} 小时 ${totalMin % 60} 分"
                    } else {
                        "${totalMin} 分"
                    }
                    UsageRow(stringResource(R.string.usage_last_used), formatDateTime(u.lastUsedTime))
                    UsageRow(stringResource(R.string.usage_foreground), durText)
                    UsageRow(stringResource(R.string.usage_launch_count), "${u.launchCount} 次")
                }
            }
        }
    }
}

@Composable
private fun UsageRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun StorageRow(label: String, value: Long, bold: Boolean = false) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = formatFileSize(LocalContext.current, value),
            style = if (bold) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
        )
    }
}