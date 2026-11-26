package jp.yuukinet.simswitcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast

/** ウィジェット／通知のボタンから呼ばれる切替用レシーバー */
class SwitchReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_SWITCH_TO -> {
                val subId = intent.getIntExtra(EXTRA_SUB_ID, -1)
                if (subId >= 0) {
                    val result = SimSwitcher.switchTo(context, subId)
                    if (result == SimSwitcher.Result.SWITCHED) {
                        Toast.makeText(context, "データSIMを切り替えました", Toast.LENGTH_SHORT).show()
                    } else if (result == SimSwitcher.Result.AUTO) {
                        Toast.makeText(context, "自動操作で切り替えます", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            ACTION_SWITCH_NEXT -> {
                val result = SimSwitcher.switchToNext(context)
                if (result == SimSwitcher.Result.SWITCHED) {
                    Toast.makeText(context, "データSIMを切り替えました", Toast.LENGTH_SHORT).show()
                } else if (result == SimSwitcher.Result.AUTO) {
                    Toast.makeText(context, "自動操作で切り替えます", Toast.LENGTH_SHORT).show()
                }
            }
            ACTION_OPEN_SETTINGS -> SimSwitcher.openSimSettings(context)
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
