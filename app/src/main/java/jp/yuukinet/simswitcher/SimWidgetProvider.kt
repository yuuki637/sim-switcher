package jp.yuukinet.simswitcher

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

/** ホーム画面ウィジェット：現在のデータSIM表示＋SIM1／SIM2ボタン */
class SimWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        for (id in ids) manager.updateAppWidget(id, buildViews(context))
    }

    companion object {
        fun updateAllWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, SimWidgetProvider::class.java))
            for (id in ids) manager.updateAppWidget(id, buildViews(context))
        }

        private fun switchIntent(context: Context, subId: Int, requestCode: Int): PendingIntent {
            val intent = Intent(context, SwitchReceiver::class.java).apply {
                action = SwitchReceiver.ACTION_SWITCH_TO
                putExtra(SwitchReceiver.EXTRA_SUB_ID, subId)
            }
            return PendingIntent.getBroadcast(
                context, requestCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        fun buildViews(context: Context): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_sim)
            val subs = SimInfo.activeSubscriptions(context)
            val currentId = SimInfo.defaultDataSubId()
            val current = subs.firstOrNull { it.subscriptionId == currentId }

            views.setTextViewText(
                R.id.widget_current,
                when {
                    !SimInfo.hasPhonePermission(context) -> "アプリを開いて権限を許可してください"
                    current != null -> "データ通信中: ${SimInfo.displayName(current)}"
                    else -> "データ通信中: 不明"
                }
            )
            // ボタンは最大3SIM分まで表示（通常は2つ）
            val buttonIds = listOf(R.id.widget_btn1, R.id.widget_btn2, R.id.widget_btn3)
            for ((i, btnId) in buttonIds.withIndex()) {
                val sub = subs.getOrNull(i)
                if (sub == null) {
                    views.setTextViewText(btnId, "―")
                    views.setOnClickPendingIntent(btnId, null)
                } else {
                    val mark = if (sub.subscriptionId == currentId) "● " else ""
                    views.setTextViewText(btnId, "$mark${SimInfo.slotLabel(sub)}: ${SimInfo.displayName(sub)}")
                    views.setOnClickPendingIntent(btnId, switchIntent(context, sub.subscriptionId, 100 + i))
                }
            }
            return views
        }
    }
}
