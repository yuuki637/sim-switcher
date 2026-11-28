package jp.yuukinet.simswitcher

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.ActivityCompat
import rikka.shizuku.Shizuku

class MainActivity : Activity() {

    private lateinit var statusText: TextView
    private lateinit var simContainer: LinearLayout
    private lateinit var shizukuText: TextView
    private lateinit var a11yText: TextView

    private val shizukuListener = Shizuku.OnRequestPermissionResultListener { _, grantResult ->
        if (grantResult == PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Shizukuが許可されました。即時切替が使えます", Toast.LENGTH_SHORT).show()
        }
        refreshUi()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        statusText = findViewById(R.id.status_text)
        simContainer = findViewById(R.id.sim_container)
        shizukuText = findViewById(R.id.shizuku_text)
        a11yText = findViewById(R.id.a11y_text)

        findViewById<Button>(R.id.btn_a11y).setOnClickListener {
            SimAccessibilityService.openAccessibilitySettings(this)
        }
        val autoOpSwitch = findViewById<Switch>(R.id.switch_auto_op)
        val prefs0 = getSharedPreferences("prefs", MODE_PRIVATE)
        autoOpSwitch.isChecked = prefs0.getBoolean("auto_op_enabled", true)
        autoOpSwitch.setOnCheckedChangeListener { _, checked ->
            prefs0.edit().putBoolean("auto_op_enabled", checked).apply()
        }

        // 切替時に開く画面の選択（機種ごとに正解が違うため）
        val destGroup = findViewById<RadioGroup>(R.id.dest_group)
        val destRadioIds = mapOf(
            SimSwitcher.Destination.AUTO to R.id.dest_auto,
            SimSwitcher.Destination.SIM_LIST to R.id.dest_sim_list,
            SimSwitcher.Destination.MOBILE_DATA to R.id.dest_mobile_data,
            SimSwitcher.Destination.NETWORK to R.id.dest_network,
            SimSwitcher.Destination.DATA_USAGE to R.id.dest_data_usage
        )
        destGroup.check(destRadioIds[SimSwitcher.destination(this)] ?: R.id.dest_auto)
        destGroup.setOnCheckedChangeListener { _, checkedId ->
            val dest = destRadioIds.entries.firstOrNull { it.value == checkedId }?.key
                ?: SimSwitcher.Destination.AUTO
            SimSwitcher.setDestination(this, dest)
            Toast.makeText(this, "開く画面を変更しました。「選んだ画面を開く」で確認できます", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.btn_permission).setOnClickListener {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.POST_NOTIFICATIONS),
                1
            )
        }
        findViewById<Button>(R.id.btn_shizuku).setOnClickListener {
            try {
                if (!SimSwitcher.shizukuAvailable()) {
                    Toast.makeText(this, "Shizukuが起動していません。Shizukuアプリから起動してください", Toast.LENGTH_LONG).show()
                } else if (!SimSwitcher.shizukuGranted()) {
                    Shizuku.requestPermission(10)
                } else {
                    Toast.makeText(this, "Shizukuは既に許可されています", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Throwable) {
                Toast.makeText(this, "Shizukuが見つかりません（未インストール？）", Toast.LENGTH_LONG).show()
            }
            refreshUi()
        }
        findViewById<Button>(R.id.btn_open_settings).setOnClickListener {
            SimSwitcher.openSimSettings(this)
        }
        findViewById<Button>(R.id.btn_notif_perm).setOnClickListener {
            // Android 14以降のフォアグラウンドサービス制限回避のため、通知設定へ案内
            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            try { startActivity(intent) } catch (e: Throwable) {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            }
        }

        val notifSwitch = findViewById<Switch>(R.id.switch_notif)
        val prefs = getSharedPreferences("prefs", MODE_PRIVATE)
        notifSwitch.isChecked = prefs.getBoolean("notif_enabled", false)
        notifSwitch.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean("notif_enabled", checked).apply()
            if (checked) NotifService.start(this) else NotifService.stop(this)
        }

        try { Shizuku.addRequestPermissionResultListener(shizukuListener) } catch (e: Throwable) { /* Shizukuなし */ }
        refreshUi()
    }

    override fun onResume() {
        super.onResume()
        refreshUi()
    }

    override fun onDestroy() {
        try { Shizuku.removeRequestPermissionResultListener(shizukuListener) } catch (e: Throwable) { /* ignore */ }
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshUi()
        Refresh.refreshAll(this)
    }

    private fun refreshUi() {
        val subs = SimInfo.activeSubscriptions(this)
        val currentId = SimInfo.defaultDataSubId()
        val current = subs.firstOrNull { it.subscriptionId == currentId }

        statusText.text = when {
            !SimInfo.hasPhonePermission(this) -> "状態: 電話の権限が必要です（下のボタンから許可）"
            subs.isEmpty() -> "状態: 有効なSIMが見つかりません"
            current != null -> "現在のデータSIM: ${SimInfo.displayName(current)}（${SimInfo.slotLabel(current)}）"
            else -> "現在のデータSIM: 不明"
        }

        a11yText.text = if (SimAccessibilityService.isEnabled(this)) {
            "アクセシビリティ: 有効 → SIM画面の「モバイルデータ」スイッチを自動操作できます"
        } else {
            "アクセシビリティ: 未設定 → 有効にすると、SIM画面のスイッチ操作をアプリが代行します"
        }

        shizukuText.text = when {
            SimSwitcher.shizukuGranted() -> "Shizuku: 許可済み → 1タップで即時切替できます"
            SimSwitcher.shizukuAvailable() -> "Shizuku: 起動中（未許可）→ 下のボタンで許可すると即時切替が使えます"
            else -> "Shizuku: 未起動／未導入 → 切替ボタンはSIM設定画面を開きます"
        }

        simContainer.removeAllViews()
        if (SimInfo.hasPhonePermission(this)) {
            for (sub in subs) {
                val isCurrent = sub.subscriptionId == currentId
                val btn = Button(this).apply {
                    text = (if (isCurrent) "● 使用中: " else "切り替える: ") +
                        "${SimInfo.slotLabel(sub)} ${SimInfo.displayName(sub)}"
                    isEnabled = !isCurrent
                    setOnClickListener {
                        val result = SimSwitcher.switchTo(this@MainActivity, sub.subscriptionId)
                        when (result) {
                            SimSwitcher.Result.SWITCHED ->
                                Toast.makeText(this@MainActivity, "切り替えました", Toast.LENGTH_SHORT).show()
                            SimSwitcher.Result.AUTO ->
                                Toast.makeText(this@MainActivity, "自動操作で切り替えます", Toast.LENGTH_SHORT).show()
                            SimSwitcher.Result.OPENED_SETTINGS ->
                                Toast.makeText(this@MainActivity, "設定画面でデータSIMを選んでください", Toast.LENGTH_LONG).show()
                            else ->
                                Toast.makeText(this@MainActivity, "切り替えできませんでした", Toast.LENGTH_SHORT).show()
                        }
                        refreshUi()
                    }
                }
                simContainer.addView(btn)
            }
        }
        if (subs.isEmpty() && SimInfo.hasPhonePermission(this)) {
            val tv = TextView(this).apply {
                text = "SIMが認識されていません"
                gravity = Gravity.CENTER
            }
            simContainer.addView(tv)
        }
    }
}
