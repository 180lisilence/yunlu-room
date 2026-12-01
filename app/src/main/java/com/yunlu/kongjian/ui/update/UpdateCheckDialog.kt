package com.yunlu.kongjian.ui.update

import android.widget.Toast
import androidx.compose.foundation.layout.Column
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
import com.yunlu.kongjian.BuildConfig
import com.yunlu.kongjian.R
import com.yunlu.kongjian.core.util.formatFileSize

/**
 * Result dialog of the manual check started from the 「我的」 page. Mirrors the
 * launch-time prompt but also answers "已是最新" with the channel version and
 * the check timestamp, which is what a manual check is expected to report.
 */
@Composable
fun UpdateCheckDialog(
    onClose: () -> Unit,
    viewModel: UpdateCheckViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val close: () -> Unit = {
        viewModel.dismiss()
        onClose()
    }

    // Download finished: hand the APK to the system installer right away.
    val ready = state as? UpdateCheckViewModel.State.Ready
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
        is UpdateCheckViewModel.State.Hidden -> Unit

        is UpdateCheckViewModel.State.Checking -> AlertDialog(
            onDismissRequest = close,
            title = { Text(stringResource(R.string.update_check)) },
            text = { Text(stringResource(R.string.update_checking)) },
            confirmButton = {},
        )

        is UpdateCheckViewModel.State.UpToDate -> AlertDialog(
            onDismissRequest = close,
            title = { Text(stringResource(R.string.update_latest, BuildConfig.VERSION_NAME)) },
            text = {
                Text(
                    text = stringResource(
                        R.string.update_last_check,
                        current.checkedAt.ifBlank { "-" },
                        current.remote.ifBlank { "-" },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                TextButton(onClick = close) {
                    Text(stringResource(R.string.update_dialog_later))
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.check() }) {
                    Text(stringResource(R.string.update_check))
                }
            },
        )

        is UpdateCheckViewModel.State.Found -> AlertDialog(
            onDismissRequest = close,
            title = { Text(stringResource(R.string.update_dialog_title, current.info.versionName)) },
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
                TextButton(onClick = { viewModel.download() }) {
                    Text(stringResource(R.string.update_download))
                }
            },
            dismissButton = {
                TextButton(onClick = close) {
                    Text(stringResource(R.string.update_dialog_later))
                }
            },
        )

        is UpdateCheckViewModel.State.Downloading -> AlertDialog(
            // Replacement must not start before the APK is complete.
            onDismissRequest = {},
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

        is UpdateCheckViewModel.State.Ready -> AlertDialog(
            onDismissRequest = close,
            title = { Text(stringResource(R.string.update_ready, current.versionName)) },
            text = { Text(stringResource(R.string.update_dialog_ready_body)) },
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
                    Text(stringResource(R.string.update_install))
                }
            },
            dismissButton = {
                TextButton(onClick = close) {
                    Text(stringResource(R.string.update_dialog_later))
                }
            },
        )

        is UpdateCheckViewModel.State.Failed -> AlertDialog(
            onDismissRequest = close,
            title = { Text(stringResource(R.string.update_dialog_failed_title)) },
            text = { Text(stringResource(R.string.update_dialog_failed, current.message)) },
            confirmButton = {
                TextButton(onClick = { viewModel.check() }) {
                    Text(stringResource(R.string.update_dialog_retry))
                }
            },
            dismissButton = {
                TextButton(onClick = close) {
                    Text(stringResource(R.string.update_dialog_later))
                }
            },
        )
    }
}
