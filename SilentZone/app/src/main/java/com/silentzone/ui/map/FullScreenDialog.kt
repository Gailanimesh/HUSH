package com.silentzone.ui.map

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.ComponentDialog
import androidx.activity.addCallback
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.setViewTreeOnBackPressedDispatcherOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.findViewTreeViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/**
 * A dialog window that covers the whole screen, under the status and navigation bars, on every
 * Android version. [content] pads itself for the bars and the display cutout.
 *
 * Compose's `Dialog` can't do this: it resizes its window to the content on every layout, and
 * measures the content against `Configuration.screenHeightDp`, which leaves out the status bar up
 * to Android 14. The platform centres that short window, so it stops short of both bars. This
 * window is non-floating instead, which the platform lays out full screen like an activity.
 *
 * Back calls [onDismissRequest]. [lightSystemBars] picks dark bar icons, for a light [content].
 */
@Composable
internal fun FullScreenDialog(
    onDismissRequest: () -> Unit,
    lightSystemBars: Boolean,
    content: @Composable () -> Unit
) {
    val hostView = LocalView.current
    val parentComposition = rememberCompositionContext()
    val currentContent by rememberUpdatedState(content)
    val currentOnDismissRequest by rememberUpdatedState(onDismissRequest)

    val (dialog, composeView) = remember(hostView) {
        // Theme.Hush's own parents, both non-floating. Platform UI in the window (the text toolbar,
        // MapLibre's attribution dialog) follows the theme as it was when the dialog opened.
        val theme = if (lightSystemBars) {
            android.R.style.Theme_Material_Light_NoActionBar
        } else {
            android.R.style.Theme_Material_NoActionBar
        }
        val dialog = ComponentDialog(hostView.context, theme)
        val composeView = ComposeView(dialog.context).apply {
            // A saved-state key of its own; with no id it would clash with the activity's root view.
            // Nothing is restored from it: by design the picker does not survive the activity being
            // recreated (its callers hold it open with a plain remember).
            id = View.generateViewId()
            // Carries the Hush theme and the other composition locals over from the caller.
            setParentCompositionContext(parentComposition)
            setContent {
                // So a BackHandler inside registers with this window, which gets the back presses.
                CompositionLocalProvider(LocalOnBackPressedDispatcherOwner provides dialog) {
                    currentContent()
                }
            }
        }
        dialog.setContentView(composeView)

        // After setContentView, which sets the dialog itself as these owners. As with Compose's
        // own Dialog, the content follows the activity's lifecycle (so does the MapView inside);
        // back goes to the dialog.
        val window = checkNotNull(dialog.window) { "Dialog has no window" }
        window.decorView.apply {
            setViewTreeLifecycleOwner(hostView.findViewTreeLifecycleOwner())
            setViewTreeViewModelStoreOwner(hostView.findViewTreeViewModelStoreOwner())
            setViewTreeSavedStateRegistryOwner(hostView.findViewTreeSavedStateRegistryOwner())
            setViewTreeOnBackPressedDispatcherOwner(dialog)
        }
        // Back asks the caller, as with Compose's Dialog; the window goes only when the caller drops
        // this composable. The callback takes precedence over the platform's own cancel on back.
        dialog.onBackPressedDispatcher.addCallback { currentOnDismissRequest() }
        dialog.setCancelable(true)
        dialog.setCanceledOnTouchOutside(false)

        // Also after setContentView, which applies the theme's window attributes.
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        // The content's own surface fills the window: no background or dim behind it.
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        // Android 15 draws the bars transparent itself; the setters are deprecated from then on.
        if (Build.VERSION.SDK_INT < 35) {
            @Suppress("DEPRECATION")
            window.statusBarColor = Color.TRANSPARENT
            @Suppress("DEPRECATION")
            window.navigationBarColor = Color.TRANSPARENT
        }
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        // The content pads for the bars and the cutout only, so the keyboard covers its bottom.
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
        window.setWindowAnimations(android.R.style.Animation_Dialog)

        dialog to composeView
    }

    DisposableEffect(dialog) {
        dialog.show()
        onDispose {
            dialog.dismiss()
            composeView.disposeComposition()
        }
    }

    SideEffect {
        val window = dialog.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = lightSystemBars
            isAppearanceLightNavigationBars = lightSystemBars
        }
    }
}
