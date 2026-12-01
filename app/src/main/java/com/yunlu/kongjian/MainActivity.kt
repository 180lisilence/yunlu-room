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
import com.yunlu.kongjian.feature.appdetail.AppDetailScreen
import com.yunlu.kongjian.feature.home.HomeShell
import com.yunlu.kongjian.feature.clean.SpaceCleanScreen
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
                        }
                        AppUpdateDialog()
                        CrashReportDialog()
                    }
                }
            }
        }
    }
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
