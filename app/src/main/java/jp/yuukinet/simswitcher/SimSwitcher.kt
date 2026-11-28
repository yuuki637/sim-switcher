package jp.yuukinet.simswitcher

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.provider.Settings
import android.telephony.SubscriptionManager
import android.util.Log
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper

/**
 * データSIM切替の本体。両方対応：
 *  1. Shizukuが許可されていれば、ISub.setDefaultDataSubId を直接呼んで即時切替
 *  2. ダメな場合は通常アプリの権限でリフレクションを試行
 *  3. それもダメなら SIM設定画面を開く（最後の選択だけ手動）
 */
object SimSwitcher {

    private const val TAG = "SimSwitcher"

    enum class Result { SWITCHED, AUTO, OPENED_SETTINGS, FAILED }

    /** 切替時に開く設定画面。機種ごとに正解が違うため、アプリ内で選べるようにする。 */
    enum class Destination(val key: String) {
        AUTO("auto"),           // 従来どおり自動で候補を試す
        SIM_LIST("sim_list"),   // SIM画面（Pixel向け）
        MOBILE_DATA("mobile_data"), // モバイルデータ画面（Motorola向け）
        NETWORK("network"),     // ネットワークとインターネットで止める（それ以上進まない）
        DATA_USAGE("data_usage");   // データ使用量画面

        companion object {
            fun fromKey(key: String?): Destination =
                values().firstOrNull { it.key == key } ?: AUTO
        }
    }

    private const val PREFS = "prefs"
    private const val KEY_DESTINATION = "settings_destination"

    fun destination(context: Context): Destination {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return Destination.fromKey(prefs.getString(KEY_DESTINATION, Destination.AUTO.key))
    }

    fun setDestination(context: Context, dest: Destination) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_DESTINATION, dest.key).apply()
    }

    fun shizukuAvailable(): Boolean = try {
        Shizuku.pingBinder()
    } catch (e: Throwable) {
        false
    }

    fun shizukuGranted(): Boolean = try {
        shizukuAvailable() && Shizuku.checkSelfPermission() == android.content.pm.PackageManager.PERMISSION_GRANTED
    } catch (e: Throwable) {
        false
    }

    /** 指定した subscriptionId へ切り替える。失敗時は設定画面を開く。 */
    fun switchTo(context: Context, subId: Int): Result {
        if (subId == SubscriptionManager.getDefaultDataSubscriptionId()) {
            return Result.SWITCHED // 既にそのSIM
        }
        if (tryShizukuSwitch(subId)) {
            afterSwitch(context)
            return Result.SWITCHED
        }
        if (tryDirectSwitch(context, subId)) {
            afterSwitch(context)
            return Result.SWITCHED
        }
        if (tryAccessibilitySwitch(context, subId)) {
            return Result.AUTO
        }
        openSimSettings(context)
        return Result.OPENED_SETTINGS
    }

    /**
     * アクセシビリティ自動操作：対象SIMを予約してSIM画面を開き、
     * SimAccessibilityService に「モバイルデータ」スイッチ等のタップを任せる。
     */
    private fun tryAccessibilitySwitch(context: Context, subId: Int): Boolean {
        // 「ネットワークで止める」が選ばれている場合は自動で先へ進まない（手動で選んでもらう）
        if (destination(context) == Destination.NETWORK) return false
        val prefs = context.getSharedPreferences("prefs", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("auto_op_enabled", true)) return false
        if (!SimAccessibilityService.isEnabled(context)) return false
        val target = SimInfo.activeSubscriptions(context)
            .firstOrNull { it.subscriptionId == subId } ?: return false
        SimAccessibilityService.requestAutoSwitch(context, SimInfo.displayName(target))
        openSimSettings(context)
        return true
    }

    /** 次のSIMへ順送り（タイル用） */
    fun switchToNext(context: Context): Result {
        val subs = SimInfo.activeSubscriptions(context)
        if (subs.size < 2) {
            openSimSettings(context)
            return Result.OPENED_SETTINGS
        }
        val current = SimInfo.defaultDataSubId()
        val idx = subs.indexOfFirst { it.subscriptionId == current }
        val next = subs[(idx + 1 + subs.size) % subs.size]
        return switchTo(context, next.subscriptionId)
    }

    private fun afterSwitch(context: Context) {
        // 切替先SIMのモバイルデータを有効化（Shizuku経由・ベストエフォート）
        tryEnableDataOnDefault()
        Refresh.refreshAll(context)
    }

    private fun tryEnableDataOnDefault() {
        if (!shizukuGranted()) return
        try {
            val subId = SubscriptionManager.getDefaultDataSubscriptionId()
            val binder: IBinder = ShizukuBinderWrapper(SystemServiceHelper.getSystemService("phone"))
            val stub = Class.forName("com.android.internal.telephony.ITelephony\$Stub")
            val asInterface = stub.getMethod("asInterface", IBinder::class.java)
            val iTel = asInterface.invoke(null, binder) ?: return
            // setDataEnabledForReason(subId, DATA_ENABLED_REASON_USER, true, "simswitcher") 等は
            // Androidのバージョンで引数が違うため、名前と引数数で探して呼ぶ
            val candidates = iTel.javaClass.methods.filter { it.name == "setDataEnabledForReason" }
            for (m in candidates) {
                try {
                    val args = arrayOfNulls<Any>(m.parameterTypes.size)
                    for (i in m.parameterTypes.indices) {
                        args[i] = when (m.parameterTypes[i]) {
                            Int::class.javaPrimitiveType -> if (i == 0) subId else 0
                            Boolean::class.javaPrimitiveType -> true
                            String::class.java -> "simswitcher"
                            else -> null
                        }
                    }
                    m.invoke(iTel, *args)
                    return
                } catch (e: Throwable) { /* 次の候補へ */ }
            }
        } catch (e: Throwable) {
            Log.d(TAG, "enableData skip: $e")
        }
    }

    /** Shizuku経由で ISub.setDefaultDataSubId を呼ぶ */
    private fun tryShizukuSwitch(subId: Int): Boolean {
        if (!shizukuGranted()) return false
        return try {
            val binder: IBinder = ShizukuBinderWrapper(SystemServiceHelper.getSystemService("isub"))
            val stub = Class.forName("com.android.internal.telephony.ISub\$Stub")
            val asInterface = stub.getMethod("asInterface", IBinder::class.java)
            val iSub = asInterface.invoke(null, binder) ?: return false
            // Androidのバージョン差を吸収するため、名前でメソッドを探す
            val method = iSub.javaClass.methods.firstOrNull {
                it.name == "setDefaultDataSubId" && it.parameterTypes.size == 1
            } ?: iSub.javaClass.getMethod("setDefaultDataSubId", Int::class.javaPrimitiveType)
            method.invoke(iSub, subId)
            Log.i(TAG, "Shizuku switch ok -> $subId")
            true
        } catch (e: Throwable) {
            Log.w(TAG, "Shizuku switch failed: $e")
            false
        }
    }

    /** 通常権限でのリフレクション試行（システム権限がない端末では通常失敗する） */
    private fun tryDirectSwitch(context: Context, subId: Int): Boolean {
        return try {
            val sm = context.getSystemService(SubscriptionManager::class.java) ?: return false
            val m = sm.javaClass.getMethod("setDefaultDataSubscriptionId", Int::class.javaPrimitiveType)
            m.invoke(sm, subId)
            true
        } catch (e: Throwable) {
            Log.d(TAG, "direct switch failed (expected on stock devices): $e")
            false
        }
    }

    /**
     * 設定で選ばれた画面を開く（候補を順に試す）。
     * 機種ごとにSIM切替の画面が違うため、開き先はアプリ内で選択できる。
     * - SIM_LIST: Pixel向け。「SIM」一覧画面を直接開く
     * - MOBILE_DATA: Motorola向け。「モバイルデータ」画面（優先SIMカード）を開く。
     *   直接開けない場合は「ネットワークとインターネット」を開き、自動操作が
     *   「モバイルデータ」の行をタップして進む
     * - NETWORK: 「ネットワークとインターネット」画面で止める。それ以上は進まない
     * - DATA_USAGE: 「データ使用量」画面
     */
    fun openSimSettings(context: Context) {
        val mobileDataDirect = listOf(
            Intent().setComponent(
                ComponentName(
                    "com.android.settings",
                    "com.android.settings.Settings\$MobileDataSettingsActivity"
                )
            ),
            Intent("android.settings.MOBILE_DATA_SETTINGS")
        )
        val simList = listOf(
            Intent().setComponent(
                ComponentName(
                    "com.android.settings",
                    "com.android.settings.Settings\$MobileNetworkListActivity"
                )
            ),
            Intent("android.settings.SIM_SETTINGS"),
            Intent(Settings.ACTION_NETWORK_OPERATOR_SETTINGS)
        )
        val network = listOf(Intent(Settings.ACTION_WIRELESS_SETTINGS))
        val dataUsage = listOf(
            Intent(Settings.ACTION_DATA_USAGE_SETTINGS),
            Intent().setComponent(
                ComponentName(
                    "com.android.settings",
                    "com.android.settings.Settings\$DataUsageSummaryActivity"
                )
            )
        )
        val candidates = when (destination(context)) {
            Destination.AUTO -> mobileDataDirect + network + simList
            Destination.SIM_LIST -> simList + network
            Destination.MOBILE_DATA -> mobileDataDirect + network + simList
            Destination.NETWORK -> network
            Destination.DATA_USAGE -> dataUsage + network
        }
        for (intent in candidates) {
            try {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                return
            } catch (e: ActivityNotFoundException) {
                continue
            } catch (e: Throwable) {
                continue
            }
        }
    }
}
