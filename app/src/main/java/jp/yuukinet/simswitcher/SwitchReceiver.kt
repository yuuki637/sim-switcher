package jp.yuukinet.simswitcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * ウィジェット等から呼ばれるレシーバー。
 * v1.5からは、どの入り口からでも切り替えは行わず、選んだ設定ページを開くだけ。
 * 旧バージョンの切替用アクションが残っていても、開くだけに読み替える。
 */
class SwitchReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_OPEN_SETTINGS,
            ACTION_SWITCH_TO,
            ACTION_SWITCH_NEXT -> SimSwitcher.openSimSettings(context)
        }
        Refresh.refreshAll(context)
    }

    companion object {
        const val ACTION_SWITCH_TO = "jp.yuukinet.simswitcher.SWITCH_TO"
        const val ACTION_SWITCH_NEXT = "jp.yuukinet.simswitcher.SWITCH_NEXT"
        const val ACTION_OPEN_SETTINGS = "jp.yuukinet.simswitcher.OPEN_SETTINGS"
        const val EXTRA_SUB_ID = "sub_id"
    }
}
