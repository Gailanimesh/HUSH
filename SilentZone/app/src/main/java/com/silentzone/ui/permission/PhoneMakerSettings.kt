package com.silentzone.ui.permission

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import com.silentzone.location.StopCause
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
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

    /**
     * When the phone stopped Hush, as it reads after "closed": "at 9:38 PM", "yesterday at
     * 9:38 PM", "on 7 Dec at 9:38 PM". [clock] is the time already in the user's 12/24-hour style.
     */
    fun stopTime(stoppedAt: Long, now: Long, zone: ZoneId, clock: String, locale: Locale = Locale.getDefault()): String {
        val day = Instant.ofEpochMilli(stoppedAt).atZone(zone).toLocalDate()
        return when (ChronoUnit.DAYS.between(day, Instant.ofEpochMilli(now).atZone(zone).toLocalDate())) {
            0L -> "at $clock"
            1L -> "yesterday at $clock"
            else -> "on ${day.format(DateTimeFormatter.ofPattern("d MMM", locale))} at $clock"
        }
    }

    /**
     * The words for the phone-maker step. [stopped] when Hush found its tracker stopped; [stoppedWhen]
     * (from [stopTime]) and [cause] when Android recorded the moment and how.
     */
    fun guide(
        maker: PhoneMaker,
        brand: String,
        stopped: Boolean,
        stoppedWhen: String? = null,
        cause: StopCause? = null
    ): Guide {
        val whenSuffix = stoppedWhen?.let { " $it" } ?: ""
        val paused = "Your places and trips were paused until you opened Hush again."
        val (title, why) = when {
            !stopped -> "Let Hush run on your $brand" to
                "$brand phones close apps in the background on their own, even after Android allows them."
            // Android can't say whether this was the user's Force stop or the battery manager.
            cause == StopCause.FORCE_STOPPED -> "Hush was closed$whenSuffix" to
                "If you didn't close it yourself, your $brand's battery manager did. $paused"
            cause == StopCause.LOW_MEMORY -> "Your $brand closed Hush$whenSuffix" to
                "It was freeing memory for other apps. $paused"
            cause == StopCause.BATTERY_USE -> "Your $brand closed Hush$whenSuffix" to
                "It decided Hush was using too much battery in the background. $paused"
            stoppedWhen != null -> "Your $brand stopped Hush$whenSuffix" to paused
            else -> "Your $brand stopped Hush" to "While it was stopped, your places and trips couldn't react."
        }
        // Clearing recent apps on these phones force-stops everything that isn't locked there.
        val lock = "Lock Hush in recent apps: open recent apps, pull the Hush card down (or tap its menu) and tap Lock."
        val guide = when (maker) {
            PhoneMaker.COLOROS -> Guide(title, "$why\n\n1. In App info, open Battery usage and turn on Allow background activity and Allow auto-launch. On older versions, auto-launch is under Settings → App management.\n2. In Settings → Battery → More settings, set Optimised standby to Off, and under Optimise battery use set Hush to Don't optimise. Optimised standby closes background apps while the screen is off.\n3. $lock\n\n$brand closes Hush when you change these switches, so open it again afterwards.", "Open App info")
            PhoneMaker.XIAOMI -> Guide(title, "$why\n\n1. In App info, turn on Autostart, then open Battery saver and choose No restrictions.\n2. Lock Hush in recent apps: open recent apps, long-press the Hush card and tap the lock.", "Open App info")
            PhoneMaker.VIVO -> Guide(title, "$why\n\n1. Turn on Autostart for Hush, and in App info → Battery allow high background power use.\n2. Lock Hush in recent apps: open recent apps and pull the Hush card down.", "Open settings")
            PhoneMaker.HUAWEI -> Guide(title, "$why\n\n1. In App launch, set Hush to Manage manually and keep all three switches on.\n2. Lock Hush in recent apps: open recent apps and pull the Hush card down.", "Open settings")
            PhoneMaker.SAMSUNG -> Guide(title, "$why In App info → Battery choose Unrestricted, and keep Hush out of Sleeping and Deep sleeping apps.", "Open App info")
        }
        return guide.copy(body = guide.body + PARAGRAPH + POWER_SAVER_NOTE)
    }

    /** Battery saver closes background apps on most of these phones, whatever else is allowed. */
    private const val PARAGRAPH = "\n\n"

    const val POWER_SAVER_NOTE =
        "Battery saver closes Hush too. If yours turns on by itself at a low charge, Hush stops then until you open it."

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
