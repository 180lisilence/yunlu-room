package com.yunlu.kongjian.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yunlu.kongjian.BuildConfig
import com.yunlu.kongjian.R
import com.yunlu.kongjian.core.util.formatFileSize
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val summary by viewModel.bundleSummary.collectAsStateWithLifecycle()
    val cleared by viewModel.clearedCount.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val wifiOnly by viewModel.wifiOnly.collectAsStateWithLifecycle()
    val ignoredVersion by viewModel.ignoredVersionCode.collectAsStateWithLifecycle()
    val betaChannel by viewModel.betaChannel.collectAsStateWithLifecycle()
    val shizukuStatus by viewModel.shizukuStatus.collectAsStateWithLifecycle()
    val history by viewModel.updateHistory.collectAsStateWithLifecycle()
    val lastFailure by viewModel.lastFailure.collectAsStateWithLifecycle()
    val apkSummary by viewModel.apkSummary.collectAsStateWithLifecycle()
    val apkParseFailed by viewModel.apkParseFailed.collectAsStateWithLifecycle()
    val bundles by viewModel.bundles.collectAsStateWithLifecycle()
    var bundleSheet by remember { mutableStateOf<ExtractedBundleItem?>(null) }

    // Pick any APK from any document provider and read its metadata without installing.
    val apkPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) viewModel.parseApk(uri, null)
    }
    var themeMode by remember { mutableStateOf(com.yunlu.kongjian.core.util.UiPrefs.themeMode) }

    LaunchedEffect(cleared) {
        val count = cleared
        if (count != null) {
            snackbarHostState.showSnackbar(
                context.getString(R.string.settings_clear_extracted_done, count)
            )
            viewModel.consumeNotice()
        }
    }

    LaunchedEffect(Unit) {
        viewModel.openDirResult.collect { result ->
            when (result) {
                is OpenDirResult.Empty -> snackbarHostState.showSnackbar(
                    context.getString(R.string.settings_open_dir_empty)
                )
                is OpenDirResult.NoIntent -> snackbarHostState.showSnackbar(
                    context.getString(R.string.settings_open_dir_failed)
                )
                is OpenDirResult.Ready -> {
                    val intent = result.intent
                    runCatching {
                        context.startActivity(intent)
                    }.onFailure {
                        snackbarHostState.showSnackbar(
                            context.getString(R.string.settings_open_dir_failed)
                        )
                    }
                }
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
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
                .padding(PaddingValues(16.dp)),
        ) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = stringResource(R.string.settings_about),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "${stringResource(R.string.settings_version)}: ${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = stringResource(R.string.update_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(
                            R.string.update_version,
                            BuildConfig.VERSION_NAME,
                            BuildConfig.VERSION_CODE,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(8.dp))
                    when (val update = updateState) {
                        is UpdateUiState.Idle -> Text(
                            text = stringResource(R.string.update_idle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        is UpdateUiState.Checking -> Text(
                            text = stringResource(R.string.update_checking),
                            style = MaterialTheme.typography.bodyMedium,
                        )

                        is UpdateUiState.UpToDate -> Text(
                            text = stringResource(R.string.update_latest, update.currentVersion),
                            style = MaterialTheme.typography.bodyMedium,
                        )

                        is UpdateUiState.Downloading -> {
                            Text(
                                text = stringResource(
                                    R.string.update_downloading,
                                    update.versionName,
                                    update.percent,
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { update.percent / 100f },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        is UpdateUiState.Ready -> Text(
                            text = stringResource(R.string.update_ready, update.versionName),
                            style = MaterialTheme.typography.bodyMedium,
                        )

                        is UpdateUiState.Error -> Text(
                            text = if (update.code == "ERR_WIFI:") {
                                stringResource(R.string.update_dialog_wifi_body)
                            } else {
                                stringResource(
                                    R.string.update_error,
                                    update.code.substringAfter(':'),
                                )
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row {
                        TextButton(
                            onClick = { viewModel.checkUpdate() },
                            enabled = updateState !is UpdateUiState.Checking &&
                                updateState !is UpdateUiState.Downloading,
                        ) {
                            Text(stringResource(R.string.update_check))
                        }
                        if (updateState is UpdateUiState.Ready) {
                            TextButton(
                                onClick = {
                                    val intent = viewModel.installIntent()
                                    if (intent != null) {
                                        runCatching { context.startActivity(intent) }
                                            .onFailure {
                                                scope.launch {
                                                    snackbarHostState.showSnackbar(
                                                        context.getString(
                                                            R.string.update_error,
                                                            it.message ?: "",
                                                        )
                                                    )
                                                }
                                            }
                                    } else {
                                        scope.launch {
                                            snackbarHostState.showSnackbar(
                                                context.getString(R.string.update_need_permission)
                                            )
                                        }
                                        runCatching { context.startActivity(viewModel.unknownSourcesIntent()) }
                                    }
                                },
                            ) {
                                Text(stringResource(R.string.update_install))
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = stringResource(R.string.settings_update_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_update_wifi),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                text = stringResource(R.string.settings_update_wifi_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = wifiOnly, onCheckedChange = { viewModel.setWifiOnly(it) })
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_beta_channel),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                text = stringResource(R.string.settings_beta_channel_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = betaChannel, onCheckedChange = { viewModel.setBetaChannel(it) })
                    }
                    Spacer(Modifier.height(8.dp))
                    if (ignoredVersion > 0) {
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Text(
                                text = stringResource(
                                    R.string.settings_update_ignored,
                                    ignoredVersion.toString(),
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { viewModel.clearIgnoredVersion() }) {
                                Text(stringResource(R.string.settings_update_ignored_clear))
                            }
                        }
                    } else {
                        Text(
                            text = stringResource(R.string.settings_update_ignored_none),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.settings_update_channel_note),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.settings_history_title),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (history.isEmpty()) {
                        Text(
                            text = stringResource(R.string.settings_history_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        history.forEach { entry ->
                            Text(
                                text = "· $entry",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    if (lastFailure != null) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.settings_failure_title),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Text(
                            text = lastFailure!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(onClick = { viewModel.clearLastFailure() }) {
                            Text(stringResource(R.string.settings_failure_clear))
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = stringResource(R.string.settings_apk_parse_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.settings_apk_parse_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row {
                        TextButton(onClick = { apkPicker.launch("*/*") }) {
                            Text(stringResource(R.string.settings_apk_parse_button))
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = stringResource(R.string.settings_extracted_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(8.dp))
                    val (count, bytes) = summary
                    Text(
                        text = if (count == 0) {
                            stringResource(R.string.settings_extracted_empty)
                        } else {
                            stringResource(
                                R.string.settings_extracted_summary,
                                count,
                                formatFileSize(context, bytes),
                            )
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (count > 0) {
                        Spacer(Modifier.height(8.dp))
                        Row {
                            androidx.compose.material3.TextButton(
                                onClick = { viewModel.openExtractDir() },
                            ) {
                                Text(stringResource(R.string.settings_open_extract_dir))
                            }
                            androidx.compose.material3.TextButton(
                                onClick = { viewModel.clearExtracted() },
                            ) {
                                Text(stringResource(R.string.settings_extracted_action))
                            }
                        }
                        Text(
                            text = stringResource(R.string.extracted_item_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        bundles.forEach { item ->
                            val info = item.info
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { bundleSheet = item }
                                    .padding(vertical = 6.dp),
                            ) {
                                Text(
                                    text = info?.apkFile?.name ?: item.dir.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                )
                                Text(
                                    text = (info?.versionName ?: "-") +
                                        " · " + formatFileSize(context, info?.sizeBytes ?: 0L),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = stringResource(R.string.settings_theme_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.theme_mode_title),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Row {
                        listOf(
                            R.string.theme_mode_follow,
                            R.string.theme_mode_light,
                            R.string.theme_mode_dark,
                        ).forEachIndexed { index, labelRes ->
                            FilterChip(
                                selected = themeMode == index,
                                onClick = {
                                    com.yunlu.kongjian.core.util.UiPrefs.setThemeMode(index)
                                    themeMode = index
                                },
                                label = { Text(stringResource(labelRes)) },
                                modifier = Modifier.padding(end = 8.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_dynamic_color),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                text = stringResource(R.string.settings_dynamic_color_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = com.yunlu.kongjian.core.util.UiPrefs.dynamicColor,
                            onCheckedChange = {
                                com.yunlu.kongjian.core.util.UiPrefs.setDynamicColor(it)
                            },
                            enabled = android.os.Build.VERSION.SDK_INT >=
                                android.os.Build.VERSION_CODES.S,
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_compact),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                text = stringResource(R.string.settings_compact_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        var compact by remember {
                            mutableStateOf(com.yunlu.kongjian.core.util.UiPrefs.compactRows)
                        }
                        Switch(
                            checked = compact,
                            onCheckedChange = {
                                com.yunlu.kongjian.core.util.UiPrefs.setCompactRows(it)
                                compact = it
                            },
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = stringResource(R.string.settings_entry_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Row {
                        TextButton(
                            onClick = {
                                val intent = android.content.Intent(
                                    android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS
                                ).apply {
                                    putExtra(
                                        android.provider.Settings.EXTRA_APP_PACKAGE,
                                        context.packageName,
                                    )
                                }
                                runCatching { context.startActivity(intent) }
                            },
                        ) {
                            Text(stringResource(R.string.settings_entry_notification))
                        }
                        TextButton(
                            onClick = {
                                val intent = android.content.Intent(
                                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    android.net.Uri.parse("package:" + context.packageName),
                                ).apply {
                                    addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                runCatching { context.startActivity(intent) }
                            },
                        ) {
                            Text(stringResource(R.string.settings_entry_autostart))
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = stringResource(R.string.settings_shizuku_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = when (shizukuStatus) {
                            com.yunlu.kongjian.data.shell.ShellStatus.READY ->
                                stringResource(R.string.settings_shizuku_ready)
                            com.yunlu.kongjian.data.shell.ShellStatus.CONNECTING ->
                                stringResource(R.string.settings_shizuku_connecting)
                            com.yunlu.kongjian.data.shell.ShellStatus.NO_PERMISSION ->
                                stringResource(R.string.settings_shizuku_no_permission)
                            else -> stringResource(R.string.settings_shizuku_unavailable)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row {
                        if (shizukuStatus == com.yunlu.kongjian.data.shell.ShellStatus.NO_PERMISSION ||
                            shizukuStatus == com.yunlu.kongjian.data.shell.ShellStatus.UNAVAILABLE
                        ) {
                            TextButton(onClick = { viewModel.requestShizukuPermission() }) {
                                Text(stringResource(R.string.settings_shizuku_grant))
                            }
                            TextButton(
                                onClick = {
                                    viewModel.openShizuku()?.let { runCatching { context.startActivity(it) } }
                                },
                            ) {
                                Text(stringResource(R.string.settings_shizuku_open))
                            }
                        }
                        TextButton(onClick = { viewModel.refreshShizuku() }) {
                            Text(stringResource(R.string.settings_shizuku_refresh))
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = stringResource(R.string.settings_privacy),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.settings_privacy_body),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = stringResource(R.string.settings_permission_note),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.settings_permission_body),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }

    // ---- per-bundle detail sheet ----------------------------------------
    val sheetItem = bundleSheet
    if (sheetItem != null) {
        val info = sheetItem.info
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { bundleSheet = null },
            title = { Text(stringResource(R.string.extracted_detail_title)) },
            text = {
                Column {
                    DetailLine(stringResource(R.string.extracted_detail_package), info?.packageName ?: "-")
                    DetailLine(stringResource(R.string.extracted_detail_version), info?.versionName ?: "-")
                    DetailLine(
                        stringResource(R.string.extracted_detail_size),
                        formatFileSize(context, info?.sizeBytes ?: 0L),
                    )
                    DetailLine(
                        stringResource(R.string.extracted_detail_time),
                        com.yunlu.kongjian.core.util.formatDateTime(info?.modifiedAt ?: 0L),
                    )
                    DetailLine(
                        stringResource(R.string.extracted_detail_sign),
                        info?.signatures?.firstOrNull()?.sha256 ?: "-",
                        mono = true,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val intent = viewModel.buildInstallIntent(sheetItem.dir)
                        if (intent != null) {
                            runCatching { context.startActivity(intent) }.onFailure {
                                scope.launch {
                                    snackbarHostState.showSnackbar(
                                        context.getString(R.string.detail_cannot_launch)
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
                        bundleSheet = null
                    },
                ) {
                    Text(stringResource(R.string.extracted_detail_install))
                }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = {
                            viewModel.deleteBundle(sheetItem.dir)
                            bundleSheet = null
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    context.getString(R.string.extracted_deleted)
                                )
                            }
                        },
                    ) {
                        Text(stringResource(R.string.extracted_detail_delete))
                    }
                    TextButton(onClick = { bundleSheet = null }) {
                        Text(stringResource(R.string.extract_close))
                    }
                }
            },
        )
    }

    // ---- picked-APK metadata dialog -------------------------------------
    val picked = apkSummary
    if (picked != null) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { viewModel.consumeApkSummary() },
            title = { Text(stringResource(R.string.settings_apk_parse_result)) },
            text = {
                Column {
                    DetailLine(stringResource(R.string.apk_parse_label), picked.label)
                    DetailLine(stringResource(R.string.apk_parse_package), picked.packageName)
                    DetailLine(
                        stringResource(R.string.apk_parse_version),
                        "${picked.versionName}（${picked.versionCode}）",
                    )
                    DetailLine(
                        stringResource(R.string.apk_parse_sdk),
                        "min ${picked.minSdk} / target ${picked.targetSdk}",
                    )
                    DetailLine(
                        stringResource(R.string.apk_parse_size),
                        formatFileSize(context, picked.sizeBytes),
                    )
                    DetailLine(
                        stringResource(R.string.apk_parse_permissions),
                        picked.permissionCount.toString(),
                    )
                    DetailLine(
                        stringResource(R.string.apk_parse_signature),
                        picked.signatureSha256.ifBlank { "-" },
                        mono = true,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.consumeApkSummary() }) {
                    Text(stringResource(R.string.extract_close))
                }
            },
        )
    }

    LaunchedEffect(apkParseFailed) {
        if (apkParseFailed) {
            snackbarHostState.showSnackbar(context.getString(R.string.settings_apk_parse_failed))
            viewModel.consumeApkSummary()
        }
    }
}

@Composable
private fun DetailLine(label: String, value: String, mono: Boolean = false) {
    Column(modifier = Modifier.padding(vertical = 3.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = if (mono) androidx.compose.ui.text.font.FontFamily.Monospace else null,
        )
    }
}