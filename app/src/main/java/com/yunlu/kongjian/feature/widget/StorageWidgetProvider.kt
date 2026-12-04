package com.yunlu.kongjian.feature.widget

import android.app.PendingIntent
import android.app.usage.StorageStatsManager
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.storage.StorageManager
import android.widget.RemoteViews
import com.yunlu.kongjian.MainActivity
import com.yunlu.kongjian.R
import com.yunlu.kongjian.core.util.formatFileSize
import java.util.concurrent.Executors

/**
 * 桌面部件（编号 14）：展示本机已用 / 总存储概览，点击进入应用主页。
 *
 * 不做常驻服务：部件只在系统调度的 onUpdate 回调里读一次本地存储统计；
 * 读取在后台线程完成，再把结果回写 RemoteViews。
 */
class StorageWidgetProvider : AppWidgetProvider() {

    companion object {
        /** 手动刷新广播，供部件自身按钮使用。 */
        const val ACTION_REFRESH = "com.yunlu.kongjian.widget.REFRESH"

        /** 后台单线程执行器：避免每次 onUpdate 都新建线程。 */
        private val executor = Executors.newSingleThreadExecutor()
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        appWidgetIds.forEach { widgetId ->
            renderLoading(context, appWidgetManager, widgetId)
            refreshStorage(context, appWidgetManager, widgetId)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, StorageWidgetProvider::class.java))
            ids.forEach { refreshStorage(context, manager, it) }
        }
    }

    private fun renderLoading(context: Context, manager: AppWidgetManager, widgetId: Int) {
        val views = RemoteViews(context.packageName, R.layout.widget_storage)
        views.setTextViewText(R.id.widget_used, context.getString(R.string.widget_loading))
        views.setTextViewText(R.id.widget_free, "")
        manager.updateAppWidget(widgetId, views)
        attachPendingIntents(context, views)
    }

    private fun refreshStorage(
        context: Context,
        manager: AppWidgetManager,
        widgetId: Int,
    ) {
        executor.execute {
            val stats = runCatching { readDeviceStorage(context) }.getOrNull()
            val views = RemoteViews(context.packageName, R.layout.widget_storage)
            attachPendingIntents(context, views)
            if (stats == null) {
                views.setTextViewText(R.id.widget_used, context.getString(R.string.widget_unavailable))
                views.setTextViewText(R.id.widget_free, "")
            } else {
                val used = (stats.first - stats.second).coerceAtLeast(0L)
                views.setTextViewText(
                    R.id.widget_used,
                    context.getString(
                        R.string.widget_used_format,
                        formatFileSize(context, used),
                        formatFileSize(context, stats.first),
                    ),
                )
                views.setTextViewText(
                    R.id.widget_free,
                    context.getString(R.string.widget_free_format, formatFileSize(context, stats.second)),
                )
            }
            manager.updateAppWidget(widgetId, views)
        }
    }

    private fun attachPendingIntents(context: Context, views: RemoteViews) {
        val openIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        views.setOnClickPendingIntent(
            R.id.widget_root,
            PendingIntent.getActivity(
                context,
                0,
                openIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
        val refreshIntent = Intent(context, StorageWidgetProvider::class.java).apply {
            action = ACTION_REFRESH
        }
        views.setOnClickPendingIntent(
            R.id.widget_refresh,
            PendingIntent.getBroadcast(
                context,
                1,
                refreshIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
    }

    /** @return Pair(totalBytes, freeBytes), null when unreadable. */
    private fun readDeviceStorage(context: Context): Pair<Long, Long>? {
        val ssm = context.getSystemService(StorageStatsManager::class.java) ?: return null
        val storageManager = context.getSystemService(StorageManager::class.java) ?: return null
        val uuid = storageManager.getUuidForPath(context.filesDir)
        val total = runCatching { ssm.getTotalBytes(uuid) }.getOrNull() ?: return null
        val free = runCatching { ssm.getFreeBytes(uuid) }.getOrDefault(0L)
        return total to free
    }
}
