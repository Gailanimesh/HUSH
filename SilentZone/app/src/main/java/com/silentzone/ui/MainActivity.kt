package com.silentzone.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.animation.PathInterpolator
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.splashscreen.SplashScreen
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.silentzone.ui.dashboard.DashboardScreen
import com.silentzone.ui.dashboard.DashboardViewModel
import com.silentzone.ui.permission.SetupStep
import com.silentzone.ui.theme.HushTheme
import com.silentzone.ui.theme.MotionDuration
import com.silentzone.ui.theme.isDark
import com.silentzone.ui.theme.readReduceMotion
import com.silentzone.ui.theme.windowBackground

class MainActivity : ComponentActivity() {

    private val viewModel: DashboardViewModel by viewModels()

    private val ringtonePicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != RESULT_OK) return@registerForActivityResult
        val uri = result.data?.let {
            IntentCompat.getParcelableExtra(it, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
        }
        val title = uri?.let { runCatching { RingtoneManager.getRingtone(this, it)?.getTitle(this) }.getOrNull() }
        viewModel.onTonePicked(uri?.toString(), title)
    }

    // After a refusal Android may stop showing its prompt ("don't ask again"). Rather than
    // throwing the user into Settings unannounced, the setup card then explains the way there.
    private val foregroundLocation = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (grants[Manifest.permission.ACCESS_FINE_LOCATION] != true &&
            !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION)
        ) {
            viewModel.markStepBlocked(SetupStep.PRECISE_LOCATION)
        }
        viewModel.refresh()
    }

    private val backgroundLocation = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        ) {
            viewModel.markStepBlocked(SetupStep.BACKGROUND_LOCATION)
        }
        viewModel.refresh()
    }

    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
        ) {
            viewModel.markStepBlocked(SetupStep.NOTIFICATIONS)
        }
        viewModel.refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        paintWindowInHushTheme()
        liftSplashWhenReady(splash)

        setContent {
            val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
            HushTheme(themeMode = themeMode) {
                DashboardScreen(
                    viewModel = viewModel,
                    onRequestLocationPermissions = ::requestForegroundLocation,
                    onRequestBackgroundLocation = ::requestBackgroundLocation,
                    onRequestNotificationPermission = ::requestNotifications,
                    onPickRingtone = ::pickRingtone
                )
            }
        }
    }

    /**
     * The window shows for a moment before Compose draws, on every recreation (rotation, fold,
     * resize). Its colour comes from the system theme, so paint it in Hush's own instead; otherwise
     * Hush set to dark on a light phone flashes white each time.
     */
    private fun paintWindowInHushTheme() {
        val systemDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val dark = viewModel.themeMode.value.isDark(systemDark)
        window.setBackgroundDrawable(ColorDrawable(windowBackground(dark).toArgb()))
    }

    /**
     * Keeps the splash up until Home's lists have loaded, so nobody with saved places sees "No quiet
     * places yet" flash by, but never longer than [DashboardViewModel.LOAD_WAIT_MS]. The splash then
     * fades as Home rises into place, unless motion is reduced.
     */
    private fun liftSplashWhenReady(splash: SplashScreen) {
        val giveUpAt = SystemClock.uptimeMillis() + DashboardViewModel.LOAD_WAIT_MS
        splash.setKeepOnScreenCondition { !viewModel.listsLoaded.value && SystemClock.uptimeMillis() < giveUpAt }
        if (readReduceMotion(this)) return
        // Android 12 and 13 can crash handing the splash view to the app
        // (ActivityThread.syncTransferSplashscreenViewTransaction, fixed in 14). Seen on a Realme
        // with Android 13 right after an update, so those versions keep the system's own exit.
        if (Build.VERSION.SDK_INT in Build.VERSION_CODES.S..Build.VERSION_CODES.TIRAMISU) return
        splash.setOnExitAnimationListener { provider ->
            provider.view.animate()
                .alpha(0f)
                .setDuration(MotionDuration.Medium.toLong())
                .setInterpolator(PathInterpolator(0.3f, 0f, 0.8f, 0.15f)) // EmphasizedAccelerate: an exit
                .withEndAction { provider.remove() }
                .start()
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refresh()
    }

    private fun requestForegroundLocation() {
        foregroundLocation.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }

    private fun requestBackgroundLocation() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        // Android only offers "Allow all the time" after foreground access is granted.
        if (!fine) requestForegroundLocation() else backgroundLocation.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
    }

    private fun requestNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun pickRingtone(existingUri: String?) {
        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
            putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
            putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Alarm sound")
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
            putExtra(RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM))
            existingUri?.let { putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(it)) }
        }
        runCatching { ringtonePicker.launch(intent) }
    }
}
