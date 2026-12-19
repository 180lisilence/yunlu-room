package com.yunlu.kongjian.feature.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.width
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import com.yunlu.kongjian.BuildConfig
import com.yunlu.kongjian.R
import com.yunlu.kongjian.core.util.formatFileSize
import com.yunlu.kongjian.data.shell.ShellStatus
import kotlinx.coroutines.launch

/**
 * Settings screen, drawn to the "ink + mint" original design: flat dark
 * background, 24dp cards, one status pill per section, no heavy dividers.
 */
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenPrivacy: () -> Unit = {},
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
    val capabilitySummary by viewModel.capabilitySummary.collectAsStateWithLifecycle()
    val shizukuTest by viewModel.shizukuTest.collectAsStateWithLifecycle()
    val apkSummary by viewModel.apkSummary.collectAsStateWithLifecycle()
    val silentState by viewModel.silentState.collectAsStateWithLifecycle()
    val apkFailed by viewModel.apkFailed.collectAsStateWithLifecycle()
    val catalogBusy by viewModel.catalogBusy.collectAsStateWithLifecycle()
    // Registered once at the top of the composition; the picker itself only
    // launches on tap, so nothing here runs during the first frame.
    val pickApk = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri == null) viewModel.clearApkSummary() else viewModel.parsePickedApk(uri, null)
    }
    // System usage-access page; on return, re-probe the capability set so the
    // row flips to 已解锁 without leaving settings.
    val usageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { viewModel.refreshCapabilities() }

    fun openUsageAccessSettings() {
        runCatching {
            usageLauncher.launch(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        }
    }

    val lastFailure by viewModel.lastFailure.collectAsStateWithLifecycle()
    val bundles by viewModel.bundles.collectAsStateWithLifecycle()
    var bundleSheet by remember { mutableStateOf<ExtractedBundleItem?>(null) }
    var themeMode by remember { mutableStateOf(com.yunlu.kongjian.core.util.UiPrefs.themeMode) }
    var dynamicColor by remember {
        mutableStateOf(com.yunlu.kongjian.core.util.UiPrefs.dynamicColor)
    }
    var compactRows by remember {
        mutableStateOf(com.yunlu.kongjian.core.util.UiPrefs.compactRows)
    }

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
                    runCatching { context.startActivity(intent) }.onFailure {
                        snackbarHostState.showSnackbar(
                            context.getString(R.string.settings_open_dir_failed)
                        )
                    }
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.catalogResult.collect { result ->
            when (result) {
                is CatalogResult.Done -> {
                    val export = result.export
                    val msg = if (export.publishedToDownloads) {
                        context.getString(
                            R.string.settings_catalog_done,
                            export.thirdpartyCount,
                            export.systemCount,
                        )
                    } else {
                        context.getString(R.string.settings_catalog_done_partial)
                    }
                    snackbarHostState.showSnackbar(msg)
                }
                is CatalogResult.Failed -> snackbarHostState.showSnackbar(
                    context.getString(R.string.settings_catalog_failed, result.message)
                )
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize()) {
            GridBackdrop()
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState()),
            ) {
                ConsoleHeader(
                    title = stringResource(R.string.settings_title),
                    onBack = onBack,
                )

                Column(
                    modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // ---- 01 update --------------------------------------
                    Panel(
                        index = "01",
                        tag = "UPDATE",
                        title = stringResource(R.string.update_title),
                        trailing = updateToken(updateState),
                        trailingWarn = updateState is UpdateUiState.Error,
                    ) {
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

                        is UpdateUiState.UpToDate -> Column {
                            Text(
                                text = stringResource(R.string.update_latest, update.currentVersion),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                text = if (update.checkedAt.isBlank()) {
                                    stringResource(R.string.update_never_checked)
                                } else {
                                    stringResource(
                                        R.string.update_last_check,
                                        update.checkedAt,
                                        update.remoteVersion.ifBlank { "-" },
                                    )
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        is UpdateUiState.Found -> Column {
                            Text(
                                text = stringResource(
                                    R.string.update_dialog_title,
                                    update.info.versionName,
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                text = stringResource(
                                    R.string.update_dialog_size,
                                    formatFileSize(context, update.info.sizeBytes),
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (update.info.notes.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = update.info.notes.trim().take(600),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        is UpdateUiState.Downloading -> {
                            Text(
                                text = stringResource(
                                    R.string.update_downloading,
                                    update.versionName,
                                    update.percent,
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = { update.percent / 100f },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp),
                                strokeCap = androidx.compose.ui.graphics.StrokeCap.Round,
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
                                stringResource(R.string.update_error, update.code.substringAfter(':'))
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        TextButton(
                            onClick = { viewModel.checkUpdate() },
                            enabled = updateState !is UpdateUiState.Checking &&
                                updateState !is UpdateUiState.Downloading,
                        ) { Text(stringResource(R.string.update_check)) }
                        if (updateState is UpdateUiState.Found) {
                            TextButton(onClick = { viewModel.startDownload() }) {
                                Text(stringResource(R.string.update_download))
                            }
                        }
                        if (updateState is UpdateUiState.Ready) {
                            TextButton(
                                onClick = {
                                    val intent = viewModel.installIntent()
                                    if (intent != null) {
                                        runCatching { context.startActivity(intent) }.onFailure {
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
                                        runCatching {
                                            context.startActivity(viewModel.unknownSourcesIntent())
                                        }
                                    }
                                },
                            ) { Text(stringResource(R.string.update_install)) }
                        }
                    }
                }

                // ---- 02 shell -----------------------------------------
                Panel(
                    index = "02",
                    tag = "SHELL",
                    title = stringResource(R.string.settings_shizuku_title),
                    trailing = shellToken(shizukuStatus),
                    trailingWarn = shizukuStatus != ShellStatus.READY,
                ) {
                    Text(
                        text = when (shizukuStatus) {
                            ShellStatus.READY -> stringResource(R.string.settings_shizuku_ready)
                            ShellStatus.CONNECTING -> stringResource(R.string.settings_shizuku_connecting)
                            ShellStatus.NO_PERMISSION -> stringResource(R.string.settings_shizuku_no_permission)
                            else -> stringResource(R.string.settings_shizuku_unavailable)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val testText = shizukuTest
                    if (testText != null) {
                        Spacer(Modifier.height(8.dp))
                        Toast(testText)
                    }
                    Spacer(Modifier.height(2.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (shizukuStatus == ShellStatus.NO_PERMISSION ||
                            shizukuStatus == ShellStatus.UNAVAILABLE
                        ) {
                            TextButton(onClick = { viewModel.requestShizukuPermission() }) {
                                Text(stringResource(R.string.settings_shizuku_grant))
                            }
                            TextButton(
                                onClick = {
                                    viewModel.openShizuku()?.let {
                                        runCatching { context.startActivity(it) }
                                    }
                                },
                            ) { Text(stringResource(R.string.settings_shizuku_open)) }
                        }
                        TextButton(onClick = { viewModel.refreshShizuku() }) {
                            Text(stringResource(R.string.settings_shizuku_refresh))
                        }
                        if (shizukuStatus == ShellStatus.READY) {
                            TextButton(onClick = { viewModel.runShizukuSelfTest() }) {
                                Text(stringResource(R.string.settings_shizuku_selftest))
                            }
                        }
                    }
                }

                // ---- 03 capability tiers -----------------------------
                SectionCard(
                    title = stringResource(R.string.settings_capability_title),
                    pill = when {
                        capabilitySummary.hasPrivilegedBackend -> "提权已就绪"
                        capabilitySummary.missingPermissionTier.isEmpty() -> "基础权限齐全"
                        else -> "部分权限未解锁"
                    },
                    pillDanger = !capabilitySummary.hasPrivilegedBackend &&
                        capabilitySummary.missingPermissionTier.isNotEmpty(),
                ) {
                    CapabilityRow(
                        label = stringResource(R.string.settings_capability_usage),
                        unlocked = capabilitySummary.canShowUsageUi,
                        onGrant = { openUsageAccessSettings() },
                    )
                    Spacer(Modifier.height(6.dp))
                    CapabilityRow(
                        label = stringResource(R.string.settings_capability_storage),
                        unlocked = capabilitySummary.canScanPublicStorage,
                    )
                    Spacer(Modifier.height(6.dp))
                    CapabilityRow(
                        label = stringResource(R.string.settings_capability_privileged),
                        unlocked = capabilitySummary.hasPrivilegedBackend,
                    )
                    if (capabilitySummary.missingPermissionTier.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(
                                R.string.settings_capability_missing,
                                capabilitySummary.missingPermissionTier.joinToString("、"),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // ---- 03 appearance ------------------------------------
                Panel(
                    index = "03",
                    tag = "APPEARANCE",
                    title = stringResource(R.string.settings_theme_title),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.theme_mode_title),
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            text = when (themeMode) {
                                1 -> "LIGHT"
                                2 -> "DARK"
                                else -> "AUTO"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            "AUTO" to R.string.theme_mode_follow,
                            "LIGHT" to R.string.theme_mode_light,
                            "DARK" to R.string.theme_mode_dark,
                        ).forEachIndexed { index, pair ->
                            Slot(
                                caption = pair.first,
                                hint = stringResource(pair.second),
                                selected = themeMode == index,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    com.yunlu.kongjian.core.util.UiPrefs.setThemeMode(index)
                                    themeMode = index
                                },
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    ConsoleToggle(
                        title = stringResource(R.string.settings_dynamic_color),
                        checked = dynamicColor,
                        enabled = android.os.Build.VERSION.SDK_INT >=
                            android.os.Build.VERSION_CODES.S,
                        onChange = {
                            com.yunlu.kongjian.core.util.UiPrefs.setDynamicColor(it)
                            dynamicColor = it
                        },
                    )
                    ConsoleToggle(
                        title = stringResource(R.string.settings_compact),
                        checked = compactRows,
                        onChange = {
                            com.yunlu.kongjian.core.util.UiPrefs.setCompactRows(it)
                            compactRows = it
                        },
                    )
                }

                // ---- 04 update config ---------------------------------
                Panel(
                    index = "04",
                    tag = "UPDATE CFG",
                    title = stringResource(R.string.settings_update_title),
                    trailing = if (ignoredVersion > 0) "IGNORED $ignoredVersion" else null,
                ) {
                    ConsoleToggle(
                        title = stringResource(R.string.settings_update_wifi),
                        checked = wifiOnly,
                        onChange = { viewModel.setWifiOnly(it) },
                    )
                    ConsoleToggle(
                        title = stringResource(R.string.settings_beta_channel),
                        checked = betaChannel,
                        onChange = { viewModel.setBetaChannel(it) },
                    )
                    if (ignoredVersion > 0) {
                        TextButton(onClick = { viewModel.clearIgnoredVersion() }) {
                            Text(stringResource(R.string.settings_update_ignored_clear))
                        }
                    }
                    val failure = lastFailure
                    if (failure != null) {
                        Hairline()
                        Text(
                            text = "LAST FAILURE",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Text(
                            text = failure,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(onClick = { viewModel.clearLastFailure() }) {
                            Text(stringResource(R.string.settings_failure_clear))
                        }
                    }
                }

                // ---- 05 storage ---------------------------------------
                val (count, bytes) = summary
                val silent = silentState
                Panel(
                    index = "05",
                    tag = "STORAGE",
                    title = stringResource(R.string.settings_extracted_title),
                    trailing = count.toString().padStart(2, '0'),
                ) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = count.toString().padStart(2, '0'),
                            fontSize = 28.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Light,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = if (count == 0) {
                                stringResource(R.string.settings_extracted_empty)
                            } else {
                                formatFileSize(context, bytes)
                            },
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(onClick = { viewModel.openExtractDir() }) {
                            Text(stringResource(R.string.settings_open_extract_dir))
                        }
                    }
                    if (silent != null) {
                        Spacer(Modifier.height(6.dp))
                        Toast(silent)
                    }
                    if (count > 0) {
                        TextButton(onClick = { viewModel.clearExtracted() }) {
                            Text(stringResource(R.string.settings_extracted_action))
                        }
                        Text(
                            text = stringResource(R.string.extracted_item_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(4.dp))
                        bundles.forEach { item ->
                            val info = item.info
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { bundleSheet = item }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = info?.apkFile?.name ?: item.dir.name,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1,
                                    )
                                    Text(
                                        text = (info?.versionName ?: "-") + " 路 " +
                                            formatFileSize(context, info?.sizeBytes ?: 0L),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(
                                    text = ">",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.secondary,
                                )
                            }
                        }
                    }
                }

                // ---- catalog export ------------------------------------
                Panel(
                    index = "06",
                    tag = "CATALOG",
                    title = stringResource(R.string.settings_catalog_title),
                ) {
                    Text(
                        text = stringResource(R.string.settings_catalog_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    TextButton(
                        onClick = { viewModel.exportCatalog() },
                        enabled = !catalogBusy,
                    ) {
                        Text(
                            if (catalogBusy) {
                                stringResource(R.string.settings_catalog_busy)
                            } else {
                                stringResource(R.string.settings_catalog_button)
                            },
                        )
                    }
                }

                // ---- 06 entry -----------------------------------------
                Panel(
                    index = "06",
                    tag = "ENTRY",
                    title = stringResource(R.string.settings_entry_title),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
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
                        ) { Text(stringResource(R.string.settings_entry_notification)) }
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
                        ) { Text(stringResource(R.string.settings_entry_autostart)) }
                    }
                }

                // ---- 07 about -----------------------------------------
                Panel(
                    index = "07",
                    tag = "ABOUT",
                    title = stringResource(R.string.settings_about),
                ) {
                    MonoKeyValue("版本", BuildConfig.VERSION_NAME)
                    MonoKeyValue("开发者", "云麓出品")
                }

                // ---- 08 inspect ---------------------------------------
                Panel(
                    index = "08",
                    tag = "INSPECT",
                    title = stringResource(R.string.settings_apk_parse_title),
                ) {
                    if (apkSummary == null) {
                        Text(
                            text = if (apkFailed) {
                                stringResource(R.string.settings_apk_parse_failed)
                            } else {
                                stringResource(R.string.settings_apk_parse_desc)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(onClick = { pickApk.launch("application/vnd.android.package-archive") }) {
                            Text(stringResource(R.string.settings_apk_parse_button))
                        }
                    } else {
                        val apk = apkSummary!!
                        MonoKeyValue("应用名称", apk.label)
                        MonoKeyValue("包名", apk.packageName)
                        MonoKeyValue("版本", apk.versionName + "（" + apk.versionCode + "）")
                        MonoKeyValue(
                            "系统要求",
                            com.yunlu.kongjian.data.PlainWords.systemRequirement(
                                apk.minSdk, apk.targetSdk,
                            ),
                        )
                        MonoKeyValue("权限数量", apk.permissionCount.toString() + " 项")
                        MonoKeyValue("体积", formatFileSize(context, apk.sizeBytes))
                        Text(
                            text = apk.signatureSha256,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Row {
                            TextButton(onClick = { pickApk.launch("application/vnd.android.package-archive") }) {
                                Text(stringResource(R.string.settings_apk_parse_button))
                            }
                            TextButton(onClick = { viewModel.clearApkSummary() }) {
                                Text(stringResource(R.string.extract_close))
                            }
                        }
                    }
                }

                // ---- 09 policy ----------------------------------------
                Panel(
                    index = "09",
                    tag = "POLICY",
                    title = stringResource(R.string.settings_privacy),
                ) {
                    Text(
                        text = stringResource(R.string.settings_privacy_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Hairline()
                    Text(
                        text = stringResource(R.string.settings_permission_note),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = stringResource(R.string.settings_permission_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Hairline()
                    TextButton(onClick = onOpenPrivacy) {
                        Text("查看完整隐私说明")
                    }
                }

                SettingsFooter()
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
                ) { Text(stringResource(R.string.extracted_detail_install)) }
            },
            dismissButton = {
                Row {
                    if (shizukuStatus == ShellStatus.READY) {
                        TextButton(
                            onClick = {
                                val apk = sheetItem.info?.apkFile
                                    ?: sheetItem.dir.listFiles()
                                        ?.firstOrNull { it.name.endsWith(".apk", true) }
                                if (apk != null) viewModel.silentInstallApk(apk)
                                bundleSheet = null
                            },
                        ) { Text(stringResource(R.string.extracted_detail_silent)) }
                    }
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
                    ) { Text(stringResource(R.string.extracted_detail_delete)) }
                    TextButton(onClick = { bundleSheet = null }) {
                        Text(stringResource(R.string.extract_close))
                    }
                }
            },
        )
    }
}

// ---------------------------------------------------------------- pieces

@Composable
private fun SectionCard(
    title: String,
    pill: String? = null,
    pillDanger: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                if (pill != null) StatusPill(pill, danger = pillDanger)
            }
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun StatusPill(text: String, danger: Boolean = false) {
    val color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Surface(
        shape = RoundedCornerShape(50),
        color = color.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.35f)),
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelSmall,
            color = color,
        )
    }
}

@Composable
private fun CapabilityRow(
    label: String,
    unlocked: Boolean,
    onGrant: (() -> Unit)? = null,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
        )
        if (!unlocked && onGrant != null) {
            TextButton(onClick = onGrant) { Text("去授予") }
        }
        StatusPill(if (unlocked) "已解锁" else "未解锁", danger = !unlocked)
    }
}

@Composable
private fun ChoiceBlock(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val accent = MaterialTheme.colorScheme.primary
    Surface(
        modifier = modifier
            .height(48.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = if (selected) accent.copy(alpha = 0.12f) else Color.Transparent,
        border = BorderStroke(
            1.dp,
            if (selected) accent else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (selected) {
                    Icon(
                        Icons.Filled.Check,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = accent,
                    )
                    Spacer(Modifier.size(4.dp))
                }
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (selected) accent else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    desc: String?,
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            if (desc != null) {
                Text(
                    text = desc,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            enabled = enabled,
        )
    }
}

@Composable
private fun AboutRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun updatePill(state: UpdateUiState): String = when (state) {
    is UpdateUiState.Checking -> stringResource(R.string.settings_pill_checking)
    is UpdateUiState.UpToDate -> stringResource(R.string.settings_pill_latest)
    is UpdateUiState.Downloading, is UpdateUiState.Ready -> stringResource(R.string.settings_pill_new)
    is UpdateUiState.Error -> stringResource(R.string.settings_pill_error)
    else -> stringResource(R.string.settings_pill_pending)
}

@Composable
private fun updateToken(state: UpdateUiState): String = when (state) {
    is UpdateUiState.Checking -> "CHECKING"
    is UpdateUiState.UpToDate -> "UP TO DATE"
    is UpdateUiState.Found -> "NEW " + state.info.versionName
    is UpdateUiState.Downloading -> "DOWN"
    is UpdateUiState.Ready -> "READY"
    is UpdateUiState.Error -> "FAILED"
    else -> "IDLE"
}

@Composable
private fun shellToken(status: ShellStatus): String = when (status) {
    ShellStatus.READY -> "READY"
    ShellStatus.NO_PERMISSION -> "NO PERM"
    ShellStatus.CONNECTING -> "LINKING"
    else -> "ABSENT"
}

@Composable
private fun pillFor(status: ShellStatus): String = when (status) {
    ShellStatus.READY -> stringResource(R.string.settings_pill_ready)
    ShellStatus.NO_PERMISSION -> stringResource(R.string.settings_pill_no_perm)
    ShellStatus.CONNECTING -> stringResource(R.string.settings_shizuku_connecting)
    else -> stringResource(R.string.settings_pill_unavailable)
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

