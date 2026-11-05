package com.silentzone.alarm

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.silentzone.R
import com.silentzone.ui.MainActivity
import com.silentzone.ui.theme.AppThemeMode
import com.silentzone.ui.theme.Hush
import com.silentzone.ui.theme.HushTheme
import com.silentzone.ui.theme.LocalReduceMotion

/**
 * Lock-screen alert for an arrival alarm. Volume, power, camera and headset buttons stop it, as
 * on a clock app. Unlocking is only requested if the user chooses to open Hush.
 */
class AlarmAlertActivity : ComponentActivity() {

    companion object {
        const val ACTION_DISMISS_ALARM = "com.silentzone.ACTION_DISMISS_ALARM"

        fun intent(context: Context, alarmId: Long, alarmName: String): Intent =
            Intent(context, AlarmAlertActivity::class.java)
                .putExtra(AlarmVibrationService.EXTRA_ALARM_ID, alarmId)
                .putExtra(AlarmVibrationService.EXTRA_ALARM_NAME, alarmName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }

    private val destination = mutableStateOf("")

    private val closeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_DISMISS_ALARM -> finish()
                Intent.ACTION_SCREEN_OFF -> stopAlarm() // power button
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        readIntent(intent)
        ContextCompat.registerReceiver(
            this, closeReceiver,
            IntentFilter().apply {
                addAction(ACTION_DISMISS_ALARM)
                addAction(Intent.ACTION_SCREEN_OFF)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        setContent {
            HushTheme(themeMode = AppThemeMode.DARK) {
                val ringing by AlarmVibrationService.ringing.collectAsState()
                var seenRinging by remember { mutableStateOf(false) }
                LaunchedEffect(ringing) {
                    if (ringing != null) seenRinging = true
                    else if (seenRinging) finish() // stopped elsewhere (notification, timeout)
                }
                ArrivalScreen(
                    destination = destination.value,
                    onStop = ::stopAlarm,
                    onOpenApp = ::openApp
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readIntent(intent)
    }

    private fun readIntent(intent: Intent?) {
        destination.value = intent?.getStringExtra(AlarmVibrationService.EXTRA_ALARM_NAME)
            ?: getString(R.string.alarm_default_destination)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode in STOP_KEYS) {
            stopAlarm()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private val STOP_KEYS = setOf(
        KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE,
        KeyEvent.KEYCODE_HEADSETHOOK, KeyEvent.KEYCODE_CAMERA
    )

    private fun stopAlarm() {
        stopService(Intent(this, AlarmVibrationService::class.java))
        TravelAlarmNotifier(this).cancelTravelAlarmNotification()
        finish()
    }

    private fun openApp() {
        stopService(Intent(this, AlarmVibrationService::class.java))
        TravelAlarmNotifier(this).cancelTravelAlarmNotification()
        val launch = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (keyguard?.isKeyguardLocked == true) {
            keyguard.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() {
                    startActivity(launch)
                    finish()
                }
            })
        } else {
            startActivity(launch)
            finish()
        }
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(closeReceiver) }
        super.onDestroy()
    }
}

@Composable
private fun ArrivalScreen(destination: String, onStop: () -> Unit, onOpenApp: () -> Unit) {
    val colors = Hush.colors
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 28.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.weight(0.6f))
            ArrivalRipple(Modifier.size(220.dp))
            Spacer(Modifier.height(40.dp))
            Text(
                text = stringResource(R.string.alarm_screen_kicker),
                style = MaterialTheme.typography.titleSmall,
                color = colors.arrival
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = destination,
                style = MaterialTheme.typography.displayMedium,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center,
                maxLines = 3
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.alarm_screen_body),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.weight(1f))
            Button(
                onClick = onStop,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = colors.arrival, contentColor = colors.onArrival),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
            ) {
                Text(stringResource(R.string.alarm_screen_stop), style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onOpenApp) {
                Text(stringResource(R.string.alarm_screen_open), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                text = stringResource(R.string.alarm_screen_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

/** A destination dot with rings travelling outward — the one moving thing on this screen. */
@Composable
private fun ArrivalRipple(modifier: Modifier = Modifier) {
    val color = Hush.colors.arrival
    val reduceMotion = LocalReduceMotion.current
    val phase = if (reduceMotion) {
        0.5f
    } else {
        val transition = rememberInfiniteTransition(label = "ripple")
        transition.animateFloat(
            initialValue = 0f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart),
            label = "phase"
        ).value
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val maxR = size.minDimension / 2f
            val center = Offset(size.width / 2f, size.height / 2f)
            repeat(3) { i ->
                val t = (phase + i / 3f) % 1f
                drawCircle(
                    color = color.copy(alpha = (1f - t) * 0.55f),
                    radius = maxR * (0.18f + 0.82f * t),
                    center = center,
                    style = Stroke(width = 2.dp.toPx())
                )
            }
            drawCircle(color = color, radius = maxR * 0.11f, center = center)
        }
    }
}
