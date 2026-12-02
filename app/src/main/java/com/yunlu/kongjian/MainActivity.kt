package com.yunlu.kongjian

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import com.yunlu.kongjian.data.SafeStore
import com.yunlu.kongjian.feature.appdetail.AppDetailScreen
import com.yunlu.kongjian.feature.home.HomeShell
import com.yunlu.kongjian.feature.clean.SpaceCleanScreen
import com.yunlu.kongjian.feature.feedback.FeedbackScreen
import com.yunlu.kongjian.feature.privacy.PrivacyScreen
import com.yunlu.kongjian.feature.settings.SettingsScreen
import com.yunlu.kongjian.feature.storage.StorageScreen
import com.yunlu.kongjian.feature.usage.UsageScreen
import com.yunlu.kongjian.ui.theme.AppManagerTheme
import com.yunlu.kongjian.ui.update.AppUpdateDialog
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AppManagerTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        val navController = rememberNavController()
                        NavHost(navController = navController, startDestination = "home") {
                            composable("home") {
                                HomeShell(
                                    // Package names are [a-zA-Z0-9_.] only, so they
                                    // are safe to embed directly in a route.
                                    onAppClick = { pkg -> navController.navigate("detail/$pkg") },
                                    onOpenSettings = { navController.navigate("settings") },
                                    onOpenStorage = { navController.navigate("storage") },
                                    onOpenUsage = { navController.navigate("usage") },
                                    onOpenClean = { navController.navigate("clean") },
                                    onOpenSite = {
                                        runCatching {
                                            startActivity(
                                                Intent(
                                                    Intent.ACTION_VIEW,
                                                    android.net.Uri.parse(
                                                        "https://180lisilence.github.io/yunlu-room"
                                                    ),
                                                )
                                            )
                                        }
                                    },
                                    onOpenFeedback = { navController.navigate("feedback") },
                                )
                            }
                            composable(
                                route = "detail/{packageName}",
                                arguments = listOf(
                                    navArgument("packageName") { type = NavType.StringType }
                                ),
                            ) {
                                AppDetailScreen(onBack = { navController.popBackStack() })
                            }
                            composable("settings") {
                                SettingsScreen(
                                    onBack = { navController.popBackStack() },
                                    onOpenPrivacy = { navController.navigate("privacy") },
                                )
                            }
                            composable("privacy") {
                                PrivacyScreen(onBack = { navController.popBackStack() })
                            }
                            composable("storage") {
                                StorageScreen(onBack = { navController.popBackStack() })
                            }
                            composable("usage") {
                                UsageScreen(onBack = { navController.popBackStack() })
                            }
                            composable("clean") {
                                SpaceCleanScreen(onBack = { navController.popBackStack() })
                            }
                            composable("feedback") {
                                FeedbackScreen(onBack = { navController.popBackStack() })
                            }
                        }
                        AppUpdateDialog()
                        ModeIntroDialog()
                        FarewellDialog()
                        CrashReportDialog()
                    }
                }
            }
        }
    }
}

/**
 * First launch only: picks between "基础模式" (no special permission at all) and
 * "增强模式" (all-files access, which powers the clean-up scans). Shown from the
 * very first frame, not buried inside the clean page, so nobody reaches the
 * cleaner without having made that choice.
 */
@Composable
private fun ModeIntroDialog() {
    val context = LocalContext.current
    val store = remember {
        EntryPointAccessors.fromApplication(
            context.applicationContext,
            ModeIntroEntryPoint::class.java,
        ).safeStore()
    }
    var visible by remember { mutableStateOf(!store.introSeen) }
    if (!visible) return
    AlertDialog(
        onDismissRequest = { /* 必须选一个模式，不允许空白关闭 */ },
        title = { Text("先选一种工作模式") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "基础模式：不申请任何特殊权限。应用列表、详细信息、权限、签名、系统卸载、导出 APK 都能用。",
                )
                Text("")
                Text(
                    "增强模式：在基础模式之上申请「所有文件访问」，用来扫描垃圾、重复文件、空文件夹、卸载残留和微信/QQ 专清。清理走回收站，7 天内可恢复。",
                )
                Text("")
                Text("随时可以在「设置」里切换，也可以随时把权限收回。")
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    store.enhanced = true
                    store.introSeen = true
                    visible = false
                    runCatching {
                        context.startActivity(
                            Intent(
                                android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                android.net.Uri.parse("package:${context.packageName}"),
                            ),
                        )
                    }
                }
            ) { Text("增强模式") }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    store.enhanced = false
                    store.introSeen = true
                    visible = false
                }
            ) { Text("基础模式") }
        },
    )
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface ModeIntroEntryPoint {
    fun safeStore(): SafeStore
}

/**
 * One-shot farewell for the final release (3.1). Deliberately declared after
 * [ModeIntroDialog] so a first-run user picks their mode before being told the
 * project is over, and gated on `introSeen` so the two dialogs never stack.
 */
@Composable
private fun FarewellDialog() {
    val context = LocalContext.current
    val store = remember {
        EntryPointAccessors.fromApplication(
            context.applicationContext,
            ModeIntroEntryPoint::class.java,
        ).safeStore()
    }
    var visible by remember { mutableStateOf(store.introSeen && !store.farewellSeen) }
    if (!visible) return
    AlertDialog(
        onDismissRequest = {
            store.farewellSeen = true
            visible = false
        },
        title = { Text("云麓空间 · 收官") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text("3.1 是最后一个版本。之后不再新增功能，也不会有功能型更新。")
                Text("")
                Text(
                    "从 1.0 的「看得见、卸得掉」，到 3.x 的存储拆分、回收站清理、" +
                        "权限风险提示和六源更新，该做的都做完了。"
                )
                Text("")
                Text(
                    "数据全部留在本机，应用可以继续用。万一哪天服务器下线，" +
                        "更新链路会自动改走 GitHub 那条路。"
                )
                Text("")
                Text("三代方案、复盘记录和回归清单都在仓库里公开，没有藏起来。")
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    store.farewellSeen = true
                    visible = false
                }
            ) { Text("知道了") }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(
                                Intent.ACTION_VIEW,
                                android.net.Uri.parse(
                                    "https://180lisilence.github.io/yunlu-room"
                                ),
                            )
                        )
                    }
                    store.farewellSeen = true
                    visible = false
                }
            ) { Text("去仓库看看") }
        },
    )
}

/**
 * Shows the trace of the previous crash, if any, so a screen-specific crash can
 * be reported without a USB cable. The log is cleared once acknowledged.
 */
@Composable
private fun CrashReportDialog() {
    val context = LocalContext.current
    var text by remember { mutableStateOf(AppManagerApplication.readCrash(context)) }
    val current = text ?: return
    AlertDialog(
        onDismissRequest = {
            AppManagerApplication.clearCrash(context)
            text = null
        },
        title = { Text("上次运行崩溃了") },
        text = {
            Column(
                modifier = Modifier
                    .height(360.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = current,
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    AppManagerApplication.clearCrash(context)
                    text = null
                }
            ) { Text("我知道了") }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    val share = Intent(Intent.ACTION_SEND)
                        .setType("text/plain")
                        .putExtra(
                            Intent.EXTRA_TEXT,
                            AppManagerApplication.redactCrash(current),
                        )
                    runCatching {
                        context.startActivity(Intent.createChooser(share, "发送崩溃日志"))
                    }
                    AppManagerApplication.clearCrash(context)
                    text = null
                }
            ) { Text("发送日志") }
        },
    )
}
