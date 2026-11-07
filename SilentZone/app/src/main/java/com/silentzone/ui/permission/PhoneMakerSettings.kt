package com.silentzone.ui.permission

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import java.util.Locale

/** Phone makers whose own battery managers stop background apps beyond what Android does. */
enum class PhoneMaker { COLOROS, XIAOMI, VIVO, HUAWEI, SAMSUNG }

/**
 * Per-maker guidance for letting Hush run in the background. No app can change these switches
 * itself, so Hush explains exactly which ones to turn on and opens the closest screen it can.
 */
object PhoneMakerSettings {

    data class Guide(val title: String, val body: String, val action: String)

    fun detect(manufacturer: String?, brand: String?): PhoneMaker? {
        val names = listOfNotNull(manufacturer, brand).map { it.lowercase(Locale.ROOT) }
        fun any(vararg keys: String) = names.any { name -> keys.any { name.contains(it) } }
        return when {
            any("realme", "oppo", "oneplus") -> PhoneMaker.COLOROS
            any("xiaomi", "redmi", "poco") -> PhoneMaker.XIAOMI
            any("vivo", "iqoo") -> PhoneMaker.VIVO
            any("huawei", "honor") -> PhoneMaker.HUAWEI
            any("samsung") -> PhoneMaker.SAMSUNG
            else -> null
        }
    }

    fun current(): PhoneMaker? = detect(Build.MANUFACTURER, Build.BRAND)

    /** The brand as people say it: "Realme", "OnePlus", "Redmi". */
    fun brandName(manufacturer: String?, brand: String?): String {
        val known = mapOf(
            "realme" to "Realme", "oppo" to "OPPO", "oneplus" to "OnePlus", "xiaomi" to "Xiaomi",
            "redmi" to "Redmi", "poco" to "POCO", "vivo" to "vivo", "iqoo" to "iQOO",
            "huawei" to "Huawei", "honor" to "HONOR", "samsung" to "Samsung"
        )
        for (name in listOfNotNull(brand, manufacturer)) {
            val key = name.lowercase(Locale.ROOT)
            known.entries.firstOrNull { key.contains(it.key) }?.let { return it.value }
        }
        return "your phone"
    }

    fun guide(maker: PhoneMaker, brand: String, stopped: Boolean): Guide {
        val title = if (stopped) "Your $brand stopped Hush" else "Let Hush run on your $brand"
        val why = if (stopped) {
            "While it was stopped, your places and trips couldn't react."
        } else {
            "$brand phones close apps in the background on their own, even after Android allows them."
        }
        return when (maker) {
            PhoneMaker.COLOROS -> Guide(title, "$why In App info, open Battery usage and turn on Allow background activity and Allow auto-launch. On older versions, auto-launch is under Settings → App management. $brand closes Hush when you change these, so open it again afterwards.", "Open App info")
            PhoneMaker.XIAOMI -> Guide(title, "$why In App info, turn on Autostart, then open Battery saver and choose No restrictions.", "Open App info")
            PhoneMaker.VIVO -> Guide(title, "$why Turn on Autostart for Hush, and in App info → Battery allow high background power use.", "Open settings")
            PhoneMaker.HUAWEI -> Guide(title, "$why In App launch, set Hush to Manage manually and keep all three switches on.", "Open settings")
            PhoneMaker.SAMSUNG -> Guide(title, "$why In App info → Battery choose Unrestricted, and keep Hush out of Sleeping and Deep sleeping apps.", "Open App info")
        }
    }

    /** Opens the maker's auto-start screen where one is reachable, else Hush's App info. */
    fun open(context: Context, maker: PhoneMaker) {
        val candidates = when (maker) {
            PhoneMaker.VIVO -> listOf(
                ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
                ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager")
            )
            PhoneMaker.HUAWEI -> listOf(
                ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
                ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity")
            )
            // ColorOS, MIUI and One UI keep the switches on Hush's own App info page.
            else -> emptyList()
        }
        for (component in candidates) {
            try {
                context.startActivity(Intent().setComponent(component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (e: ActivityNotFoundException) {
                // Not on this build; try the next one.
            } catch (e: SecurityException) {
                // Present but not exported to other apps.
            }
        }
        PermissionHandler.openAppSettings(context)
    }
}
