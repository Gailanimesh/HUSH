package com.silentzone.ui.permission

import android.Manifest
import android.app.ActivityManager
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/** One thing Hush needs from the system, in the order the user should grant them. */
enum class SetupStep(val required: Boolean) {
    LOCATION_SERVICES(required = true),
    PRECISE_LOCATION(required = true),
    BACKGROUND_LOCATION(required = true),
    NOTIFICATIONS(required = true),
    FULL_SCREEN_ALERTS(required = false),
    DND_ACCESS(required = false),
    BATTERY(required = false)
}

data class PermissionStatus(
    val isLocationEnabled: Boolean,
    val hasFineLocation: Boolean,
    val hasBackgroundLocation: Boolean,
    val hasNotificationPermission: Boolean,
    val canUseFullScreenIntent: Boolean,
    val hasNotificationPolicyAccess: Boolean,
    val dndAccessAvailable: Boolean,
    val isBatteryOptimizationIgnored: Boolean
) {
    /** Steps still open, most important first. */
    val pendingSteps: List<SetupStep>
        get() = buildList {
            if (!isLocationEnabled) add(SetupStep.LOCATION_SERVICES)
            if (!hasFineLocation) add(SetupStep.PRECISE_LOCATION)
            if (!hasBackgroundLocation) add(SetupStep.BACKGROUND_LOCATION)
            if (!hasNotificationPermission) add(SetupStep.NOTIFICATIONS)
            if (!canUseFullScreenIntent) add(SetupStep.FULL_SCREEN_ALERTS)
            if (dndAccessAvailable && !hasNotificationPolicyAccess) add(SetupStep.DND_ACCESS)
            if (!isBatteryOptimizationIgnored) add(SetupStep.BATTERY)
        }

    val canRunInBackground: Boolean
        get() = isLocationEnabled && hasFineLocation && hasBackgroundLocation

    val requiredStepsRemaining: Int
        get() = pendingSteps.count { it.required }

    companion object {
        val Unknown = PermissionStatus(
            isLocationEnabled = true, hasFineLocation = true, hasBackgroundLocation = true,
            hasNotificationPermission = true, canUseFullScreenIntent = true,
            hasNotificationPolicyAccess = true, dndAccessAvailable = true, isBatteryOptimizationIgnored = true
        )
    }
}

object PermissionHandler {

    fun checkPermissions(context: Context): PermissionStatus {
        fun granted(permission: String) =
            ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

        val notificationManager = context.getSystemService(NotificationManager::class.java)
        val lowRam = context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true
        return PermissionStatus(
            isLocationEnabled = isLocationEnabled(context),
            hasFineLocation = granted(Manifest.permission.ACCESS_FINE_LOCATION),
            hasBackgroundLocation = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
                granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION),
            hasNotificationPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                granted(Manifest.permission.POST_NOTIFICATIONS),
            canUseFullScreenIntent = NotificationManagerCompat.from(context).canUseFullScreenIntent(),
            hasNotificationPolicyAccess = notificationManager?.isNotificationPolicyAccessGranted == true,
            // Android Go devices have no Do Not Disturb access screen.
            dndAccessAvailable = !lowRam,
            isBatteryOptimizationIgnored = isIgnoringBatteryOptimizations(context)
        )
    }

    fun isLocationEnabled(context: Context): Boolean {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lm.isLocationEnabled
        } else {
            @Suppress("DEPRECATION")
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) || lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) ?: true

    fun openLocationSettings(context: Context) =
        launch(context, Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))

    fun openNotificationPolicySettings(context: Context) =
        launch(context, Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))

    fun openFullScreenIntentSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            launch(context, Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, packageUri(context)))
        } else {
            openAppSettings(context)
        }
    }

    /**
     * Opens the system list where the user can exempt Hush from battery optimisation.
     * (The direct "ignore optimisations?" prompt needs a Play-restricted permission.)
     */
    fun openBatteryOptimizationSettings(context: Context) =
        launch(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))

    fun openAppSettings(context: Context) {
        try {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri(context))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (ignored: ActivityNotFoundException) {
        }
    }

    private fun packageUri(context: Context): Uri = Uri.fromParts("package", context.packageName, null)

    /** OEM builds sometimes drop settings screens; fall back to the app's own settings page. */
    private fun launch(context: Context, intent: Intent) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            openAppSettings(context)
        } catch (e: SecurityException) {
            openAppSettings(context)
        }
    }
}
