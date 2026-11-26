package jp.yuukinet.simswitcher

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat

/** 固定通知：現在のデータSIMを表示し、ボタンで切り替えるためのフォアグラウンドサービス */
class NotifService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundWithNotification()
        return START_STICKY
    }

    private fun startForegroundWithNotification() {
        val notification = buildNotification(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    companion object {
        const val CHANNEL_ID = "sim_switcher"
        const val NOTIF_ID = 42

        fun createChannel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID, "データSIM切替", NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "現在のデータSIMと切替ボタン"
                    setShowBadge(false)
                }
                manager.createNotificationChannel(channel)
            }
        }

        fun buildNotification(context: Context): Notification {
            createChannel(context)
            val subs = SimInfo.activeSubscriptions(context)
            val currentId = SimInfo.defaultDataSubId()
            val current = subs.firstOrNull { it.subscriptionId == currentId }
            val title = "データSIM: " + (current?.let { SimInfo.displayName(it) } ?: "不明")

            // 通知タップ時はアプリ画面を経由せず、直接SIM画面を開く
            val openApp = PendingIntent.getActivity(
                context, 0,
                Intent(context, DirectActivity::class.java).apply {
                    action = DirectActivity.ACTION_OPEN_SIM_SETTINGS
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_sim)
                .setContentTitle(title)
                .setContentText("タップでSIM画面を直接開く／ボタンで切替")
                .setContentIntent(openApp)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)

            subs.take(3).forEachIndexed { i, sub ->
                val mark = if (sub.subscriptionId == currentId) "●" else ""
                val intent = Intent(context, SwitchReceiver::class.java).apply {
                    action = SwitchReceiver.ACTION_SWITCH_TO
                    putExtra(SwitchReceiver.EXTRA_SUB_ID, sub.subscriptionId)
                }
                val pending = PendingIntent.getBroadcast(
                    context, 200 + i, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                builder.addAction(0, "$mark${SimInfo.slotLabel(sub)} ${SimInfo.displayName(sub)}", pending)
            }
            return builder.build()
        }

        fun updateNotification(context: Context) {
            // サービスが動いている時だけ更新（動いていなければ何もしない）
            val prefs = context.getSharedPreferences("prefs", Context.MODE_PRIVATE)
            if (!prefs.getBoolean("notif_enabled", false)) return
            val manager = context.getSystemService(NotificationManager::class.java)
            try {
                manager.notify(NOTIF_ID, buildNotification(context))
            } catch (e: Throwable) { /* ignore */ }
        }

        fun start(context: Context) {
            val intent = Intent(context, NotifService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, NotifService::class.java))
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.cancel(NOTIF_ID)
        }
    }
}
