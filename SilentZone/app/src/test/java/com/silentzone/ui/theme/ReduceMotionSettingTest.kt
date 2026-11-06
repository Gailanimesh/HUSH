package com.silentzone.ui.theme

import android.content.Context
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class)
class ReduceMotionSettingTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @After
    fun restoreScale() {
        setAnimatorScale(1f)
    }

    @Test
    fun removeAnimationsReducesMotion() {
        setAnimatorScale(0f)
        assertTrue(readReduceMotion(context))
    }

    @Test
    fun normalAndSlowedScalesKeepMotion() {
        setAnimatorScale(1f)
        assertFalse(readReduceMotion(context))
        setAnimatorScale(5f)
        assertFalse(readReduceMotion(context))
    }

    @Test
    fun followsTheSettingWhenItChanges() {
        setAnimatorScale(1f)
        assertFalse(readReduceMotion(context))
        setAnimatorScale(0f)
        assertTrue(readReduceMotion(context))
        setAnimatorScale(1f)
        assertFalse(readReduceMotion(context))
    }

    private fun setAnimatorScale(scale: Float) {
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, scale)
    }
}
