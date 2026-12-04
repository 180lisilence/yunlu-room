package com.yunlu.kongjian.feature.quicktile

import android.content.Intent
import android.service.quicksettings.TileService
import com.yunlu.kongjian.MainActivity
import com.yunlu.kongjian.EXTRA_TARGET_ROUTE

/**
 * Quick Settings 磁贴（编号 14）。点击后把应用拉到前台并直达清理页，
 * 不做常驻服务：磁贴只在下拉面板被使用时才由系统唤起。
 */
class CleanerTileService : TileService() {

    companion object {
        const val ROUTE_CLEAN = "clean"
    }

    override fun onTileAdded() = Unit

    override fun onTileRemoved() = Unit

    override fun onStartListening() {
        val tile = qsTile ?: return
        tile.state = android.service.quicksettings.Tile.STATE_ACTIVE
        tile.updateTile()
    }

    override fun onClick() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(EXTRA_TARGET_ROUTE, ROUTE_CLEAN)
        }
        // 系统约定：从 QS 点击启动界面用 startActivityAndCollapse。
        runCatching { startActivityAndCollapse(intent) }
            .onFailure { startActivity(intent) }
    }
}
