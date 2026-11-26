package jp.yuukinet.simswitcher

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat

/** 端末のSIM情報を読むための小さなヘルパー */
object SimInfo {

    fun hasPhonePermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED

    /** 有効なSIMの一覧（権限がない／取得できない場合は空） */
    fun activeSubscriptions(context: Context): List<SubscriptionInfo> {
        if (!hasPhonePermission(context)) return emptyList()
        return try {
            val sm = context.getSystemService(SubscriptionManager::class.java)
            sm?.activeSubscriptionInfoList ?: emptyList()
        } catch (e: SecurityException) {
            emptyList()
        }
    }

    /** 現在データ通信に使われている subscriptionId */
    fun defaultDataSubId(): Int = SubscriptionManager.getDefaultDataSubscriptionId()

    fun displayName(info: SubscriptionInfo): String {
        val name = info.displayName?.toString()?.trim().orEmpty()
        val carrier = info.carrierName?.toString()?.trim().orEmpty()
        val base = when {
            name.isNotEmpty() -> name
            carrier.isNotEmpty() -> carrier
            else -> "SIM ${info.simSlotIndex + 1}"
        }
        return base
    }

    fun slotLabel(info: SubscriptionInfo): String = "SIM ${info.simSlotIndex + 1}"
}
