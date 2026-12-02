package com.yunlu.kongjian.feature.feedback

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yunlu.kongjian.BuildConfig
import kotlinx.coroutines.delay
import java.net.URLEncoder

/**
 * Feedback page. Deliberately offline: the text is assembled on the device and
 * either copied to the clipboard or handed to the browser as a prefilled GitHub
 * issue. Nothing is uploaded by the app itself, which keeps the "no network
 * collection" promise on the privacy page true.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedbackScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var text by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("问题") }
    var attachDevice by remember { mutableStateOf(true) }
    var copied by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }

    val deviceInfo = remember { buildDeviceInfo(context) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(2500)
            copied = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("意见反馈", fontSize = 20.sp, fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "返回")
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
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(4.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 1.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "反馈只在本机生成",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "这个应用不联网收集任何数据。你写的内容会先拼成一段文字留在这台手机上，" +
                            "由你自己复制或者交给浏览器打开申诉页，应用本身不会替你上传。",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf("问题", "建议", "其他").forEach { label ->
                    FilterChip(
                        selected = kind == label,
                        onClick = { kind = label },
                        label = { Text(label, fontSize = 13.sp) },
                    )
                }
            }

            OutlinedTextField(
                value = text,
                onValueChange = { if (it.length <= 1200) text = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp),
                label = { Text("说说你遇到的情况") },
                placeholder = { Text("比如：在 Android 15 上点清理，扫出来 0 项") },
                supportingText = { Text("${text.length} / 1200", fontSize = 12.sp) },
            )

            Surface(
                shape = RoundedCornerShape(4.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 1.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "附加设备信息",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "版本、机型、系统版本，方便复现问题",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = attachDevice, onCheckedChange = { attachDevice = it })
                    }
                    if (attachDevice) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = deviceInfo,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = {
                        val payload = composePayload(kind, text, if (attachDevice) deviceInfo else "")
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("云麓空间反馈", payload))
                        copied = true
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("复制内容", fontSize = 14.sp)
                }
                OutlinedButton(
                    onClick = {
                        val payload = composePayload(kind, text, if (attachDevice) deviceInfo else "")
                        val title = "[反馈] " + if (text.isBlank()) kind else text.take(40)
                        val url = ISSUE_BASE + "?title=" + enc(title) + "&body=" + enc(payload.take(6000))
                        failure = try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            null
                        } catch (e: Exception) {
                            "没有能打开链接的浏览器，请先复制内容再手动提交"
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("去 GitHub 提交", fontSize = 14.sp)
                }
            }

            if (copied) {
                Text(
                    text = "已复制到剪贴板，去粘贴到任意渠道即可",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            failure?.let {
                Text(text = it, fontSize = 13.sp, color = MaterialTheme.colorScheme.error)
            }

            Text(
                text = "提交方式：GitHub Issues 需要登录账号；没有账号的话，把复制出来的文字发到你平时能联系到作者的地方就行。",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

private const val ISSUE_BASE = "https://github.com/180lisilence/yunlu-room/issues/new"

private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

private fun composePayload(kind: String, body: String, deviceInfo: String): String {
    val head = if (body.isBlank()) "（没有填写描述）" else body.trim()
    return buildString {
        append("【").append(kind).append("】").append('\n')
        append(head).append('\n')
        if (deviceInfo.isNotBlank()) {
            append('\n')
            append("---- 设备信息 ----\n")
            append(deviceInfo)
        }
    }
}

private fun buildDeviceInfo(context: Context): String {
    val metrics = context.resources.displayMetrics
    return buildString {
        append("版本：").append(BuildConfig.VERSION_NAME)
        append(" (").append(BuildConfig.VERSION_CODE).append(")\n")
        append("机型：").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n')
        append("系统：Android ").append(Build.VERSION.RELEASE)
        append(" / SDK ").append(Build.VERSION.SDK_INT).append('\n')
        append("ABI：").append(Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown").append('\n')
        append("屏幕：").append(metrics.widthPixels).append('x').append(metrics.heightPixels)
        append(" @").append(metrics.densityDpi).append("dpi\n")
        append("包名：").append(context.packageName)
    }
}
