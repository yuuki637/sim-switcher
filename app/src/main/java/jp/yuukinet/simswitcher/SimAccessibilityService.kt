package jp.yuukinet.simswitcher

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * SIM設定画面を自動操作するアクセシビリティサービス。
 * 切替ボタンが押されたときに Switcher が「対象SIM」と期限を prefs に書き込み、
 * このサービスが画面の変化に合わせて次の順でタップする：
 *   stage 0: SIM一覧から対象SIMの行をタップ
 *   stage 1: 詳細画面の「モバイルデータ」スイッチがOFFならタップ
 *   stage 2: 確認ダイアログが出たら「切り替え」をタップ
 */
class SimAccessibilityService : AccessibilityService() {

    private var lastActionAt: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Log.i(TAG, "accessibility service connected")
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val targetName = prefs.getString(KEY_NAME, null) ?: return
        val deadline = prefs.getLong(KEY_DEADLINE, 0L)
        if (System.currentTimeMillis() > deadline) {
            clearPending()
            return
        }
        // 連続イベントでの二重タップ防止
        val now = System.currentTimeMillis()
        if (now - lastActionAt < 900) return

        val root = rootInActiveWindow ?: return
        val stage = prefs.getInt(KEY_STAGE, 0)
        try {
            // 1) 確認ダイアログが出ていれば最優先で処理
            if (stage >= 2 && handleConfirmDialog(root, prefs)) return

            // 2) 「優先 SIM」カード方式（モバイルデータ画面／SIM画面の下部）
            //    対象SIMのカードをタップすれば切り替わる
            if (handlePreferredCard(root, targetName, prefs)) return

            // 3) SIM詳細画面の「モバイルデータ」スイッチ方式
            if (stage >= 1 && handleMobileDataSwitch(root, prefs)) return
            if (stage >= 2) {
                val sw = findMobileDataSwitch(root)
                if (sw != null && sw.isChecked) {
                    finishOk(prefs)
                    return
                }
            }

            // 4) 「ネットワークとインターネット」画面にいる場合は、選ばれた開き先に
            //    合わせて行をタップして目的の画面へ進む
            //    - モバイルデータ画面（自動含む）: 「モバイルデータ」の行
            //    - SIM画面: 「SIM」または「SIMとモバイルネットワーク」の行
            if (stage == 0) {
                val navTargets = when (SimSwitcher.destination(this)) {
                    SimSwitcher.Destination.AUTO,
                    SimSwitcher.Destination.MOBILE_DATA -> listOf("モバイルデータ")
                    SimSwitcher.Destination.SIM_LIST ->
                        listOf("SIM", "SIMとモバイルネットワーク", "SIM カード")
                    else -> emptyList()
                }
                val navs = prefs.getInt(KEY_NAVS, 0)
                if (navs < 2 && navTargets.isNotEmpty()) {
                    for (label in navTargets) {
                        val row = findExactTextNode(root, label)
                        // スイッチ付きの行（データ使用量画面など）は遷移先ではないので除外
                        if (row != null && !rowHasSwitch(row) && clickNodeOrParent(row)) {
                            lastActionAt = now
                            prefs.edit().putInt(KEY_NAVS, navs + 1).apply()
                            return
                        }
                    }
                }
            }

            // 5) SIM一覧で対象SIMをタップ（詳細画面へ進む方式）
            if (stage == 0) {
                if (handleMobileDataSwitch(root, prefs)) return
                val node = findNodeByText(root, targetName)
                if (node != null && clickNodeOrParent(node)) {
                    lastActionAt = now
                    prefs.edit().putInt(KEY_STAGE, 1).apply()
                    return
                }
                // 6) 対象が見当たらない場合は下へスクロールして探す（最大4回）
                val scrolls = prefs.getInt(KEY_SCROLLS, 0)
                if (scrolls < 4) {
                    val scrollable = findScrollable(root)
                    if (scrollable != null &&
                        scrollable.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                    ) {
                        lastActionAt = now
                        prefs.edit().putInt(KEY_SCROLLS, scrolls + 1).apply()
                    }
                }
            }
        } catch (e: Throwable) {
            Log.w(TAG, "auto op failed: $e")
        }
    }

    /**
     * 「モバイルデータ用の優先 SIM」などのカード一覧で、対象SIMのカードをタップする。
     * 画面内に「優先」を含む見出しがある場合だけを対象にする（誤タップ防止）。
     * 既に選択済みなら完了扱い。
     */
    private fun handlePreferredCard(
        root: AccessibilityNodeInfo,
        targetName: String,
        prefs: android.content.SharedPreferences
    ): Boolean {
        // 通話用などの優先SIMと誤認しないよう、データ用に限定した見出しで判定する
        val hasPreferredSection = listOf("モバイルデータ用の優先", "モバイルデータ用", "データ用 SIM", "Preferred SIM for mobile data")
            .any { findNodeByText(root, it) != null }
        if (!hasPreferredSection) return false
        val node = findNodeByText(root, targetName) ?: return false
        // カード内のラジオボタン等が選択済みか確認
        if (isCardSelected(node)) {
            finishOk(prefs)
            return true
        }
        if (clickNodeOrParent(node)) {
            lastActionAt = System.currentTimeMillis()
            prefs.edit().putInt(KEY_STAGE, 2).apply()
            return true
        }
        return false
    }

    /** 対象テキストを含むカードが選択状態（ラジオON等）かどうか */
    private fun isCardSelected(textNode: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = textNode
        var depth = 0
        while (cur != null && depth < 6) {
            if (cur.isChecked || cur.isSelected) return true
            findCheckable(cur)?.let { if (it.isChecked) return true }
            cur = cur.parent
            depth++
        }
        return false
    }

    /** その行（祖先の範囲）にスイッチ等のCheckableが含まれているか */
    private fun rowHasSwitch(node: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = node
        var depth = 0
        while (cur != null && depth < 4) {
            if (findCheckable(cur) != null) return true
            cur = cur.parent
            depth++
        }
        return false
    }

    /** テキストが完全一致するノードを探す（部分一致で誤爆しないため） */
    private fun findExactTextNode(node: AccessibilityNodeInfo, text: String): AccessibilityNodeInfo? {
        if (node.text?.toString()?.trim() == text) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            findExactTextNode(child, text)?.let { return it }
        }
        return null
    }

    private fun findScrollable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isScrollable) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            findScrollable(child)?.let { return it }
        }
        return null
    }

    /** 「モバイルデータ」スイッチを見つけ、OFFならタップする。処理したら true */
    private fun handleMobileDataSwitch(root: AccessibilityNodeInfo, prefs: android.content.SharedPreferences): Boolean {
        val sw = findMobileDataSwitch(root) ?: return false
        if (sw.isChecked) {
            // 既にON = このSIMがデータSIM
            val stage = prefs.getInt(KEY_STAGE, 0)
            if (stage >= 1) finishOk(prefs)
            return true
        }
        if (clickNodeOrParent(sw)) {
            lastActionAt = System.currentTimeMillis()
            prefs.edit().putInt(KEY_STAGE, 2).apply()
            return true
        }
        return false
    }

    /** 確認ダイアログの「切り替え」系ボタンをタップする */
    private fun handleConfirmDialog(root: AccessibilityNodeInfo, prefs: android.content.SharedPreferences): Boolean {
        val labels = listOf("切り替える", "切り替え", "Switch", "SWITCH", "OK")
        for (label in labels) {
            val nodes = root.findAccessibilityNodeInfosByText(label) ?: continue
            for (node in nodes) {
                // ボタンらしいものだけ（タイトル文は除外）
                if (node.className?.toString()?.contains("Button") == true || node.isClickable) {
                    if (clickNodeOrParent(node)) {
                        lastActionAt = System.currentTimeMillis()
                        finishOk(prefs)
                        return true
                    }
                }
            }
        }
        return false
    }

    private fun finishOk(prefs: android.content.SharedPreferences) {
        clearPending()
        // 設定画面から戻る
        performGlobalAction(GLOBAL_ACTION_BACK)
        Refresh.refreshAll(this)
    }

    private fun clearPending() {
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove(KEY_NAME).remove(KEY_STAGE).remove(KEY_DEADLINE).remove(KEY_SCROLLS).remove(KEY_NAVS).apply()
    }

    /** 「モバイルデータ」という文字の行にあるスイッチ（Checkable）を探す */
    private fun findMobileDataSwitch(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val keywords = listOf("モバイルデータ", "Mobile data", "モバイルデータを使用")
        for (kw in keywords) {
            val nodes = root.findAccessibilityNodeInfosByText(kw) ?: continue
            for (node in nodes) {
                // そのノード自身〜祖先の行の中から Checkable を探す
                var cur: AccessibilityNodeInfo? = node
                var depth = 0
                while (cur != null && depth < 5) {
                    findCheckable(cur)?.let { return it }
                    cur = cur.parent
                    depth++
                }
            }
        }
        return null
    }

    private fun findCheckable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isCheckable) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            findCheckable(child)?.let { return it }
        }
        return null
    }

    private fun findNodeByText(root: AccessibilityNodeInfo, text: String): AccessibilityNodeInfo? {
        val nodes = root.findAccessibilityNodeInfosByText(text) ?: return null
        return nodes.firstOrNull()
    }

    private fun clickNodeOrParent(node: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = node
        var depth = 0
        while (cur != null && depth < 6) {
            if (cur.isClickable) {
                return cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            cur = cur.parent
            depth++
        }
        // クリック可能な祖先がない場合はノード自体に直接送る
        return try {
            node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        } catch (e: Throwable) {
            false
        }
    }

    companion object {
        private const val TAG = "SimA11y"
        const val PREFS = "auto_op"
        const val KEY_NAME = "target_name"
        const val KEY_STAGE = "stage"
        const val KEY_DEADLINE = "deadline"
        const val KEY_SCROLLS = "scrolls"
        const val KEY_NAVS = "navs"

        @Volatile
        var instance: SimAccessibilityService? = null
            private set

        fun isEnabled(context: Context): Boolean {
            if (instance != null) return true
            return try {
                val enabled = Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                ) ?: return false
                val component = "${context.packageName}/${SimAccessibilityService::class.java.name}"
                enabled.split(':').any { it.equals(component, ignoreCase = true) }
            } catch (e: Throwable) {
                false
            }
        }

        /** 自動操作の予約を書く（対象SIM名） */
        fun requestAutoSwitch(context: Context, targetName: String) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_NAME, targetName)
                .putInt(KEY_STAGE, 0)
                .putInt(KEY_SCROLLS, 0)
                .putInt(KEY_NAVS, 0)
                .putLong(KEY_DEADLINE, System.currentTimeMillis() + 45_000)
                .apply()
        }

        fun openAccessibilitySettings(context: Context) {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(intent)
            } catch (e: Throwable) { /* ignore */ }
        }
    }
}
