package jp.yuukinet.simswitcher

import android.app.Activity
import android.os.Bundle

/**
 * 固定通知のタップ用：アプリ画面を表示せず、直接SIM画面を開く（または切替を実行する）
 * 透明な中継画面。開いたらすぐ終了する。
 */
class DirectActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        when (intent?.action) {
            ACTION_SWITCH_NEXT -> SimSwitcher.switchToNext(this)
            ACTION_OPEN_SIM_SETTINGS -> SimSwitcher.openSimSettings(this)
            else -> SimSwitcher.openSimSettings(this)
        }
        finish()
    }

    companion object {
        const val ACTION_OPEN_SIM_SETTINGS = "jp.yuukinet.simswitcher.DIRECT_OPEN_SIM"
        const val ACTION_SWITCH_NEXT = "jp.yuukinet.simswitcher.DIRECT_SWITCH_NEXT"
    }
}
