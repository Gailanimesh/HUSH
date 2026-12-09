package com.silentzone.ui.permission

import android.Manifest
import android.annotation.SuppressLint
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
import com.silentzone.location.BackgroundHealth
import com.silentzone.location.StopCause

enum class Readiness {
    /** Everything Hush needs to work with the app closed is in place. */
    READY,
    /** Hush can watch places, but the phone may stop it in the background. */
    AT_RISK,
    /** Hush cannot watch places at all (location off, or not allowed all the time). */
    PAUSED
}

/** One thing Hush needs from the system, in the order the user should grant them. */
enum class SetupStep(val required: Boolean) {
    LOCATION_SERVICES(required = true),
    PRECISE_LOCATION(required = true),
    BACKGROUND_LOCATION(required = true),
    NOTIFICATIONS(required = true),
    // Without these three, Android or the phone maker stops Hush in the background and nothing is
    // allowed to restart it, so places and trips only fire once the app is opened again.
    BACKGROUND_RESTRICTED(required = true),
    // "Pause app activity if unused": after a few months without being opened, Android takes
    // Hush's permissions away and stops it, which is exactly how a background app is used.
    UNUSED_APP_PAUSE(required = true),
    BATTERY(required = true),
    PHONE_MAKER(required = true),
    FULL_SCREEN_ALERTS(required = false),
    DND_ACCESS(required = false)
}

data class PermissionStatus(
    val isLocationEnabled: Boolean,
    val hasFineLocation: Boolean,
    val hasBackgroundLocation: Boolean,
    val hasNotificationPermission: Boolean,
    val canUseFullScreenIntent: Boolean,
    val hasNotificationPolicyAccess: Boolean,
    val dndAccessAvailable: Boolean,
    val isBatteryOptimizationIgnored: Boolean,
    /** Battery use set to "Restricted": Android won't run Hush at all while it is closed. */
    val isBackgroundRestricted: Boolean = false,
    /** Android 11+ "Pause app activity if unused" is on for Hush. */
    val pausedWhenUnused: Boolean = false,
    /** This phone's maker has its own app killer and the user hasn't been through its settings. */
    val phoneMakerStepPending: Boolean = false,
    /** Hush found its tracker stopped since the user last went through the maker's settings. */
    val phoneMakerStoppedHush: Boolean = false,
    /** When the phone stopped Hush (epoch ms), if [phoneMakerStoppedHush]; 0 when unknown. */
    val stoppedAt: Long = 0L,
    /** How the phone stopped Hush, when Android recorded it. */
    val stopCause: StopCause? = null
) {
    /** Steps still open, most important first. */
    val pendingSteps: List<SetupStep>
        get() = buildList {
            if (!isLocationEnabled) add(SetupStep.LOCATION_SERVICES)
            if (!hasFineLocation) add(SetupStep.PRECISE_LOCATION)
            if (!hasBackgroundLocation) add(SetupStep.BACKGROUND_LOCATION)
            if (!hasNotificationPermission) add(SetupStep.NOTIFICATIONS)
            if (isBackgroundRestricted) add(SetupStep.BACKGROUND_RESTRICTED)
            if (pausedWhenUnused) add(SetupStep.UNUSED_APP_PAUSE)
            if (!isBatteryOptimizationIgnored) add(SetupStep.BATTERY)
            if (phoneMakerStepPending) add(SetupStep.PHONE_MAKER)
            if (!canUseFullScreenIntent) add(SetupStep.FULL_SCREEN_ALERTS)
            if (dndAccessAvailable && !hasNotificationPolicyAccess) add(SetupStep.DND_ACCESS)
        }

    val canRunInBackground: Boolean
        get() = isLocationEnabled && hasFineLocation && hasBackgroundLocation

    /** How sure Hush can be that places and trips react while it is closed. */
    val readiness: Readiness
        get() = when {
            !canRunInBackground -> Readiness.PAUSED
            isBackgroundRestricted || pausedWhenUnused || !isBatteryOptimizationIgnored || phoneMakerStepPending -> Readiness.AT_RISK
            else -> Readiness.READY
        }

    /**
     * The steps to show, most important first. Required steps always show. An optional step the
     * user skipped with "Not now" comes back while something they set up needs it ([neededNow]):
     * lock-screen alarms while a trip is armed, Do Not Disturb access for a Silent or DND place.
     */
    fun visibleSteps(dismissed: Set<String>, neededNow: Set<SetupStep>): List<SetupStep> =
        pendingSteps.filter { it.required || it.name !in dismissed || it in neededNow }

    companion object {
        /** A step can be put off only if it is optional and nothing the user set up needs it now. */
        fun canSkip(step: SetupStep, neededNow: Set<SetupStep>): Boolean = !step.required && step !in neededNow
    }
}

object PermissionHandler {

    fun checkPermissions(context: Context): PermissionStatus {
        fun granted(permission: String) =
            ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

        val notificationManager = context.getSystemService(NotificationManager::class.java)
        val activityManager = context.getSystemService(ActivityManager::class.java)
        val lowRam = activityManager?.isLowRamDevice == true
        val vendorPending = PhoneMakerSettings.current() != null && !BackgroundHealth.vendorStepDone(context)
        val stoppedAt = if (vendorPending) BackgroundHealth.interruptedAt(context) else 0L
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
            isBatteryOptimizationIgnored = isIgnoringBatteryOptimizations(context),
            isBackgroundRestricted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                activityManager?.isBackgroundRestricted == true,
            pausedWhenUnused = isPausedWhenUnused(context),
            phoneMakerStepPending = vendorPending,
            phoneMakerStoppedHush = stoppedAt > 0L,
            stoppedAt = stoppedAt,
            stopCause = if (stoppedAt > 0L) BackgroundHealth.stopCause(context) else null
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

    /** True when Android 11+ may take Hush's permissions away after months without opening it. */
    fun isPausedWhenUnused(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            runCatching { !context.packageManager.isAutoRevokeWhitelisted }.getOrDefault(false)

    /** Opens the screen with the "Pause app activity if unused" switch (App info on most phones). */
    fun openUnusedAppSettings(context: Context) {
        try {
            context.startActivity(
                androidx.core.content.IntentCompat
                    .createManageUnusedAppRestrictionsIntent(context, context.packageName)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: Exception) {
            openAppSettings(context)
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
     * Asks Android, in one tap, to let Hush always run in the background ("Unrestricted" battery
     * use). Hush's core job, reacting to where the user is with the app closed, breaks without
     * it: once Android stops the tracker, only this exemption lets Hush restart it. That is the
     * "core function adversely affected" case Play allows for this request. Falls back to the
     * system list where the user picks Hush themselves.
     */
    @SuppressLint("BatteryLife")
    fun requestBatteryExemption(context: Context) {
        try {
            context.startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, packageUri(context))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: ActivityNotFoundException) {
            openBatteryOptimizationSettings(context)
        } catch (e: SecurityException) {
            openBatteryOptimizationSettings(context)
        }
    }

    /** Opens the system list where the user can exempt Hush from battery optimisation. */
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
