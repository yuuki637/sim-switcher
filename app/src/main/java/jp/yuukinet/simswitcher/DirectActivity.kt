package jp.yuukinet.simswitcher

import android.app.Activity
import android.os.Bundle

/**
 * 固定通知のタップ用：アプリ画面を表示せず、選んだ設定ページを直接開く透明な中継画面。
 * 開いたらすぐ終了する。切り替えは行わない（手動）。
 */
class DirectActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SimSwitcher.openSimSettings(this)
        finish()
    }

    companion object {
        const val ACTION_OPEN_SIM_SETTINGS = "jp.yuukinet.simswitcher.DIRECT_OPEN_SIM"
        const val ACTION_SWITCH_NEXT = "jp.yuukinet.simswitcher.DIRECT_SWITCH_NEXT"
    }
}
