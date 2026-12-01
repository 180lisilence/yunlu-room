package com.yunlu.kongjian.data.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.yunlu.kongjian.R
import com.yunlu.kongjian.data.UpdateInfo
import com.yunlu.kongjian.data.Updater
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Foreground download service: keeps the updater alive (and visible in the
 * shade) when the app is backgrounded or the screen is off, so a large APK is
 * not killed halfway by the system.
 *
 * Progress and completion are pushed back to [com.yunlu.kongjian.ui.update.UpdateViewModel]
 * through package-scoped broadcasts.
 */
@AndroidEntryPoint
class UpdateDownloadService : Service() {

    @Inject
    lateinit var updater: Updater

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val info = intent?.let { readInfo(it) }
        if (info == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        ensureChannel()
        startForegroundCompat(
            NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(getString(R.string.update_notify_title, info.versionName))
                .setContentText(getString(R.string.update_notify_progress, 0))
                .setProgress(100, 0, true)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build(),
        )

        job?.cancel()
        job = scope.launch {
            try {
                val apk = updater.download(info) { percent ->
                    notifyProgress(info.versionName, percent)
                    broadcast(ACTION_PROGRESS) {
                        putExtra(EXTRA_PERCENT, percent)
                        putExtra(EXTRA_VERSION_NAME, info.versionName)
                    }
                }
                broadcast(ACTION_READY) {
                    putExtra(EXTRA_APK_PATH, apk.absolutePath)
                    putExtra(EXTRA_VERSION_NAME, info.versionName)
                }
            } catch (t: Throwable) {
                updater.recordFailure(info.versionName, t)
                broadcast(ACTION_FAILED) {
                    putExtra(EXTRA_MESSAGE, t.message ?: t.javaClass.simpleName)
                    putExtra(EXTRA_VERSION_NAME, info.versionName)
                }
            } finally {
                ServiceCompat.stopForeground(this@UpdateDownloadService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        job?.cancel()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- helpers

    private fun notifyProgress(versionName: String, percent: Int) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(
            NOTIFY_ID,
            NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(getString(R.string.update_notify_title, versionName))
                .setContentText(getString(R.string.update_notify_progress, percent))
                .setProgress(100, percent, false)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build(),
        )
    }

    private fun startForegroundCompat(notification: android.app.Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIFY_ID,
                notification,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                } else {
                    0
                },
            )
        } else {
            startForeground(NOTIFY_ID, notification)
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.update_notify_channel),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply { setShowBadge(false) },
            )
        }
    }

    private fun broadcast(action: String, fill: Intent.() -> Unit) {
        val intent = Intent(action).setPackage(packageName).apply(fill)
        sendBroadcast(intent)
    }

    private fun readInfo(intent: Intent): UpdateInfo? {
        val url = intent.getStringExtra(EXTRA_APK_URL) ?: return null
        return UpdateInfo(
            versionCode = intent.getIntExtra(EXTRA_VERSION_CODE, 0),
            versionName = intent.getStringExtra(EXTRA_VERSION_NAME) ?: "unknown",
            notes = intent.getStringExtra(EXTRA_NOTES) ?: "",
            apkUrl = url,
            sizeBytes = intent.getLongExtra(EXTRA_SIZE, 0L),
            sha256 = intent.getStringExtra(EXTRA_SHA) ?: "",
            critical = intent.getBooleanExtra(EXTRA_CRITICAL, false),
            mirrors = intent.getStringArrayListExtra(EXTRA_MIRRORS)?.toList() ?: emptyList(),
        )
    }

    companion object {
        const val ACTION_PROGRESS = "com.yunlu.kongjian.update.PROGRESS"
        const val ACTION_READY = "com.yunlu.kongjian.update.READY"
        const val ACTION_FAILED = "com.yunlu.kongjian.update.FAILED"

        const val EXTRA_VERSION_CODE = "version_code"
        const val EXTRA_VERSION_NAME = "version_name"
        const val EXTRA_NOTES = "notes"
        const val EXTRA_APK_URL = "apk_url"
        const val EXTRA_SIZE = "size"
        const val EXTRA_SHA = "sha"
        const val EXTRA_CRITICAL = "critical"
        const val EXTRA_MIRRORS = "mirrors"
        const val EXTRA_PERCENT = "percent"
        const val EXTRA_APK_PATH = "apk_path"
        const val EXTRA_MESSAGE = "message"

        private const val CHANNEL_ID = "update_download"
        private const val NOTIFY_ID = 2001

        /** Intent that starts the download for [info]. */
        fun startIntent(context: Context, info: UpdateInfo): Intent =
            Intent(context, UpdateDownloadService::class.java).apply {
                putExtra(EXTRA_VERSION_CODE, info.versionCode)
                putExtra(EXTRA_VERSION_NAME, info.versionName)
                putExtra(EXTRA_NOTES, info.notes)
                putExtra(EXTRA_APK_URL, info.apkUrl)
                putExtra(EXTRA_SIZE, info.sizeBytes)
                putExtra(EXTRA_SHA, info.sha256)
                putExtra(EXTRA_CRITICAL, info.critical)
                putStringArrayListExtra(EXTRA_MIRRORS, ArrayList(info.mirrors))
            }
    }
}
