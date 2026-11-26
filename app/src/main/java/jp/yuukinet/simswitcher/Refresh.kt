package jp.yuukinet.simswitcher

import android.content.Context
import android.service.quicksettings.TileService

/** タイル／ウィジェット／通知の表示をまとめて更新する */
object Refresh {
    fun refreshAll(context: Context) {
        try {
            TileService.requestListeningState(
                context,
                android.content.ComponentName(context, DataSimTileService::class.java)
            )
        } catch (e: Throwable) { /* ignore */ }
        SimWidgetProvider.updateAllWidgets(context)
        NotifService.updateNotification(context)
    }
}
