package com.yunlu.kongjian.feature.settings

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
                        Spacer(Modifier.height(12.dp))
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
}