package jp.yuukinet.simswitcher

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** クイック設定タイル：現在のデータSIMを表示し、タップで選んだ設定ページを開く（切替は手動） */
class DataSimTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    override fun onTileAdded() {
        super.onTileAdded()
        updateTile()
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val subs = SimInfo.activeSubscriptions(this)
        val currentId = SimInfo.defaultDataSubId()
        val current = subs.firstOrNull { it.subscriptionId == currentId }
        tile.label = "データSIM"
        tile.state = Tile.STATE_ACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when {
                !SimInfo.hasPhonePermission(this) -> "権限が必要です"
                current != null -> SimInfo.displayName(current)
                subs.isNotEmpty() -> SimInfo.displayName(subs[0])
                else -> "SIMなし"
            }
        }
        tile.icon = Icon.createWithResource(this, R.drawable.ic_sim)
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        // タップでは切り替えず、選んだ設定ページを開くだけ（切替は手動）
        // 設定画面を開くには画面ロック解除が必要な場合があるため unlockAndRun を使う
        unlockAndRun {
            SimSwitcher.openSimSettings(this)
            Refresh.refreshAll(this)
        }
    }
}
