package com.yunlu.kongjian.ui.update

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yunlu.kongjian.R
import com.yunlu.kongjian.core.util.formatFileSize

/**
 * Launch-time update prompt. Shows nothing unless a newer build was found, so
 * the first screen is never blocked by network work.
 */
@Composable
fun AppUpdateDialog(viewModel: UpdateViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(Unit) { viewModel.checkOnLaunch() }

    // 下载完成即自动拉起系统安装器：用户只需在系统弹窗里点一次「安装」。
    val ready = state as? UpdateViewModel.State.Ready
    LaunchedEffect(ready) {
        if (ready != null) {
            val intent = viewModel.installIntent()
            if (intent != null) {
                runCatching { context.startActivity(intent) }.onFailure {
                    Toast.makeText(
                        context,
                        context.getString(R.string.update_dialog_failed, it.message ?: ""),
                        Toast.LENGTH_LONG,
                    ).show()
                }
            } else {
                Toast.makeText(
                    context,
                    context.getString(R.string.update_need_permission),
                    Toast.LENGTH_LONG,
                ).show()
                runCatching { context.startActivity(viewModel.unknownSourcesIntent()) }
            }
        }
    }

    when (val current = state) {
        is UpdateViewModel.State.Silent -> Unit

        is UpdateViewModel.State.Found -> AlertDialog(
            onDismissRequest = { if (!current.info.critical) viewModel.dismiss() },
            title = {
                Text(
                    if (current.info.critical) {
                        stringResource(R.string.update_dialog_title_mandatory, current.info.versionName)
                    } else {
                        stringResource(R.string.update_dialog_title, current.info.versionName)
                    },
                )
            },
            text = {
                Column {
                    Text(
                        text = stringResource(
                            R.string.update_dialog_size,
                            formatFileSize(context, current.info.sizeBytes),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (current.info.notes.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = current.info.notes.trim().take(600),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.startDownload() }) {
                    Text(stringResource(R.string.update_dialog_update))
                }
            },
            dismissButton = if (current.info.critical) {
                null
            } else {
                {
                    Row {
                        TextButton(onClick = { viewModel.ignoreThisVersion() }) {
                            Text(stringResource(R.string.update_dialog_ignore))
                        }
                        TextButton(onClick = { viewModel.dismiss() }) {
                            Text(stringResource(R.string.update_dialog_later))
                        }
                    }
                }
            },
        )

        is UpdateViewModel.State.WaitingWifi -> AlertDialog(
            onDismissRequest = { if (!current.info.critical) viewModel.dismiss() },
            title = { Text(stringResource(R.string.update_dialog_wifi_title)) },
            text = { Text(stringResource(R.string.update_dialog_wifi_body)) },
            confirmButton = {
                TextButton(onClick = { viewModel.startDownload(force = true) }) {
                    Text(stringResource(R.string.update_dialog_wifi_continue))
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismiss() }) {
                    Text(stringResource(R.string.update_dialog_later))
                }
            },
        )

        is UpdateViewModel.State.Downloading -> AlertDialog(
            // Package replacement must not start before the APK is complete.
            onDismissRequest = { },
            title = { Text(stringResource(R.string.update_dialog_downloading, current.versionName)) },
            text = {
                Column {
                    LinearProgressIndicator(
                        progress = { current.percent / 100f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(text = "${current.percent}%", style = MaterialTheme.typography.bodyMedium)
                }
            },
            confirmButton = {},
        )

        is UpdateViewModel.State.Ready -> AlertDialog(
            onDismissRequest = { viewModel.dismiss() },
            title = { Text(stringResource(R.string.update_dialog_ready_title, current.versionName)) },
            text = { Text(stringResource(R.string.update_dialog_auto_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val intent = viewModel.installIntent()
                        if (intent != null) {
                            runCatching { context.startActivity(intent) }.onFailure {
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.update_dialog_failed, it.message ?: ""),
                                    Toast.LENGTH_LONG,
                                ).show()
                            }
                        } else {
                            Toast.makeText(
                                context,
                                context.getString(R.string.update_need_permission),
                                Toast.LENGTH_LONG,
                            ).show()
                            runCatching { context.startActivity(viewModel.unknownSourcesIntent()) }
                        }
                    },
                ) {
                    Text(stringResource(R.string.update_dialog_reinstall))
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismiss() }) {
                    Text(stringResource(R.string.update_dialog_later))
                }
            },
        )

        is UpdateViewModel.State.Failed -> AlertDialog(
            onDismissRequest = { viewModel.dismiss() },
            title = { Text(stringResource(R.string.update_dialog_failed_title)) },
            text = { Text(stringResource(R.string.update_dialog_failed, current.message)) },
            confirmButton = {
                TextButton(onClick = { viewModel.retry() }) {
                    Text(stringResource(R.string.update_dialog_retry))
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismiss() }) {
                    Text(stringResource(R.string.update_dialog_later))
                }
            },
        )
    }
}
